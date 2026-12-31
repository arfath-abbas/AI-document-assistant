import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { Citation } from '@core/api/models';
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
  /** The number of this answer's source that's open in the viewer, if any. */
  readonly activeNumber = input<number | null>(null);
  /** The user wants to see a source (clicked a marker or a source in the list). */
  readonly sourceOpened = output<Citation>();

  protected readonly html = computed(() => renderAnswer(this.turn().text));

  protected onAnswerClick(event: MouseEvent): void {
    const number = citationFromClick(event.target);
    if (number === null) {
      return;
    }
    event.preventDefault();
    const citation = this.turn().citations.find((c) => c.number === number);
    if (citation) {
      this.sourceOpened.emit(citation);
    }
  }
}
