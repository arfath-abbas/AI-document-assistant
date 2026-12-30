import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Turn } from '../state/chat-store';
import { ChatTurnView } from './chat-turn';

const DONE: Turn = {
  id: 7,
  question: 'When are invoices due?',
  status: 'done',
  text: 'Within 45 days [1]. Late fee 2% [2].',
  found: true,
  citations: [
    { number: 1, documentId: 'd1', filename: 'terms.pdf', page: 2, text: 'Due within 45 days.' },
    { number: 2, documentId: 'd1', filename: 'terms.pdf', page: 3, text: 'A fee of 2 percent.' },
  ],
};

describe('ChatTurnView', () => {
  let fixture: ComponentFixture<ChatTurnView>;
  let element: HTMLElement;

  async function render(turn: Turn) {
    fixture = TestBed.createComponent(ChatTurnView);
    fixture.componentRef.setInput('turn', turn);
    await fixture.whenStable();
    element = fixture.nativeElement as HTMLElement;
  }

  it('shows the answer with marker links and its sources', async () => {
    await render(DONE);

    expect(element.querySelectorAll('.answer-text a.cite')).toHaveLength(2);
    const summaries = [...element.querySelectorAll('summary')].map((s) =>
      [...s.querySelectorAll('span')].map((span) => span.textContent?.trim()),
    );
    expect(summaries).toEqual([
      ['1', 'terms.pdf', 'page 2'],
      ['2', 'terms.pdf', 'page 3'],
    ]);
  });

  it('opens the matching source when a marker is clicked', async () => {
    await render(DONE);

    (element.querySelectorAll<HTMLElement>('a.cite')[1]).click();
    await fixture.whenStable();

    const opened = element.querySelector<HTMLDetailsElement>('#source-7-2')!;
    expect(opened.open).toBe(true);
    expect(element.querySelector<HTMLDetailsElement>('#source-7-1')!.open).toBe(false);
  });

  it('shows progress while searching and no sources until done', async () => {
    await render({ ...DONE, status: 'streaming', text: '', citations: [] });

    expect(element.textContent).toContain('Searching your documents');
    expect(element.querySelector('article')?.getAttribute('aria-busy')).toBe('true');
    expect(element.querySelector('.sources')).toBeNull();
  });

  it('shows errors', async () => {
    await render({ ...DONE, status: 'error', text: 'Due', citations: [], error: 'Please try again.' });

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Please try again.');
  });
});
