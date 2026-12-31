import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, filter, map } from 'rxjs';

import { jsonData, readSse } from '@core/http/sse/sse-stream';

import { DocumentSummary } from '../models';

/** An event on the documents stream: it's live (`ready`), or a document changed. */
export type DocumentStreamEvent =
  | { type: 'ready' }
  | { type: 'document'; document: DocumentSummary };

@Injectable({ providedIn: 'root' })
export class DocumentsApi {
  private readonly http = inject(HttpClient);

  list(): Observable<DocumentSummary[]> {
    return this.http.get<DocumentSummary[]>('/api/documents');
  }

  /** Uploads one PDF. The reply comes quickly, with status QUEUED; processing continues in the background. */
  upload(file: File): Observable<DocumentSummary> {
    const form = new FormData();
    form.append('file', file, file.name);
    return this.http.post<DocumentSummary>('/api/documents', form);
  }

  /** Adds the sample PDF (or returns it if the user already has it). */
  addSample(): Observable<DocumentSummary> {
    return this.http.post<DocumentSummary>('/api/documents/sample', null);
  }

  /** The original PDF, for the viewer. */
  file(id: string): Observable<ArrayBuffer> {
    return this.http.get(`/api/documents/${encodeURIComponent(id)}/file`, { responseType: 'arraybuffer' });
  }

  delete(id: string): Observable<void> {
    return this.http.delete<void>(`/api/documents/${encodeURIComponent(id)}`);
  }

  /**
   * Live document changes (Server-Sent Events). Emits `ready` once the stream is connected;
   * load the list after that so no change is missed. The server ends the stream after a
   * while, which completes this observable; reconnect then.
   */
  events(): Observable<DocumentStreamEvent> {
    const headers = new HttpHeaders({ Accept: 'text/event-stream' });
    return readSse(
      this.http.get('/api/documents/events', {
        headers,
        observe: 'events',
        reportProgress: true,
        responseType: 'text',
      }),
    ).pipe(
      map((message): DocumentStreamEvent | null => {
        if (message.event === 'ready') {
          return { type: 'ready' };
        }
        const document = message.event === 'document' ? jsonData<DocumentSummary>(message) : null;
        return document ? { type: 'document', document } : null;
      }),
      filter((event) => event !== null),
    );
  }
}
