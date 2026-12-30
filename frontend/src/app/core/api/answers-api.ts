import { HttpClient, HttpEvent, HttpEventType, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, catchError, concatMap, from, of } from 'rxjs';

import { problemMessage } from '@core/http/problem';
import { SseMessage, SseParser } from '@core/http/sse-parser';

import { Answer, AnswerEvent } from './models';

const CUT_OFF = 'The answer was cut off. Please try again.';

/**
 * Streams an answer from `POST /api/questions/stream` (Server-Sent Events).
 *
 * Uses HttpClient with the fetch backend rather than the browser's EventSource: EventSource
 * can only send GET requests without custom headers, and from milestone 4 every request needs
 * an Authorization header (added by an HttpClient interceptor). With `reportProgress`, the fetch
 * backend hands over the response text as it arrives. Unsubscribing aborts the request.
 *
 * Always ends with one `done` or `error` event; HTTP and network errors become `error` events.
 */
@Injectable({ providedIn: 'root' })
export class AnswersApi {
  private readonly http = inject(HttpClient);

  stream(question: string, documentIds: string[] = []): Observable<AnswerEvent> {
    const reader = new StreamReader();
    const headers = new HttpHeaders({ Accept: 'text/event-stream, application/problem+json' });
    return this.http
      .post(
        '/api/questions/stream',
        { question, documentIds },
        { headers, observe: 'events', reportProgress: true, responseType: 'text' },
      )
      .pipe(
        concatMap((event: HttpEvent<string>) => {
          if (event.type === HttpEventType.DownloadProgress) {
            return from(reader.read(event.partialText ?? ''));
          }
          if (event.type === HttpEventType.Response) {
            return from(reader.end(event.body ?? ''));
          }
          return EMPTY;
        }),
        catchError((error) => of<AnswerEvent>({ type: 'error', message: problemMessage(error) })),
      );
  }
}

/** Turns the growing response text into answer events, each piece of text read once. */
class StreamReader {
  private readonly parser = new SseParser();
  private seen = 0;
  private finished = false;

  /** @param text the whole response text received so far */
  read(text: string): AnswerEvent[] {
    if (this.finished || text.length <= this.seen) {
      return [];
    }
    const fresh = text.slice(this.seen);
    this.seen = text.length;
    const events: AnswerEvent[] = [];
    for (const message of this.parser.push(fresh)) {
      const event = toAnswerEvent(message);
      if (event && !this.finished) {
        events.push(event);
        this.finished = event.type !== 'token';
      }
    }
    return events;
  }

  /** The response is complete; reports a cut-off answer if no `done` or `error` came. */
  end(text: string): AnswerEvent[] {
    const events = this.read(text);
    if (!this.finished) {
      this.finished = true;
      events.push({ type: 'error', message: CUT_OFF });
    }
    return events;
  }
}

function toAnswerEvent(message: SseMessage): AnswerEvent | null {
  let data: Record<string, unknown>;
  try {
    data = JSON.parse(message.data) as Record<string, unknown>;
  } catch {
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
