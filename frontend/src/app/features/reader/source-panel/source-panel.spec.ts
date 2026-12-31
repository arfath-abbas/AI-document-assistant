import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Citation } from '@core/api/models';
import { fakePdf } from '../pdf/fake-pdf';
import { PdfDocuments } from '../pdf/pdf-documents';
import { SourcePanel } from './source-panel';

const CITATION: Citation = {
  number: 2,
  documentId: 'd1',
  filename: 'terms.pdf',
  page: 2,
  text: 'Invoices are due within 45 days of the invoice date.',
};

describe('SourcePanel', () => {
  let fixture: ComponentFixture<SourcePanel>;
  let element: HTMLElement;
  let closed: number;
  const doc = fakePdf([['Cover'], ['Invoices are due within 45 days of the invoice date.'], ['Back']]);

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [{ provide: PdfDocuments, useValue: { load: vi.fn().mockResolvedValue(doc) } }],
    });
    fixture = TestBed.createComponent(SourcePanel);
    fixture.componentRef.setInput('citation', CITATION);
    closed = 0;
    fixture.componentInstance.closed.subscribe(() => closed++);
    element = fixture.nativeElement as HTMLElement;
    await settle();
  });

  async function settle() {
    for (let i = 0; i < 5; i++) {
      await fixture.whenStable();
      await new Promise((resolve) => setTimeout(resolve));
    }
  }

  function button(text: string): HTMLButtonElement {
    return [...element.querySelectorAll('button')].find((b) => b.textContent?.includes(text))!;
  }

  it('shows the cited page with the passage, and moves focus to it', () => {
    expect(element.querySelector('h2')?.textContent).toBe('terms.pdf');
    expect(document.activeElement).toBe(element.querySelector('h2'));
    expect(element.querySelector('.pager .page-ref')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('page 2 of 3');
    expect(element.querySelector('blockquote')?.textContent).toBe(CITATION.text);
    expect(element.querySelectorAll('.mark').length).toBeGreaterThan(0);
  });

  it('pages through the document and back to the cited page', async () => {
    button('Next').click();
    await settle();
    expect(element.querySelector('.pager .page-ref')?.textContent).toContain('page 3 of 3');
    expect(button('Next').disabled).toBe(true);
    expect(element.querySelectorAll('.mark')).toHaveLength(0);

    button('Back to the cited page').click();
    await settle();
    expect(element.querySelector('.pager .page-ref')?.textContent).toContain('page 2');
    expect(button('Back to the cited page')).toBeUndefined();
  });

  it('opens the whole PDF at the page shown', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);

    button('Open the whole PDF').click();
    await settle();

    expect(open).toHaveBeenCalledWith('blob:test-pdf#page=2', '_blank', 'noopener');
  });

  it('closes with the button or Escape', () => {
    element.querySelector<HTMLButtonElement>('[aria-label="Close the source"]')!.click();
    element.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).toBe(2);
  });
});
