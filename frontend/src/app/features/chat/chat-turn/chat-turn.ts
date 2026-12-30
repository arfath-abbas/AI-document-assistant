import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import { citationFromClick, renderAnswer } from '../rendering/answer-html';
import { Turn } from '../state/chat-store';

/** One question, its answer (streamed in), and the sources the answer cites. */
@Component({
  selector: 'app-chat-turn',
  templateUrl: './chat-turn.html',
  styleUrl: './chat-turn.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatTurnView {
  readonly turn = input.required<Turn>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly html = computed(() => renderAnswer(this.turn().text));
  /** The source the user last clicked a marker for; it's opened and highlighted. */
  protected readonly activeCitation = signal<number | null>(null);

  protected sourceId(number: number): string {
    return `source-${this.turn().id}-${number}`;
  }

  protected onAnswerClick(event: MouseEvent): void {
    const number = citationFromClick(event.target);
    if (number === null) {
      return;
    }
    event.preventDefault();
    this.showSource(number);
  }

  protected showSource(number: number): void {
    this.activeCitation.set(number);
    const source = this.host.nativeElement.querySelector<HTMLElement>(`#${this.sourceId(number)}`);
    if (source) {
      source.scrollIntoView?.({ block: 'nearest', behavior: 'smooth' });
      source.querySelector<HTMLElement>('summary')?.focus();
    }
  }

  protected onToggle(number: number, event: Event): void {
    const open = (event.target as HTMLDetailsElement).open;
    if (open) {
      this.activeCitation.set(number);
    } else if (this.activeCitation() === number) {
      this.activeCitation.set(null);
    }
  }
}
