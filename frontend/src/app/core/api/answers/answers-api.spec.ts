import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { AnswersApi } from './answers-api';
import { AnswerEvent } from '../models';

const DONE = { found: true, answer: 'Due in 45 days [1].', citations: [] };

describe('AnswersApi', () => {
  let api: AnswersApi;
  let http: HttpTestingController;
  let events: AnswerEvent[];
  let completed: boolean;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(AnswersApi);
    http = TestBed.inject(HttpTestingController);
    events = [];
    completed = false;
  });

  afterEach(() => http.verify());

  function start(question = 'When?', ids: string[] = []) {
    api.stream(question, ids).subscribe({
      next: (e) => events.push(e),
      complete: () => (completed = true),
    });
    return http.expectOne('/api/questions/stream');
  }

  function progress(req: ReturnType<typeof start>, partialText: string) {
    req.event({ type: HttpEventType.DownloadProgress, loaded: partialText.length, partialText });
  }

  it('posts the question and asks for an event stream', () => {
    const req = start('When are invoices due?', ['doc-1']);

    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ question: 'When are invoices due?', documentIds: ['doc-1'] });
    expect(req.request.headers.get('Accept')).toContain('text/event-stream');
    req.flush('');
  });

  it('emits tokens as text arrives, then the final answer', () => {
    const req = start();
    let text = 'event:token\ndata:{"text":"Due "}\n\n';
    progress(req, text);
    expect(events).toEqual([{ type: 'token', text: 'Due ' }]);

    text += 'event:token\ndata:{"text":"in 45 days"}\n\nevent:do';
    progress(req, text);
    text += `ne\ndata:${JSON.stringify(DONE)}\n\n`;
    req.flush(text);

    expect(events).toEqual([
      { type: 'token', text: 'Due ' },
      { type: 'token', text: 'in 45 days' },
      { type: 'done', answer: DONE },
    ]);
    expect(completed).toBe(true);
  });

  it('passes on error events from the server', () => {
    const req = start();
    req.flush('event:error\ndata:{"message":"Please try again in a minute."}\n\n');

    expect(events).toEqual([{ type: 'error', message: 'Please try again in a minute.' }]);
  });

  it('reports a cut-off answer when the stream ends without done', () => {
    const req = start();
    req.flush('event:token\ndata:{"text":"Due"}\n\n');

    expect(events.at(-1)).toEqual({ type: 'error', message: 'The answer was cut off. Please try again.' });
  });

  it('turns an HTTP error with a problem detail into an error event', () => {
    const req = start();
    req.flush(JSON.stringify({ title: 'Bad Request', detail: 'The question is too long.' }), {
      status: 400,
      statusText: 'Bad Request',
    });

    expect(events).toEqual([{ type: 'error', message: 'The question is too long.' }]);
    expect(completed).toBe(true);
  });

  it('explains when the server cannot be reached', () => {
    const req = start();
    req.error(new ProgressEvent('error'), { status: 0 });

    expect(events[0]).toEqual({ type: 'error', message: expect.stringContaining('Could not reach') });
  });
});
