import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import Keycloak from 'keycloak-js';

import { signedInGuard, signedOutGuard } from './auth-guard';

describe('auth guards', () => {
  function run(guard: typeof signedInGuard, authenticated: boolean) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: Keycloak, useValue: { authenticated, realmAccess: { roles: [] }, resourceAccess: {} } },
      ],
    });
    return TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
    ) as Promise<boolean | UrlTree>;
  }

  it('lets signed-in users into the app and sends visitors to the welcome page', async () => {
    expect(await run(signedInGuard, true)).toBe(true);

    TestBed.resetTestingModule();
    const result = await run(signedInGuard, false);
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/welcome');
  });

  it('sends signed-in users from the welcome page into the app', async () => {
    expect(await run(signedOutGuard, false)).toBe(true);

    TestBed.resetTestingModule();
    const result = await run(signedOutGuard, true);
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/');
  });
});
