import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';

import { AnswersApi } from '@core/api/answers/answers-api';
import { AnswerEvent } from '@core/api/models';

import { ChatStore } from './chat-store';
import { DocumentsStore } from './documents-store';
import { UsageStore } from './usage-store';

describe('ChatStore', () => {
  let store: ChatStore;
  let answers: Subject<AnswerEvent>;
  let streamCalls: { question: string; ids: string[] }[];
  let searchIds: string[];
  let usageRefreshes: number;

  beforeEach(() => {
    answers = new Subject<AnswerEvent>();
    streamCalls = [];
    searchIds = [];
    usageRefreshes = 0;
    TestBed.configureTestingModule({
      providers: [
        ChatStore,
        { provide: DocumentsStore, useValue: { searchIds: () => searchIds } },
        { provide: UsageStore, useValue: { refresh: () => usageRefreshes++ } },
        {
          provide: AnswersApi,
          useValue: {
            stream: (question: string, ids: string[]) => {
              streamCalls.push({ question, ids });
              return answers.asObservable();
            },
          },
        },
      ],
    });
    store = TestBed.inject(ChatStore);
  });

  it('updates what is left of the daily questions once an answer ends', () => {
    store.ask('First?');
    answers.next({ type: 'token', text: 'Part' });
    expect(usageRefreshes).toBe(0);
    answers.next({ type: 'done', answer: { found: true, answer: 'Done', citations: [] } });
    expect(usageRefreshes).toBe(1);

    store.ask('Second?');
    store.stop();
    expect(usageRefreshes).toBe(2);
  });

  it('keeps track of the source open in the viewer', () => {
    const citation = { number: 1, documentId: 'd1', filename: 'a.pdf', page: 3, text: 'x' };

    store.openSource(4, citation);
    expect(store.source()).toEqual({ turnId: 4, citation });

    store.closeSource();
    expect(store.source()).toBeNull();
  });

  it('builds the answer from tokens, then replaces it with the final text', () => {
    store.ask('  When are invoices due?  ');
    expect(store.asking()).toBe(true);
    expect(streamCalls).toEqual([{ question: 'When are invoices due?', ids: [] }]);

    answers.next({ type: 'token', text: 'Due in ' });
    answers.next({ type: 'token', text: '45 days [1] .' });
    expect(store.turns()[0].text).toBe('Due in 45 days [1] .');

    const citation = { number: 1, documentId: 'd1', filename: 'terms.pdf', page: 2, text: '45 days' };
    answers.next({
      type: 'done',
      answer: { found: true, answer: 'Due in 45 days [1].', citations: [citation] },
    });

    expect(store.turns()[0]).toMatchObject({
      status: 'done',
      text: 'Due in 45 days [1].',
      citations: [citation],
    });
    expect(store.asking()).toBe(false);
  });

  it('allows one question at a time and ignores blank ones', () => {
    store.ask('   ');
    store.ask('First?');
    store.ask('Second?');

    expect(streamCalls.map((c) => c.question)).toEqual(['First?']);
    expect(store.turns()).toHaveLength(1);
  });

  it('searches the documents the documents store says to', () => {
    searchIds = ['d1', 'd3'];
    store.ask('Q?');

    expect(streamCalls[0].ids).toEqual(['d1', 'd3']);
  });

  it('shows errors and lets the user stop an answer', () => {
    store.ask('Q1?');
    answers.next({ type: 'error', message: 'Please try again in a minute.' });
    expect(store.turns()[0]).toMatchObject({ status: 'error', error: 'Please try again in a minute.' });

    store.ask('Q2?');
    store.stop();
    expect(store.turns()[1].status).toBe('stopped');
    expect(answers.observed).toBe(false);
  });
});
