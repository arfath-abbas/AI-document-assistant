import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { KEYCLOAK_EVENT_SIGNAL } from 'keycloak-angular';
import Keycloak from 'keycloak-js';

/** The page frame: title, who is signed in, and the current page below. */
@Component({
  imports: [RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  private readonly keycloak = inject(Keycloak);
  // Changes on every login event (ready, signed in, token refreshed, signed out)
  private readonly keycloakEvent = inject(KEYCLOAK_EVENT_SIGNAL);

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
