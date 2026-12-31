import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * A see-through cover with a spinner over its parent while a quick action (upload, delete)
 * runs. It also catches clicks, so nothing underneath can be pressed twice. The parent needs
 * `position: relative`.
 */
@Component({
  selector: 'app-busy-overlay',
  template: `
    @if (active()) {
      <div class="overlay" role="status" aria-live="polite">
        <span class="spinner" aria-hidden="true"></span>
        <span class="label">{{ label() }}</span>
      </div>
    }
  `,
  styleUrl: './busy-overlay.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BusyOverlay {
  readonly active = input(false);
  readonly label = input('Working…');
}
