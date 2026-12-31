import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import { DocumentSummary } from '@core/api/models';
import { BusyOverlay } from '@shared/busy-overlay/busy-overlay';

import { DocumentItem } from '../document-item/document-item';
import { DocumentsStore } from '../state/documents-store';
import { UsageStore } from '../state/usage-store';

/** The library: upload button, the sample PDF, and the documents with tick boxes to limit the search. */
@Component({
  selector: 'app-document-panel',
  imports: [DocumentItem, BusyOverlay],
  templateUrl: './document-panel.html',
  styleUrl: './document-panel.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DocumentPanel {
  protected readonly store = inject(DocumentsStore);
  protected readonly usage = inject(UsageStore);
  /** The user has as many documents as allowed: no more uploads until one is removed. */
  protected readonly full = computed(() => this.store.documents().length >= this.usage.documentsMax());
  protected readonly locked = computed(() => this.store.busy() || this.full());

  protected readonly busyLabel = computed(() => {
    const uploading = this.store.uploading();
    if (uploading) {
      return `Uploading ${uploading}`;
    }
    if (this.store.addingSample()) {
      return 'Adding the sample PDF';
    }
    const deleting = this.store.documents().find((d) => d.id === this.store.deleting());
    return deleting ? `Removing ${deleting.filename}` : 'Working…';
  });

  protected onFilesChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    const files = [...(input.files ?? [])];
    input.value = ''; // so choosing the same file again still triggers a change
    this.store.upload(files);
  }

  protected remove(document: DocumentSummary): void {
    if (confirm(`Remove "${document.filename}"? Its passages are deleted and it can't be searched any more.`)) {
      this.store.delete(document.id);
    }
  }
}
