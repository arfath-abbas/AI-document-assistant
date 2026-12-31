import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { DocumentSummary } from '@core/api/models';

/** One document in the list: name, processing status (with progress), tick box, remove. */
@Component({
  selector: 'app-document-item',
  templateUrl: './document-item.html',
  styleUrl: './document-item.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DocumentItem {
  readonly document = input.required<DocumentSummary>();
  readonly selected = input(false);
  readonly disabled = input(false);

  readonly toggled = output<void>();
  readonly removed = output<void>();

  protected readonly ready = computed(() => this.document().status === 'READY');
  protected readonly working = computed(() =>
    ['QUEUED', 'READING', 'EMBEDDING'].includes(this.document().status),
  );

  /** 0–100 while embedding, otherwise null. */
  protected readonly percent = computed(() => {
    const d = this.document();
    return d.status === 'EMBEDDING' && d.progressTotal > 0
      ? Math.round((100 * d.progressDone) / d.progressTotal)
      : null;
  });

  protected readonly statusText = computed(() => {
    const d = this.document();
    switch (d.status) {
      case 'QUEUED':
        return d.error ?? 'Waiting to be processed…';
      case 'READING':
        return 'Reading the text…';
      case 'EMBEDDING':
        return `Indexing passages: ${d.progressDone} of ${d.progressTotal}`;
      case 'READY':
        return `${d.pageCount} ${d.pageCount === 1 ? 'page' : 'pages'}`;
      case 'FAILED':
        return d.error ?? 'Could not be processed.';
    }
  });
}
