import { EnvironmentProviders, Provider } from '@angular/core';
import {
  AutoRefreshTokenService,
  INCLUDE_BEARER_TOKEN_INTERCEPTOR_CONFIG,
  IncludeBearerTokenCondition,
  UserActivityService,
  createInterceptorCondition,
  provideKeycloak,
  withAutoRefreshToken,
} from 'keycloak-angular';

import { AppConfig } from '@core/config/app-config';

/**
 * Calls to our own API (/api/..., on the app's own address or on the configured API address) get the user's access
 * token. Nothing else does, so the token never goes to other sites.
 */
export function apiTokenCondition(apiUrl: string): IncludeBearerTokenCondition {
  const escaped = apiUrl.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return createInterceptorCondition<IncludeBearerTokenCondition>({
    urlPattern: new RegExp('^' + escaped + '/api(/.*)?$', 'i'),
    bearerPrefix: 'Bearer',
  });
}

/**
 * Login with Keycloak (keycloak-js, the official adapter), using the authorization code flow
 * with PKCE: the browser is sent to Keycloak's login page and comes back with a one-time
 * code, which only this tab can exchange for tokens. Passwords never pass through the app.
 *
 * On start it checks quietly (in a hidden frame) whether the user is already signed in.
 * Tokens are refreshed while the user is active; after 30 idle minutes they're signed out.
 */
export function provideAuth(config: AppConfig): (Provider | EnvironmentProviders)[] {
  return [
    provideKeycloak({
      config: config.keycloak,
      initOptions: {
        onLoad: 'check-sso',
        silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
        pkceMethod: 'S256',
        // The session-check frame needs third-party cookies, which browsers increasingly block
        checkLoginIframe: false,
      },
      features: [withAutoRefreshToken({ onInactivityTimeout: 'logout', sessionTimeout: 30 * 60 * 1000 })],
      providers: [AutoRefreshTokenService, UserActivityService],
    }),
    { provide: INCLUDE_BEARER_TOKEN_INTERCEPTOR_CONFIG, useValue: [apiTokenCondition(config.apiUrl)] },
  ];
}
