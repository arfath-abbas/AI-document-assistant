import type { PDFDocumentProxy } from 'pdfjs-dist';
import { LoadedPdf } from './pdf-documents';

/** Test stand-in for a pdf.js document: pages with the given lines of text, drawn nowhere. */
export function fakePdf(pages: string[][]): LoadedPdf & { rendered: number[] } {
  const rendered: number[] = [];
  const pdf = {
    numPages: pages.length,
    getPage: async (number: number) => ({
      getViewport: ({ scale }: { scale: number }) => ({
        width: 600 * scale,
        height: 800 * scale,
        scale,
        transform: [scale, 0, 0, -scale, 0, 800 * scale],
      }),
      render: () => {
        rendered.push(number);
        return { promise: Promise.resolve(), cancel: () => undefined };
      },
      getTextContent: async () => ({
        items: pages[number - 1].map((str, i) => ({
          str,
          transform: [10, 0, 0, 10, 50, 700 - 12 * i],
          width: str.length * 5,
        })),
      }),
    }),
  };
  return { pdf: pdf as unknown as PDFDocumentProxy, fileUrl: 'blob:test-pdf', rendered };
}
