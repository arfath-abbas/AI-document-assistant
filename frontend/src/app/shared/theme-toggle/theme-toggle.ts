import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ThemeService } from '@core/theme/theme';

/**
 * Switches between the paper (light) and night reading (dark) themes. The button says which
 * theme it switches to, and its accessible name starts with the same visible word (WCAG
 * "label in name"), e.g. "Night theme".
 */
@Component({
  selector: 'app-theme-toggle',
  template: `
    <button type="button" class="ghost" (click)="theme.toggle()">
      @if (theme.theme() === 'dark') {
        <span aria-hidden="true">☀</span> Day<span class="visually-hidden"> theme</span>
      } @else {
        <span aria-hidden="true">☾</span> Night<span class="visually-hidden"> theme</span>
      }
    </button>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ThemeToggle {
  protected readonly theme = inject(ThemeService);
}
