import { ComponentFixture, TestBed } from '@angular/core/testing';

import { DocumentSummary } from '@core/api/models';

import { DocumentItem } from './document-item';

const READY: DocumentSummary = {
  id: 'd1',
  filename: 'terms.pdf',
  sizeBytes: 1000,
  pageCount: 12,
  passageCount: 40,
  status: 'READY',
  progressDone: 40,
  progressTotal: 40,
  error: null,
  createdAt: '2026-12-31T00:00:00Z',
  updatedAt: '2026-12-31T00:00:10Z',
};

describe('DocumentItem', () => {
  let fixture: ComponentFixture<DocumentItem>;
  let element: HTMLElement;

  async function render(document: DocumentSummary) {
    fixture = TestBed.createComponent(DocumentItem);
    fixture.componentRef.setInput('document', document);
    await fixture.whenStable();
    element = fixture.nativeElement as HTMLElement;
  }

  it('lets a ready document be ticked and shows its pages', async () => {
    await render(READY);

    expect(element.querySelector('input[type="checkbox"]')).not.toBeNull();
    expect(element.querySelector('.status')?.textContent).toContain('12 pages');
  });

  it('shows indexing progress with a progress bar', async () => {
    await render({ ...READY, status: 'EMBEDDING', progressDone: 10, progressTotal: 40 });

    expect(element.querySelector('input[type="checkbox"]')).toBeNull();
    expect(element.querySelector('.status')?.textContent).toContain('10 of 40');
    expect(element.querySelector('progress')?.getAttribute('value')).toBe('25');
  });

  it('shows why a document failed', async () => {
    await render({ ...READY, status: 'FAILED', error: 'The PDF has no selectable text.' });

    const status = element.querySelector('.status');
    expect(status?.textContent).toContain('no selectable text');
    expect(status?.classList).toContain('error');
  });

  it('shows the retry message while a temporary problem is retried', async () => {
    await render({ ...READY, status: 'QUEUED', error: 'Trying again shortly.' });

    expect(element.querySelector('.status')?.textContent).toContain('Trying again shortly.');
  });

  it('asks to be removed', async () => {
    await render(READY);
    let removed = false;
    fixture.componentInstance.removed.subscribe(() => (removed = true));

    element.querySelector<HTMLButtonElement>('button.remove')!.click();

    expect(removed).toBe(true);
  });
});
