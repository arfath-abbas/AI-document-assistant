import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';

import { AnswersApi } from '@core/api/answers-api';
import { DocumentsApi } from '@core/api/documents-api';
import { AnswerEvent, DocumentSummary } from '@core/api/models';

import { ChatStore } from './chat-store';

const DOC: DocumentSummary = {
  id: 'd1',
  filename: 'terms.pdf',
  sizeBytes: 1000,
  pageCount: 2,
  passageCount: 3,
  createdAt: '2026-12-31T00:00:00Z',
};

describe('ChatStore', () => {
  let store: ChatStore;
  let answers: Subject<AnswerEvent>;
  let streamCalls: { question: string; ids: string[] }[];
  let documentsApi: { list: ReturnType<typeof vi.fn>; upload: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    answers = new Subject<AnswerEvent>();
    streamCalls = [];
    documentsApi = { list: vi.fn(() => of([DOC])), upload: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        ChatStore,
        { provide: DocumentsApi, useValue: documentsApi },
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

  it('builds the answer from tokens, then replaces it with the final text', () => {
    store.ask('  When are invoices due?  ');
    expect(store.asking()).toBe(true);
    expect(streamCalls).toEqual([{ question: 'When are invoices due?', ids: [] }]);

    answers.next({ type: 'token', text: 'Due in ' });
    answers.next({ type: 'token', text: '45 days [1] .' });
    expect(store.turns()[0].text).toBe('Due in 45 days [1] .');

    const citation = { number: 1, documentId: 'd1', filename: 'terms.pdf', page: 2, text: '45 days' };
    answers.next({ type: 'done', answer: { found: true, answer: 'Due in 45 days [1].', citations: [citation] } });

    const turn = store.turns()[0];
    expect(turn).toMatchObject({ status: 'done', text: 'Due in 45 days [1].', citations: [citation] });
    expect(store.asking()).toBe(false);
  });

  it('allows one question at a time and ignores blank ones', () => {
    store.ask('   ');
    store.ask('First?');
    store.ask('Second?');

    expect(streamCalls.map((c) => c.question)).toEqual(['First?']);
    expect(store.turns()).toHaveLength(1);
  });

  it('searches only the ticked documents', () => {
    store.toggleSelected('d1');
    store.toggleSelected('d2');
    store.toggleSelected('d2');
    store.ask('Q?');

    expect(streamCalls[0].ids).toEqual(['d1']);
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

  it('loads documents and adds an uploaded one to the top', () => {
    store.loadDocuments();
    expect(store.documents()).toEqual([DOC]);

    const uploaded = { ...DOC, id: 'd2', filename: 'new.pdf' };
    documentsApi.upload.mockReturnValue(of(uploaded));
    store.upload(new File(['%PDF-'], 'new.pdf'));

    expect(store.documents().map((d) => d.id)).toEqual(['d2', 'd1']);
    expect(store.uploading()).toBeNull();
  });

  it('shows the reason an upload was rejected', () => {
    documentsApi.upload.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 422, error: { detail: 'The file is not a PDF.' } })),
    );

    store.upload(new File(['hello'], 'notes.pdf'));

    expect(store.uploadError()).toBe('The file is not a PDF.');
    expect(store.uploading()).toBeNull();
  });
});
