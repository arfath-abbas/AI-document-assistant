import { DOCUMENT, Injectable, computed, effect, inject, signal } from '@angular/core';

export type Theme = 'light' | 'dark';

const STORAGE_KEY = 'docassist.theme';
const DARK_QUERY = '(prefers-color-scheme: dark)';

/**
 * Light ("paper") or dark ("night reading") theme. Follows the device until the user picks
 * one; the choice is remembered in this browser. Sets `data-theme` on `<html>`, which the
 * design tokens in styles.scss key off.
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly document = inject(DOCUMENT);
  private readonly chosen = signal<Theme | null>(readChoice());
  private readonly deviceDark = signal(false);

  readonly theme = computed<Theme>(() => this.chosen() ?? (this.deviceDark() ? 'dark' : 'light'));

  constructor() {
    const media = this.document.defaultView?.matchMedia?.(DARK_QUERY);
    if (media) {
      this.deviceDark.set(media.matches);
      media.addEventListener?.('change', (event) => this.deviceDark.set(event.matches));
    }
    effect(() => {
      this.document.documentElement.dataset['theme'] = this.theme();
    });
  }

  toggle(): void {
    const next: Theme = this.theme() === 'dark' ? 'light' : 'dark';
    this.chosen.set(next);
    try {
      localStorage.setItem(STORAGE_KEY, next);
    } catch {
      // storage blocked (private mode): the choice lasts until the page is closed
    }
  }
}

function readChoice(): Theme | null {
  try {
    const value = localStorage.getItem(STORAGE_KEY);
    return value === 'light' || value === 'dark' ? value : null;
  } catch {
    return null;
  }
}
