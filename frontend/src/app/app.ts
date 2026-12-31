import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink, RouterOutlet } from '@angular/router';
import { KEYCLOAK_EVENT_SIGNAL } from 'keycloak-angular';
import Keycloak from 'keycloak-js';
import { ThemeService } from '@core/theme/theme';
import { ThemeToggle } from '@shared/theme-toggle/theme-toggle';

/** The page frame: title, theme switch, who is signed in, and the current page below. */
@Component({
  imports: [RouterOutlet, RouterLink, ThemeToggle],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  private readonly keycloak = inject(Keycloak);
  // Changes on every login event (ready, signed in, token refreshed, signed out)
  private readonly keycloakEvent = inject(KEYCLOAK_EVENT_SIGNAL);

  constructor() {
    inject(ThemeService); // applies the theme from the start
  }

  /** The signed-in user's name, or null for visitors. */
  protected readonly userName = computed(() => {
    this.keycloakEvent();
    if (!this.keycloak.authenticated) {
      return null;
    }
    const token = this.keycloak.tokenParsed ?? {};
    const name = token['name'] ?? token['preferred_username'] ?? token['email'];
    return typeof name === 'string' && name.trim() ? name : 'you';
  });

  protected signOut(): void {
    void this.keycloak.logout({ redirectUri: `${window.location.origin}/welcome` });
  }
}
