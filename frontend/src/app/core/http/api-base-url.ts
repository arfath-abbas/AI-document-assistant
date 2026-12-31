import { HttpInterceptorFn } from '@angular/common/http';
import { InjectionToken, inject } from '@angular/core';

/** Where the API is when it's not on the app's own address; empty = the same address. */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', { factory: () => '' });

/**
 * The app always asks for `/api/...`. When the API lives on another address (hosted: the app
 * on a static host, the API on its own server), this sends those calls there. It has to come
 * first in the interceptor chain, so the ones after it (login token, expired-session check)
 * see the final address.
 */
export const apiBaseUrlInterceptor: HttpInterceptorFn = (request, next) => {
  const base = inject(API_BASE_URL);
  return next(base && request.url.startsWith('/api') ? request.clone({ url: base + request.url }) : request);
};

/** Whether a request address is a call to our own API (before or after {@link apiBaseUrlInterceptor}). */
export function isApiUrl(url: string, base: string): boolean {
  return url.startsWith(`${base}/api`);
}
