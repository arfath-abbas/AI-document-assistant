import { HttpEvent, HttpEventType } from '@angular/common/http';
import { EMPTY, Observable, concatMap, defer, from } from 'rxjs';

import { SseMessage, SseParser } from './sse-parser';

/**
 * Turns an HttpClient request made with `observe: 'events'`, `reportProgress: true` and
 * `responseType: 'text'` into the Server-Sent Events it receives, as they arrive.
 *
 * The fetch backend reports the whole text received so far with each progress event; this
 * reads each new part once. Completes when the response ends; errors if the request fails.
 */
export function readSse(request: Observable<HttpEvent<string>>): Observable<SseMessage> {
  return defer(() => {
    const parser = new SseParser();
    let seen = 0;
    const read = (text: string): SseMessage[] => {
      if (text.length <= seen) {
        return [];
      }
      const fresh = text.slice(seen);
      seen = text.length;
      return parser.push(fresh);
    };
    return request.pipe(
      concatMap((event) => {
        if (event.type === HttpEventType.DownloadProgress) {
          return from(read(event.partialText ?? ''));
        }
        if (event.type === HttpEventType.Response) {
          return from(read(event.body ?? ''));
        }
        return EMPTY;
      }),
    );
  });
}

/** Parses an event's JSON data, or returns null if it isn't valid JSON. */
export function jsonData<T>(message: SseMessage): T | null {
  try {
    return JSON.parse(message.data) as T;
  } catch {
    return null;
  }
}
