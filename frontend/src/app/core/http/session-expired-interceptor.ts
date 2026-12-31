import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import Keycloak from 'keycloak-js';
import { catchError, throwError } from 'rxjs';

/**
 * If the API says the login is no longer valid (401), send the user to sign in again and
 * bring them back to where they were. The error still reaches the caller.
 */
export const sessionExpiredInterceptor: HttpInterceptorFn = (request, next) => {
  const keycloak = inject(Keycloak);
  return next(request).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401 && request.url.startsWith('/api')) {
        void keycloak.login({ redirectUri: window.location.href });
      }
      return throwError(() => error);
    }),
  );
};
