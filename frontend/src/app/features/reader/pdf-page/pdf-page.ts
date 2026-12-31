import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { PDFPageProxy, PageViewport, RenderTask } from 'pdfjs-dist';
import { MarkRect, locatePassage, markRects } from '../highlight/passage-match';
import { PdfDocuments } from '../pdf/pdf-documents';

/** Ignore width changes smaller than this (scroll bars appearing, rounding). */
const MIN_RESIZE_PX = 4;

/**
 * One page of a user's PDF, drawn to fit the available width, with the cited passage marked
 * like a highlighter. Redraws sharply when the width changes.
 */
@Component({
  selector: 'app-pdf-page',
  templateUrl: './pdf-page.html',
  styleUrl: './pdf-page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PdfPage {
  readonly documentId = input.required<string>();
  readonly page = input.required<number>();
  /** The passage to mark on this page; null for none. */
  readonly passage = input<string | null>(null);
  readonly label = input('PDF page');
  /** The document's page count, once it's loaded. */
  readonly loaded = output<number>();

  private readonly pdfs = inject(PdfDocuments);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly marks = signal<MarkRect[]>([]);
  /** null: nothing to mark; false: the passage couldn't be found on the page. */
  protected readonly marked = signal<boolean | null>(null);
  protected readonly ratio = signal('17 / 22');

  private readonly width = signal(0);
  private renderTask?: RenderTask;
  private run = 0;
  private shown = '';

  constructor() {
    let observer: ResizeObserver | undefined;
    afterNextRender(() => {
      const element = this.host.nativeElement;
      const measure = (width: number) => {
        if (Math.abs(width - this.width()) >= MIN_RESIZE_PX) {
          this.width.set(Math.round(width));
        }
      };
      if (typeof ResizeObserver === 'undefined') {
        measure(element.clientWidth || 600);
        return;
      }
      observer = new ResizeObserver(([entry]) => measure(entry.contentRect.width));
      observer.observe(element);
    });
    effect(() => {
      const target = { id: this.documentId(), page: this.page(), passage: this.passage() };
      const width = this.width();
      if (width > 0) {
        void this.draw(target.id, target.page, target.passage, width);
      }
    });
    inject(DestroyRef).onDestroy(() => {
      observer?.disconnect();
      this.run++;
      this.renderTask?.cancel();
    });
  }

  private async draw(documentId: string, pageNumber: number, passage: string | null, width: number): Promise<void> {
    const run = ++this.run;
    this.renderTask?.cancel();
    const target = `${documentId}#${pageNumber}#${passage}`;
    const newTarget = target !== this.shown;
    if (newTarget) {
      this.status.set('loading');
      this.marks.set([]);
      this.marked.set(null);
    }
    try {
      const { pdf } = await this.pdfs.load(documentId);
      if (run !== this.run) {
        return;
      }
      this.loaded.emit(pdf.numPages);
      const page = await pdf.getPage(Math.min(Math.max(1, pageNumber), pdf.numPages));
      const base = page.getViewport({ scale: 1 });
      this.ratio.set(`${base.width} / ${base.height}`);

      const viewport = page.getViewport({ scale: (width / base.width) * (window.devicePixelRatio || 1) });
      const canvas = this.canvas().nativeElement;
      canvas.width = Math.floor(viewport.width);
      canvas.height = Math.floor(viewport.height);
      this.renderTask = page.render({ canvas, viewport });
      const marks = passage && newTarget ? await findMarks(page, passage, base) : this.marks();
      await this.renderTask.promise;
      if (run !== this.run) {
        return;
      }
      this.marks.set(marks);
      if (newTarget) {
        this.marked.set(passage ? marks.length > 0 : null);
        this.shown = target;
        if (marks.length) {
          this.scrollToMark();
        }
      }
      this.status.set('ready');
    } catch (error) {
      if (run !== this.run || (error as Error)?.name === 'RenderingCancelledException') {
        return;
      }
      console.error('Could not show the PDF page', error);
      this.status.set('error');
    }
  }

  /** Brings the passage into view once the marks are on screen. */
  private scrollToMark(): void {
    setTimeout(() =>
      this.host.nativeElement.querySelector('.mark')?.scrollIntoView?.({ block: 'center', behavior: 'smooth' }),
    );
  }
}

async function findMarks(page: PDFPageProxy, passage: string, viewport: PageViewport): Promise<MarkRect[]> {
  const content = await page.getTextContent();
  const items = content.items.filter((item): item is Extract<typeof item, { str: string }> => 'str' in item);
  const span = locatePassage(items, passage);
  return span ? markRects(items, span, viewport) : [];
}
