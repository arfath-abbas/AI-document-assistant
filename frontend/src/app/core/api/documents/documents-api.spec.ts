import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { DocumentStreamEvent, DocumentsApi } from './documents-api';

describe('DocumentsApi', () => {
  let api: DocumentsApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(DocumentsApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the live events stream', () => {
    const events: DocumentStreamEvent[] = [];
    let completed = false;
    api.events().subscribe({ next: (e) => events.push(e), complete: () => (completed = true) });
    const req = http.expectOne('/api/documents/events');
    expect(req.request.headers.get('Accept')).toBe('text/event-stream');

    const doc = { id: 'd1', status: 'READING' };
    let text = 'event:ready\ndata:{}\n\n';
    req.event({ type: HttpEventType.DownloadProgress, loaded: text.length, partialText: text });
    text += ':keep-alive\n\nevent:document\ndata:' + JSON.stringify(doc) + '\n\n';
    req.flush(text);

    expect(events).toEqual([{ type: 'ready' }, { type: 'document', document: doc }]);
    expect(completed).toBe(true);
  });

  it('uploads as a form and deletes by id', () => {
    api.upload(new File(['%PDF-'], 'a.pdf')).subscribe();
    const upload = http.expectOne('/api/documents');
    expect(upload.request.method).toBe('POST');
    expect((upload.request.body as FormData).get('file')).toBeInstanceOf(File);
    upload.flush({});

    api.delete('d 1').subscribe();
    const remove = http.expectOne('/api/documents/d%201');
    expect(remove.request.method).toBe('DELETE');
    remove.flush(null);
  });

  it('adds the sample and fetches original files as bytes', () => {
    api.addSample().subscribe();
    const sample = http.expectOne('/api/documents/sample');
    expect(sample.request.method).toBe('POST');
    sample.flush({});

    let bytes: ArrayBuffer | undefined;
    api.file('d 1').subscribe((b) => (bytes = b));
    const file = http.expectOne('/api/documents/d%201/file');
    expect(file.request.responseType).toBe('arraybuffer');
    file.flush(new ArrayBuffer(4));
    expect(bytes?.byteLength).toBe(4);
  });
});
