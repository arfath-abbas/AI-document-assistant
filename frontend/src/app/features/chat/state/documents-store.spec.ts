import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { EMPTY, Observable, Subject, defer, of, throwError } from 'rxjs';

import { DocumentStreamEvent, DocumentsApi } from '@core/api/documents/documents-api';
import { DocumentSummary } from '@core/api/models';

import { DocumentsStore, RECONNECT_DELAY_MS } from './documents-store';

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

function doc(id: string, changes: Partial<DocumentSummary> = {}): DocumentSummary {
  return {
    id,
    filename: `${id}.pdf`,
    sizeBytes: 1000,
    pageCount: 2,
    passageCount: 3,
    status: 'READY',
    progressDone: 3,
    progressTotal: 3,
    error: null,
    createdAt: `2026-12-31T00:00:0${id.slice(-1)}Z`,
    updatedAt: '2026-12-31T00:00:10Z',
    ...changes,
  };
}

describe('DocumentsStore', () => {
  let store: DocumentsStore;
  let events: Subject<DocumentStreamEvent>;
  let list: Subject<DocumentSummary[]>;
  let api: {
    events: ReturnType<typeof vi.fn>;
    list: ReturnType<typeof vi.fn>;
    upload: ReturnType<typeof vi.fn>;
    delete: ReturnType<typeof vi.fn>;
    addSample: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    events = new Subject();
    list = new Subject();
    api = {
      events: vi.fn(() => events.asObservable()),
      list: vi.fn(() => list.asObservable()),
      upload: vi.fn(),
      delete: vi.fn(),
      addSample: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [
        DocumentsStore,
        { provide: DocumentsApi, useValue: api },
        { provide: RECONNECT_DELAY_MS, useValue: 100 },
      ],
    });
    store = TestBed.inject(DocumentsStore);
  });

  it('loads the list once the event stream is live, and applies changes that arrived meanwhile', () => {
    store.connect();
    expect(api.list).not.toHaveBeenCalled();

    events.next({ type: 'ready' });
    expect(api.list).toHaveBeenCalledTimes(1);
    events.next({
      type: 'document',
      document: doc('d1', { status: 'EMBEDDING', updatedAt: '2026-12-31T00:00:20Z' }),
    });
    list.next([doc('d1', { status: 'READING', updatedAt: '2026-12-31T00:00:15Z' }), doc('d2')]);
    list.complete();

    expect(store.documents().map((d) => [d.id, d.status])).toEqual([
      ['d2', 'READY'],
      ['d1', 'EMBEDDING'],
    ]);
  });

  it('keeps the newest version of a document', () => {
    store.connect();
    events.next({ type: 'ready' });
    list.next([doc('d1', { status: 'READY', updatedAt: '2026-12-31T00:00:30Z' })]);
    list.complete();

    events.next({ type: 'document', document: doc('d1', { status: 'EMBEDDING', updatedAt: '2026-12-31T00:00:20Z' }) });

    expect(store.documents()[0].status).toBe('READY');
  });

  it('uploads several files one after another and shows each as queued', () => {
    api.upload.mockImplementation((file: File) => of(doc(file.name.replace('.pdf', ''), { status: 'QUEUED' })));

    store.upload([new File(['%PDF-'], 'u1.pdf'), new File(['%PDF-'], 'u2.pdf')]);

    expect(api.upload).toHaveBeenCalledTimes(2);
    expect(store.documents().map((d) => d.id).sort()).toEqual(['u1', 'u2']);
    expect(store.uploading()).toBeNull();
    expect(store.busy()).toBe(false);
  });

  it('blocks a second upload while one is running', () => {
    const pending = new Subject<DocumentSummary>();
    api.upload.mockReturnValue(pending);

    store.upload([new File(['%PDF-'], 'a.pdf')]);
    expect(store.uploading()).toBe('a.pdf');
    expect(store.busy()).toBe(true);
    store.upload([new File(['%PDF-'], 'b.pdf')]);

    expect(api.upload).toHaveBeenCalledTimes(1);
  });

  it('shows the reason an upload was refused', () => {
    api.upload.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 422, error: { detail: 'The file is not a PDF.' } })),
    );

    store.upload([new File(['hello'], 'notes.pdf')]);

    expect(store.uploadError()).toBe('The file is not a PDF.');
    expect(store.uploading()).toBeNull();
  });

  it('removes a deleted document and its tick', () => {
    store.connect();
    events.next({ type: 'ready' });
    list.next([doc('d1'), doc('d2')]);
    list.complete();
    store.toggleSelected('d1');
    api.delete.mockReturnValue(of(undefined));

    store.delete('d1');

    expect(store.documents().map((d) => d.id)).toEqual(['d2']);
    expect(store.selectedIds().has('d1')).toBe(false);
    expect(store.deleting()).toBeNull();
  });

  it('searches only ticked documents that are ready', () => {
    store.connect();
    events.next({ type: 'ready' });
    list.next([doc('d1'), doc('d2', { status: 'EMBEDDING' }), doc('d3')]);
    list.complete();

    expect(store.searchIds()).toEqual([]);
    store.toggleSelected('d1');
    store.toggleSelected('d2');
    expect(store.searchIds()).toEqual(['d1']);
  });

  // Reconnecting re-subscribes to the stream (for HttpClient, a new request), so count subscriptions
  function countingStream(source: () => Observable<DocumentStreamEvent>) {
    let subscriptions = 0;
    api.events.mockReturnValue(defer(() => (subscriptions++, source())));
    return () => subscriptions;
  }

  it('reconnects when the stream ends', async () => {
    const subscriptions = countingStream(() => EMPTY);
    store.connect();
    expect(subscriptions()).toBe(1);

    await wait(250); // reconnect delay is 100 ms in these tests
    expect(subscriptions()).toBeGreaterThanOrEqual(2);
    store['eventsSubscription']?.unsubscribe();
  });

  it('reconnects after an error, waiting longer each time', async () => {
    const subscriptions = countingStream(() => throwError(() => new Error('offline')));
    store.connect();
    expect(subscriptions()).toBe(1);

    await wait(150); // first retry after 100 ms
    expect(subscriptions()).toBe(2);
    await wait(100); // second waits 200 ms (due at 300 ms): not yet
    expect(subscriptions()).toBe(2);
    await wait(150);
    expect(subscriptions()).toBe(3);
    store['eventsSubscription']?.unsubscribe();
  });

  it('adds the sample PDF behind the busy overlay', () => {
    const reply = new Subject<DocumentSummary>();
    api.addSample.mockReturnValue(reply.asObservable());

    store.addSample();
    store.addSample(); // a second click while busy does nothing

    expect(api.addSample).toHaveBeenCalledTimes(1);
    expect(store.busy()).toBe(true);
    reply.next(doc('d1', { status: 'QUEUED' }));
    reply.complete();
    expect(store.busy()).toBe(false);
    expect(store.documents().map((d) => d.status)).toEqual(['QUEUED']);
  });

  it('shows why the sample could not be added', () => {
    api.addSample.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

    store.addSample();

    expect(store.uploadError()).toBeTruthy();
    expect(store.busy()).toBe(false);
  });
});