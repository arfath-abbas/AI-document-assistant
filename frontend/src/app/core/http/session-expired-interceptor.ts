import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import Keycloak from 'keycloak-js';
import { API_BASE_URL, isApiUrl } from './api-base-url';
import { catchError, throwError } from 'rxjs';

/**
 * If the API says the login is no longer valid (401), send the user to sign in again and
 * bring them back to where they were. The error still reaches the caller.
 */
export const sessionExpiredInterceptor: HttpInterceptorFn = (request, next) => {
  const keycloak = inject(Keycloak);
  const apiBase = inject(API_BASE_URL);
  return next(request).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401 && isApiUrl(request.url, apiBase)) {
        void keycloak.login({ redirectUri: window.location.href });
      }
      return throwError(() => error);
    }),
  );
};
