import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { ThemeService } from '@core/theme/theme';

/** Switches between the paper (light) and night reading (dark) themes. */
@Component({
  selector: 'app-theme-toggle',
  template: `
    <button type="button" class="ghost" [attr.aria-label]="label()" [title]="label()" (click)="theme.toggle()">
      <span aria-hidden="true">{{ theme.theme() === 'dark' ? '☀' : '☾' }}</span>
      {{ theme.theme() === 'dark' ? 'Day' : 'Night' }}
    </button>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ThemeToggle {
  protected readonly theme = inject(ThemeService);
  protected readonly label = computed(() =>
    this.theme.theme() === 'dark' ? 'Switch to the light theme' : 'Switch to night reading (dark theme)',
  );
}
