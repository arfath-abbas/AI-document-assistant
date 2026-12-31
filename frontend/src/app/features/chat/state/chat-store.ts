import { Injectable, computed, inject, signal } from '@angular/core';
import { Subscription, finalize, takeWhile } from 'rxjs';

import { AnswersApi } from '@core/api/answers/answers-api';
import { Citation } from '@core/api/models';

import { DocumentsStore } from './documents-store';
import { UsageStore } from './usage-store';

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

/** A cited passage the user opened, and the answer it belongs to. */
export interface OpenSource {
  turnId: number;
  citation: Citation;
}

/**
 * The conversation, held in signals. One question at a time (the free LLM quota is small).
 * Which documents to search comes from the {@link DocumentsStore}.
 */
@Injectable()
export class ChatStore {
  private readonly answersApi = inject(AnswersApi);
  private readonly documents = inject(DocumentsStore);
  private readonly usage = inject(UsageStore);

  readonly turns = signal<Turn[]>([]);
  readonly asking = computed(() => this.turns().some((t) => t.status === 'streaming'));
  /** The source open in the viewer, if any. */
  readonly source = signal<OpenSource | null>(null);

  private nextId = 1;
  private answerSubscription?: Subscription;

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
      .stream(text, this.documents.searchIds())
      .pipe(
        takeWhile((event) => event.type === 'token', true), // done or error ends it
        finalize(() => this.usage.refresh()), // one question fewer left (or not, if it failed)
      )
      .subscribe((event) => {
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
      });
  }

  openSource(turnId: number, citation: Citation): void {
    this.source.set({ turnId, citation });
  }

  closeSource(): void {
    this.source.set(null);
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
