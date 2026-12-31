import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import Keycloak from 'keycloak-js';

/** What visitors see before signing in: what the app does, and the way in. */
@Component({
  selector: 'app-welcome-page',
  templateUrl: './welcome-page.html',
  styleUrl: './welcome-page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WelcomePage {
  private readonly keycloak = inject(Keycloak);

  /** Keycloak's sign-in page, which also offers GitHub (when set up). Comes back to the app. */
  protected signIn(): void {
    void this.keycloak.login({ redirectUri: `${window.location.origin}/` });
  }

  protected createAccount(): void {
    void this.keycloak.register({ redirectUri: `${window.location.origin}/` });
  }
}
