import { ComponentFixture, TestBed } from '@angular/core/testing';
import { fakePdf } from '../pdf/fake-pdf';
import { PdfDocuments } from '../pdf/pdf-documents';
import { PdfPage } from './pdf-page';

describe('PdfPage', () => {
  let load: ReturnType<typeof vi.fn>;
  let fixture: ComponentFixture<PdfPage>;
  let element: HTMLElement;
  let pageCounts: number[];

  const doc = fakePdf([['Cover'], ['Invoices are due within', '45 days of the invoice date.', 'Other text.']]);

  async function render(page: number, passage: string | null) {
    TestBed.configureTestingModule({ providers: [{ provide: PdfDocuments, useValue: { load } }] });
    fixture = TestBed.createComponent(PdfPage);
    fixture.componentRef.setInput('documentId', 'd1');
    fixture.componentRef.setInput('page', page);
    fixture.componentRef.setInput('passage', passage);
    pageCounts = [];
    fixture.componentInstance.loaded.subscribe((n) => pageCounts.push(n));
    element = fixture.nativeElement as HTMLElement;
    await settle();
  }

  async function settle() {
    for (let i = 0; i < 5; i++) {
      await fixture.whenStable();
      await new Promise((resolve) => setTimeout(resolve));
    }
  }

  beforeEach(() => {
    load = vi.fn().mockResolvedValue(doc);
  });

  it('draws the page and marks the passage, one mark per line', async () => {
    await render(2, 'Invoices are due within 45 days of the invoice date.');

    expect(load).toHaveBeenCalledWith('d1');
    expect(pageCounts).toContain(2);
    expect(element.querySelectorAll('.mark')).toHaveLength(2);
    expect(element.querySelector('.note')).toBeNull();
    expect(element.querySelector('.sheet')?.getAttribute('style')).toContain('aspect-ratio: 600 / 800');
  });

  it('says so when the passage cannot be found on the page', async () => {
    await render(1, 'Invoices are due within 45 days of the invoice date.');

    expect(element.querySelectorAll('.mark')).toHaveLength(0);
    expect(element.querySelector('.note')?.textContent).toContain("couldn't be marked");
  });

  it('shows a plain page without marks when there is no passage', async () => {
    await render(2, null);

    expect(element.querySelectorAll('.mark')).toHaveLength(0);
    expect(element.querySelector('.note')).toBeNull();
  });

  it('shows an error when the PDF cannot be loaded', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
    load.mockRejectedValue(new Error('offline'));

    await render(2, 'Invoices');

    expect(element.querySelector('[role="alert"]')?.textContent).toContain("couldn't be shown");
  });
});
