import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Citation } from '@core/api/models';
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
  let opened: Citation[];

  async function render(turn: Turn, activeNumber: number | null = null) {
    fixture = TestBed.createComponent(ChatTurnView);
    fixture.componentRef.setInput('turn', turn);
    fixture.componentRef.setInput('activeNumber', activeNumber);
    opened = [];
    fixture.componentInstance.sourceOpened.subscribe((c) => opened.push(c));
    await fixture.whenStable();
    element = fixture.nativeElement as HTMLElement;
  }

  it('shows the answer with marker links and its sources', async () => {
    await render(DONE);

    expect(element.querySelectorAll('.answer-text a.cite')).toHaveLength(2);
    const sources = [...element.querySelectorAll('.sources button')].map((s) =>
      [...s.querySelectorAll('span')].map((span) => span.textContent?.trim()),
    );
    expect(sources).toEqual([
      ['1', 'terms.pdf', 'p. 2'],
      ['2', 'terms.pdf', 'p. 3'],
    ]);
  });

  it('opens the matching source from a marker or the list', async () => {
    await render(DONE);

    element.querySelectorAll<HTMLElement>('a.cite')[1].click();
    element.querySelectorAll<HTMLButtonElement>('.sources button')[0].click();

    expect(opened.map((c) => c.number)).toEqual([2, 1]);
  });

  it('marks the source that is open in the viewer', async () => {
    await render(DONE, 2);

    const buttons = element.querySelectorAll<HTMLButtonElement>('.sources button');
    expect(buttons[0].getAttribute('aria-pressed')).toBe('false');
    expect(buttons[1].getAttribute('aria-pressed')).toBe('true');
  });

  it('shows progress while searching and no sources until done', async () => {
    await render({ ...DONE, status: 'streaming', text: '', citations: [] });

    expect(element.textContent).toContain('Searching your documents');
    expect(element.querySelector('article')?.getAttribute('aria-busy')).toBe('true');
    expect(element.querySelector('.sources')).toBeNull();
  });

  it('ignores markers while the answer is still streaming', async () => {
    await render({ ...DONE, status: 'streaming', citations: [] });

    element.querySelector<HTMLElement>('a.cite')!.click();

    expect(opened).toEqual([]);
  });

  it('shows errors', async () => {
    await render({ ...DONE, status: 'error', text: 'Due', citations: [], error: 'Please try again.' });

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('Please try again.');
  });
});
