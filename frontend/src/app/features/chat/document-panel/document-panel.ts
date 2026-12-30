import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { ChatStore } from '../state/chat-store';

/** Upload button and the list of documents, with checkboxes to limit the search. */
@Component({
  selector: 'app-document-panel',
  templateUrl: './document-panel.html',
  styleUrl: './document-panel.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DocumentPanel {
  protected readonly store = inject(ChatStore);

  protected onFileChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = ''; // so choosing the same file again still triggers a change
    if (file) {
      this.store.upload(file);
    }
  }
}
