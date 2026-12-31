import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import Keycloak from 'keycloak-js';

import { sessionExpiredInterceptor } from './session-expired-interceptor';

describe('sessionExpiredInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let keycloak: { login: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    keycloak = { login: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sessionExpiredInterceptor])),
        provideHttpClientTesting(),
        { provide: Keycloak, useValue: keycloak },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  function call(url: string, status: number) {
    let failed = false;
    http.get(url).subscribe({ error: () => (failed = true) });
    backend.expectOne(url).flush(null, { status, statusText: 'x' });
    return failed;
  }

  it('sends the user to sign in again when the API rejects the login', () => {
    expect(call('/api/documents', 401)).toBe(true);
    expect(keycloak.login).toHaveBeenCalledWith({ redirectUri: window.location.href });
  });

  it('leaves other errors and other addresses alone', () => {
    call('/api/documents', 500);
    call('/app-config.json', 401);

    expect(keycloak.login).not.toHaveBeenCalled();
  });
});
