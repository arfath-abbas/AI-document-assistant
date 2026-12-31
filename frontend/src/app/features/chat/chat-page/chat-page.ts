import { ChangeDetectionStrategy, Component, OnInit, computed, effect, inject, signal } from '@angular/core';
import { Citation } from '@core/api/models';
import { SourcePanel } from '@features/reader/source-panel/source-panel';
import { ChatTurnView } from '../chat-turn/chat-turn';
import { DocumentPanel } from '../document-panel/document-panel';
import { SAMPLE_FILENAME, SAMPLE_QUESTIONS } from '../sample/sample-questions';
import { ChatStore, Turn } from '../state/chat-store';
import { DocumentsStore } from '../state/documents-store';
import { UsageStore } from '../state/usage-store';

/** Which pane is shown on narrow screens, where only one fits. */
export type Pane = 'library' | 'chat' | 'source';

/**
 * The reading room: the library on the left, the conversation in the middle, and the source
 * viewer on the right once a citation is opened (over the conversation on medium screens;
 * one pane at a time, with a switcher, on phones).
 */
@Component({
  selector: 'app-chat-page',
  imports: [DocumentPanel, ChatTurnView, SourcePanel],
  providers: [DocumentsStore, ChatStore, UsageStore],
  templateUrl: './chat-page.html',
  styleUrl: './chat-page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPage implements OnInit {
  protected readonly chat = inject(ChatStore);
  protected readonly documents = inject(DocumentsStore);
  protected readonly usage = inject(UsageStore);
  protected readonly question = signal('');
  protected readonly pane = signal<Pane>('chat');
  protected readonly sampleQuestions = SAMPLE_QUESTIONS;
  protected readonly sampleReady = computed(() =>
    this.documents.documents().some((d) => d.filename === SAMPLE_FILENAME && d.status === 'READY'),
  );

  /**
   * Told to screen readers (polite live region): when the answer is being looked for and when
   * it's complete. The streamed text itself isn't announced word by word, which would be noise.
   */
  protected readonly announcement = computed(() => {
    const turn = this.chat.turns().at(-1);
    switch (turn?.status) {
      case 'streaming':
        return 'Searching your documents.';
      case 'done': {
        if (!turn.found) {
          return 'Answer complete: not found in your documents.';
        }
        const sources = turn.citations.length;
        return `Answer complete, with ${sources} ${sources === 1 ? 'source' : 'sources'}.`;
      }
      case 'stopped':
        return 'Stopped.';
      default:
        return ''; // errors are announced by their own alert
    }
  });

  /** Where focus was before the viewer opened, to go back there when it closes. */
  private returnFocusTo: HTMLElement | null = null;

  constructor() {
    // A removed document can't be shown any more
    effect(() => {
      const source = this.chat.source();
      if (source && !this.documents.documents().some((d) => d.id === source.citation.documentId)) {
        this.closeSource();
      }
    });
  }

  ngOnInit(): void {
    this.documents.connect();
    this.usage.refresh();
  }

  protected openSource(turn: Turn, citation: Citation): void {
    if (!this.chat.source()) {
      this.returnFocusTo = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    }
    this.chat.openSource(turn.id, citation);
    this.pane.set('source');
  }

  protected closeSource(): void {
    this.chat.closeSource();
    if (this.pane() === 'source') {
      this.pane.set('chat');
    }
    this.returnFocusTo?.focus();
    this.returnFocusTo = null;
  }

  protected activeNumber(turn: Turn): number | null {
    const source = this.chat.source();
    return source?.turnId === turn.id ? source.citation.number : null;
  }

  protected submit(event?: Event): void {
    event?.preventDefault();
    if (this.chat.asking() || !this.question().trim() || this.usage.questionsBlocked()) {
      return;
    }
    this.chat.ask(this.question());
    this.question.set('');
    this.pane.set('chat');
  }

  protected askSample(question: string): void {
    this.question.set(question);
    this.submit();
  }

  /** Enter sends; Shift+Enter starts a new line. */
  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      this.submit(event);
    }
  }

  protected onInput(event: Event): void {
    this.question.set((event.target as HTMLTextAreaElement).value);
  }
}
