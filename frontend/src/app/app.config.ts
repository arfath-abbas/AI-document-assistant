import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter } from '@angular/router';
import { includeBearerTokenInterceptor } from 'keycloak-angular';

import { provideAuth } from '@core/auth/auth';
import { AppConfig } from '@core/config/app-config';
import { sessionExpiredInterceptor } from '@core/http/session-expired-interceptor';

import { routes } from './app.routes';

export function appConfig(config: AppConfig): ApplicationConfig {
  return {
    providers: [
      provideBrowserGlobalErrorListeners(),
      provideRouter(routes),
      ...provideAuth(config),
      // The fetch backend streams response text as it arrives, which the SSE streams need.
      // Every /api call gets the access token; a 401 sends the user to sign in again.
      provideHttpClient(withFetch(), withInterceptors([includeBearerTokenInterceptor, sessionExpiredInterceptor])),
    ],
  };
}
