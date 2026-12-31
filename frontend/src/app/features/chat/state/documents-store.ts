import { DestroyRef, Injectable, InjectionToken, computed, inject, signal } from '@angular/core';
import { Subscription, concatMap, finalize, from, repeat, retry, timer } from 'rxjs';

import { DocumentsApi } from '@core/api/documents/documents-api';
import { DocumentSummary } from '@core/api/models';
import { problemMessage } from '@core/http/problem';

/** First wait before reconnecting the event stream; doubles after each failure, up to 30 times this. */
export const RECONNECT_DELAY_MS = new InjectionToken<number>('RECONNECT_DELAY_MS', {
  factory: () => 1000,
});

/**
 * The user's documents, kept up to date live: uploads are processed in the background and
 * the server pushes each status change (queued, reading, embedding n of m, ready, failed).
 *
 * Loading: connect to the event stream first, then load the list once the stream says it's
 * live, so no change can fall between the two. Changes that arrive while the list is loading
 * are applied on top of it. When two copies of a document meet, the newer `updatedAt` wins.
 */
@Injectable()
export class DocumentsStore {
  private readonly api = inject(DocumentsApi);
  private readonly reconnectDelay = inject(RECONNECT_DELAY_MS);

  readonly documents = signal<DocumentSummary[]>([]);
  readonly loadError = signal<string | null>(null);
  /** "Uploading 2 of 3: name.pdf" while files are being sent; null otherwise. */
  readonly uploading = signal<string | null>(null);
  readonly uploadError = signal<string | null>(null);
  /** A delete in progress (one at a time). */
  readonly deleting = signal<string | null>(null);
  readonly addingSample = signal(false);
  /** Documents to search; empty means all ready ones. */
  readonly selectedIds = signal<ReadonlySet<string>>(new Set());

  readonly hasDocuments = computed(() => this.documents().length > 0);
  readonly hasReady = computed(() => this.documents().some((d) => d.status === 'READY'));
  /** Upload or delete under way: the panel shows a busy overlay and blocks more clicks. */
  readonly busy = computed(
    () => this.uploading() !== null || this.deleting() !== null || this.addingSample(),
  );

  private listLoading = false;
  private changesWhileLoading: DocumentSummary[] = [];
  private eventsSubscription?: Subscription;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.eventsSubscription?.unsubscribe());
  }

  /** Starts following changes (and loads the list). Reconnects by itself with a growing wait. */
  connect(): void {
    this.eventsSubscription?.unsubscribe();
    this.eventsSubscription = this.api
      .events()
      .pipe(
        // The server ends the stream every 30 minutes: reconnect after a second. If it fails,
        // wait 1 s, 2 s, 4 s... up to 30 s; a successful event resets the wait.
        repeat({ delay: this.reconnectDelay }),
        retry({
          delay: (_, attempt) =>
            timer(this.reconnectDelay * Math.min(30, 2 ** (attempt - 1))),
          resetOnSuccess: true,
        }),
      )
      .subscribe((event) => {
        if (event.type === 'ready') {
          this.loadList();
        } else if (this.listLoading) {
          this.changesWhileLoading.push(event.document);
        } else {
          this.upsert(event.document);
        }
      });
  }

  /** Uploads files one after another. Each appears at once as QUEUED; the rest is pushed live. */
  upload(files: File[]): void {
    if (this.busy() || files.length === 0) {
      return; // blocked while busy; the controls are disabled too
    }
    this.uploadError.set(null);
    from(files)
      .pipe(
        concatMap((file, index) => {
          this.uploading.set(
            files.length === 1 ? file.name : `${index + 1} of ${files.length}: ${file.name}`,
          );
          return this.api.upload(file);
        }),
        finalize(() => this.uploading.set(null)),
      )
      .subscribe({
        next: (document) => this.upsert(document),
        error: (error) => this.uploadError.set(problemMessage(error)),
      });
  }

  /** Adds the sample PDF; if the user already has it, nothing changes. */
  addSample(): void {
    if (this.busy()) {
      return;
    }
    this.addingSample.set(true);
    this.uploadError.set(null);
    this.api
      .addSample()
      .pipe(finalize(() => this.addingSample.set(false)))
      .subscribe({
        next: (document) => this.upsert(document),
        error: (error) => this.uploadError.set(problemMessage(error)),
      });
  }

  delete(id: string): void {
    if (this.busy()) {
      return;
    }
    this.deleting.set(id);
    this.uploadError.set(null);
    this.api
      .delete(id)
      .pipe(finalize(() => this.deleting.set(null)))
      .subscribe({
        next: () => this.remove(id),
        error: (error) => this.uploadError.set(problemMessage(error)),
      });
  }

  toggleSelected(id: string): void {
    this.selectedIds.update((current) => {
      const next = new Set(current);
      if (!next.delete(id)) {
        next.add(id);
      }
      return next;
    });
  }

  /** The documents to search: the ticked ones that are ready, or none (meaning all). */
  searchIds(): string[] {
    const ready = new Set(this.documents().filter((d) => d.status === 'READY').map((d) => d.id));
    return [...this.selectedIds()].filter((id) => ready.has(id));
  }

  private loadList(): void {
    this.listLoading = true;
    this.changesWhileLoading = [];
    this.api
      .list()
      .pipe(finalize(() => (this.listLoading = false)))
      .subscribe({
        next: (documents) => {
          this.documents.set(sortNewestFirst(documents));
          this.loadError.set(null);
          this.changesWhileLoading.forEach((d) => this.upsert(d));
          this.changesWhileLoading = [];
        },
        error: (error) => this.loadError.set(problemMessage(error)),
      });
  }

  private upsert(document: DocumentSummary): void {
    this.documents.update((list) => {
      const existing = list.find((d) => d.id === document.id);
      if (existing && existing.updatedAt > document.updatedAt) {
        return list; // older news
      }
      return sortNewestFirst([document, ...list.filter((d) => d.id !== document.id)]);
    });
  }

  private remove(id: string): void {
    this.documents.update((list) => list.filter((d) => d.id !== id));
    this.selectedIds.update((current) => {
      const next = new Set(current);
      next.delete(id);
      return next;
    });
  }
}

function sortNewestFirst(documents: DocumentSummary[]): DocumentSummary[] {
  return [...documents].sort((a, b) => b.createdAt.localeCompare(a.createdAt));
}
