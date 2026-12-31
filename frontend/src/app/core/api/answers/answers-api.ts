import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, catchError, concat, defer, filter, map, of, takeWhile, tap } from 'rxjs';

import { problemMessage } from '@core/http/problem';
import { SseMessage } from '@core/http/sse/sse-parser';
import { jsonData, readSse } from '@core/http/sse/sse-stream';

import { Answer, AnswerEvent } from '../models';

const CUT_OFF = 'The answer was cut off. Please try again.';

/**
 * Streams an answer from `POST /api/questions/stream` (Server-Sent Events).
 *
 * Uses HttpClient with the fetch backend rather than the browser's EventSource: EventSource
 * can only send GET requests without custom headers, and from milestone 4 every request needs
 * an Authorization header (added by an HttpClient interceptor). Unsubscribing aborts the request.
 *
 * Always ends with one `done` or `error` event; HTTP and network errors become `error` events.
 */
@Injectable({ providedIn: 'root' })
export class AnswersApi {
  private readonly http = inject(HttpClient);

  stream(question: string, documentIds: string[] = []): Observable<AnswerEvent> {
    return defer(() => {
      let finished = false;
      const headers = new HttpHeaders({ Accept: 'text/event-stream, application/problem+json' });
      const events = readSse(
        this.http.post(
          '/api/questions/stream',
          { question, documentIds },
          { headers, observe: 'events', reportProgress: true, responseType: 'text' },
        ),
      ).pipe(
        map(toAnswerEvent),
        filter((event) => event !== null),
        takeWhile((event) => event.type === 'token', true),
        tap((event) => (finished = event.type !== 'token')),
      );
      const cutOff = defer(() => (finished ? EMPTY : of<AnswerEvent>({ type: 'error', message: CUT_OFF })));
      return concat(events, cutOff).pipe(
        catchError((error) => of<AnswerEvent>({ type: 'error', message: problemMessage(error) })),
      );
    });
  }
}

function toAnswerEvent(message: SseMessage): AnswerEvent | null {
  const data = jsonData<Record<string, unknown>>(message);
  if (!data) {
    return null;
  }
  switch (message.event) {
    case 'token':
      return typeof data['text'] === 'string' ? { type: 'token', text: data['text'] } : null;
    case 'done':
      return { type: 'done', answer: data as unknown as Answer };
    case 'error':
      return {
        type: 'error',
        message: typeof data['message'] === 'string' ? data['message'] : CUT_OFF,
      };
    default:
      return null;
  }
}
