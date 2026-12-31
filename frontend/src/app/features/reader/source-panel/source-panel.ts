import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { Citation } from '@core/api/models';
import { PdfPage } from '../pdf-page/pdf-page';
import { PdfDocuments } from '../pdf/pdf-documents';

/**
 * The source viewer: the cited page of the PDF with the passage marked, the passage text,
 * paging through the document, and opening the whole PDF in a new tab.
 */
@Component({
  selector: 'app-source-panel',
  imports: [PdfPage],
  templateUrl: './source-panel.html',
  styleUrl: './source-panel.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(keydown.escape)': 'closed.emit()' },
})
export class SourcePanel {
  readonly citation = input.required<Citation>();
  readonly closed = output<void>();

  private readonly pdfs = inject(PdfDocuments);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  /** The page shown; starts at the cited page and resets when another source is opened. */
  protected readonly page = linkedSignal(() => this.citation().page);
  protected readonly pageCount = signal<number | null>(null);
  protected readonly openError = signal(false);

  constructor() {
    // Move focus here whenever a source is opened, so keyboard and screen reader users follow
    let rendered = false;
    afterNextRender(() => {
      rendered = true;
      this.heading().nativeElement.focus();
    });
    effect(() => {
      this.citation();
      if (rendered) {
        this.heading().nativeElement.focus();
      }
    });
  }

  protected go(page: number): void {
    const last = this.pageCount() ?? page;
    this.page.set(Math.min(Math.max(1, page), last));
  }

  /** The button disappears once there, so focus moves to the heading rather than being lost. */
  protected backToCitedPage(): void {
    this.go(this.citation().page);
    this.heading().nativeElement.focus();
  }

  protected async openWholePdf(): Promise<void> {
    this.openError.set(false);
    try {
      const { fileUrl } = await this.pdfs.load(this.citation().documentId);
      window.open(`${fileUrl}#page=${this.page()}`, '_blank', 'noopener');
    } catch {
      this.openError.set(true);
    }
  }
}
