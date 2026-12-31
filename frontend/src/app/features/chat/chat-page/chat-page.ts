import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';

import { ChatTurnView } from '../chat-turn/chat-turn';
import { DocumentPanel } from '../document-panel/document-panel';
import { ChatStore } from '../state/chat-store';
import { DocumentsStore } from '../state/documents-store';

/** The main screen: documents on the left, the conversation on the right. */
@Component({
  selector: 'app-chat-page',
  imports: [DocumentPanel, ChatTurnView],
  providers: [DocumentsStore, ChatStore],
  templateUrl: './chat-page.html',
  styleUrl: './chat-page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPage implements OnInit {
  protected readonly chat = inject(ChatStore);
  protected readonly documents = inject(DocumentsStore);
  protected readonly question = signal('');

  ngOnInit(): void {
    this.documents.connect();
  }

  protected submit(event?: Event): void {
    event?.preventDefault();
    if (this.chat.asking() || !this.question().trim()) {
      return;
    }
    this.chat.ask(this.question());
    this.question.set('');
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
