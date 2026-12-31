import { DOCUMENT, Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { DocumentsApi } from '@core/api/documents/documents-api';

/** A loaded PDF: pdf.js's document for rendering, and the file for "open the whole PDF". */
export interface LoadedPdf {
  pdf: PDFDocumentProxy;
  /** An object URL of the original file, valid while it stays loaded. */
  fileUrl: string;
}

type Entry = LoadedPdf & { release: () => void };

/** How many PDFs stay loaded; opening sources across several documents doesn't refetch them. */
const KEEP = 3;

/**
 * Loads users' PDFs for the source viewer. pdf.js (Apache 2.0) is only downloaded the first
 * time a source is opened, and its worker, fonts and decoders come from `/pdfjs/` (copied
 * from the package at build time, see angular.json).
 */
@Injectable({ providedIn: 'root' })
export class PdfDocuments {
  private readonly api = inject(DocumentsApi);
  private readonly base = new URL('pdfjs/', inject(DOCUMENT).baseURI).href;
  private readonly loaded = new Map<string, Promise<Entry>>();

  load(documentId: string): Promise<LoadedPdf> {
    let entry = this.loaded.get(documentId);
    if (entry) {
      // Most recently used goes to the end
      this.loaded.delete(documentId);
    } else {
      entry = this.fetch(documentId);
      entry.catch(() => this.loaded.delete(documentId)); // try again next time
    }
    this.loaded.set(documentId, entry);
    this.evictOldest();
    return entry;
  }

  private async fetch(documentId: string): Promise<Entry> {
    const [pdfjs, bytes] = await Promise.all([import('pdfjs-dist'), firstValueFrom(this.api.file(documentId))]);
    pdfjs.GlobalWorkerOptions.workerSrc = `${this.base}pdf.worker.min.mjs`;
    // pdf.js may take over the buffer it's given, so the file URL is made from a copy first
    const fileUrl = URL.createObjectURL(new Blob([bytes], { type: 'application/pdf' }));
    try {
      const task = pdfjs.getDocument({
        data: new Uint8Array(bytes),
        cMapUrl: `${this.base}cmaps/`,
        iccUrl: `${this.base}iccs/`,
        standardFontDataUrl: `${this.base}standard_fonts/`,
        wasmUrl: `${this.base}wasm/`,
        enableXfa: false,
      });
      const pdf = await task.promise;
      return { pdf, fileUrl, release: () => void task.destroy() };
    } catch (error) {
      URL.revokeObjectURL(fileUrl);
      throw error;
    }
  }

  private evictOldest(): void {
    while (this.loaded.size > KEEP) {
      const [oldestId, oldest] = this.loaded.entries().next().value!;
      this.loaded.delete(oldestId);
      oldest
        .then(({ fileUrl, release }) => {
          URL.revokeObjectURL(fileUrl);
          release();
        })
        .catch(() => undefined);
    }
  }
}
