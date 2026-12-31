import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter } from '@angular/router';
import { includeBearerTokenInterceptor } from 'keycloak-angular';

import { provideAuth } from '@core/auth/auth';
import { AppConfig } from '@core/config/app-config';
import { API_BASE_URL, apiBaseUrlInterceptor } from '@core/http/api-base-url';
import { sessionExpiredInterceptor } from '@core/http/session-expired-interceptor';

import { routes } from './app.routes';

export function appConfig(config: AppConfig): ApplicationConfig {
  return {
    providers: [
      provideBrowserGlobalErrorListeners(),
      { provide: API_BASE_URL, useValue: config.apiUrl },
      provideRouter(routes),
      ...provideAuth(config),
      // The fetch backend streams response text as it arrives, which the SSE streams need.
      // /api calls go to the API's address (if it's elsewhere), get the access token, and a 401
      // sends the user to sign in again.
      provideHttpClient(withFetch(), withInterceptors([apiBaseUrlInterceptor, includeBearerTokenInterceptor, sessionExpiredInterceptor])),
    ],
  };
}
