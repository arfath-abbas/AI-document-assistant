import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { DocumentSummary } from '@core/api/models';
import { DocumentsStore } from '../state/documents-store';
import { UsageStore } from '../state/usage-store';
import { DocumentPanel } from './document-panel';

function doc(id: string): DocumentSummary {
  return {
    id,
    filename: `${id}.pdf`,
    sizeBytes: 10,
    pageCount: 1,
    passageCount: 1,
    status: 'READY',
    progressDone: 1,
    progressTotal: 1,
    error: null,
    createdAt: '2026-12-31T00:00:00Z',
    updatedAt: '2026-12-31T00:00:00Z',
  };
}

describe('DocumentPanel', () => {
  async function render(count: number, max: number) {
    const documents = signal(Array.from({ length: count }, (_, i) => doc(`d${i}`)));
    const addSample = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        {
          provide: DocumentsStore,
          useValue: {
            documents,
            hasDocuments: computed(() => documents().length > 0),
            selectedIds: signal(new Set<string>()),
            busy: signal(false),
            uploading: signal(null),
            deleting: signal(null),
            addingSample: signal(false),
            uploadError: signal(null),
            loadError: signal(null),
            addSample,
          },
        },
        { provide: UsageStore, useValue: { documentsMax: signal(max) } },
      ],
    });
    const fixture = TestBed.createComponent(DocumentPanel);
    await fixture.whenStable();
    return { element: fixture.nativeElement as HTMLElement, addSample };
  }

  it('shows how many documents there are of the most allowed', async () => {
    const { element } = await render(3, 10);

    expect(element.querySelector('.count')?.textContent).toContain('3 of 10 documents');
    expect(element.querySelector<HTMLInputElement>('input[type=file]')!.disabled).toBe(false);
  });

  it('stops uploads once the library is full', async () => {
    const { element } = await render(10, 10);

    expect(element.querySelector('.full')?.textContent).toContain('Remove one to add another');
    expect(element.querySelector<HTMLInputElement>('input[type=file]')!.disabled).toBe(true);
    expect(element.querySelector('.upload')?.classList).toContain('disabled');
  });

  it('offers the sample PDF when the library is empty', async () => {
    const { element, addSample } = await render(0, 10);

    element.querySelector<HTMLButtonElement>('.empty button')!.click();

    expect(addSample).toHaveBeenCalled();
  });
});
