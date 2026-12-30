import { Injectable, computed, inject, signal } from '@angular/core';
import { Subscription, takeWhile } from 'rxjs';

import { AnswersApi } from '@core/api/answers-api';
import { DocumentsApi } from '@core/api/documents-api';
import { Citation, DocumentSummary } from '@core/api/models';
import { problemMessage } from '@core/http/problem';

export type TurnStatus = 'streaming' | 'done' | 'error' | 'stopped';

/** One question and its answer. */
export interface Turn {
  id: number;
  question: string;
  status: TurnStatus;
  /** Streamed text while `streaming`; the final cleaned answer once `done`. */
  text: string;
  found: boolean;
  citations: Citation[];
  error?: string;
}

/**
 * State of the chat screen, held in signals: the user's documents, which ones to search,
 * and the conversation. One question at a time (the free LLM quota is small).
 */
@Injectable()
export class ChatStore {
  private readonly documentsApi = inject(DocumentsApi);
  private readonly answersApi = inject(AnswersApi);

  readonly documents = signal<DocumentSummary[]>([]);
  readonly documentsError = signal<string | null>(null);
  /** Documents to search; empty means all of them. */
  readonly selectedIds = signal<ReadonlySet<string>>(new Set());
  readonly uploading = signal<string | null>(null);
  readonly uploadError = signal<string | null>(null);
  readonly turns = signal<Turn[]>([]);

  readonly asking = computed(() => this.turns().some((t) => t.status === 'streaming'));
  readonly hasDocuments = computed(() => this.documents().length > 0);

  private nextId = 1;
  private answerSubscription?: Subscription;

  loadDocuments(): void {
    this.documentsApi.list().subscribe({
      next: (documents) => {
        this.documents.set(documents);
        this.documentsError.set(null);
      },
      error: (error) => this.documentsError.set(problemMessage(error)),
    });
  }

  upload(file: File): void {
    if (this.uploading()) {
      return; // one upload at a time; the button is disabled too
    }
    this.uploading.set(file.name);
    this.uploadError.set(null);
    this.documentsApi.upload(file).subscribe({
      next: (document) => {
        this.documents.update((list) => [document, ...list.filter((d) => d.id !== document.id)]);
        this.uploading.set(null);
      },
      error: (error) => {
        this.uploadError.set(problemMessage(error));
        this.uploading.set(null);
      },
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

  ask(question: string): void {
    const text = question.trim();
    if (!text || this.asking()) {
      return;
    }
    const id = this.nextId++;
    this.turns.update((turns) => [
      ...turns,
      { id, question: text, status: 'streaming', text: '', found: true, citations: [] },
    ]);
    this.answerSubscription = this.answersApi
      .stream(text, [...this.selectedIds()])
      .pipe(takeWhile((event) => event.type === 'token', true)) // done or error ends it
      .subscribe({
      next: (event) => {
        switch (event.type) {
          case 'token':
            this.updateTurn(id, (t) => ({ ...t, text: t.text + event.text }));
            break;
          case 'done':
            this.updateTurn(id, (t) => ({
              ...t,
              status: 'done',
              text: event.answer.answer,
              found: event.answer.found,
              citations: event.answer.citations,
            }));
            break;
          case 'error':
            this.updateTurn(id, (t) => ({ ...t, status: 'error', error: event.message }));
            break;
        }
      },
    });
  }

  /** Stops the answer being written; the request is aborted, so the model stops too. */
  stop(): void {
    this.answerSubscription?.unsubscribe();
    this.turns.update((turns) =>
      turns.map((t) => (t.status === 'streaming' ? { ...t, status: 'stopped' } : t)),
    );
  }

  private updateTurn(id: number, change: (turn: Turn) => Turn): void {
    this.turns.update((turns) => turns.map((t) => (t.id === id ? change(t) : t)));
  }
}
