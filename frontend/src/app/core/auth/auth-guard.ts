import { CanActivateFn, Router } from '@angular/router';
import { inject } from '@angular/core';
import { AuthGuardData, createAuthGuard } from 'keycloak-angular';

/** Pages that need a signed-in user: anyone else is sent to the welcome page. */
export const signedInGuard = createAuthGuard<CanActivateFn>(
  async (_route, _state, auth: AuthGuardData) =>
    auth.authenticated ? true : inject(Router).parseUrl('/welcome'),
);

/** The welcome page is for visitors; signed-in users go straight to the app. */
export const signedOutGuard = createAuthGuard<CanActivateFn>(
  async (_route, _state, auth: AuthGuardData) =>
    auth.authenticated ? inject(Router).parseUrl('/') : true,
);
