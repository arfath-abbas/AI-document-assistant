import { TestBed } from '@angular/core/testing';
import Keycloak from 'keycloak-js';

import { WelcomePage } from './welcome-page';

describe('WelcomePage', () => {
  it('sends visitors to Keycloak to sign in or create an account, then back to the app', async () => {
    const keycloak = { login: vi.fn(), register: vi.fn() };
    TestBed.configureTestingModule({ providers: [{ provide: Keycloak, useValue: keycloak }] });
    const fixture = TestBed.createComponent(WelcomePage);
    await fixture.whenStable();
    const [signIn, createAccount] = (fixture.nativeElement as HTMLElement).querySelectorAll('button');

    signIn.click();
    createAccount.click();

    const back = { redirectUri: `${window.location.origin}/` };
    expect(keycloak.login).toHaveBeenCalledWith(back);
    expect(keycloak.register).toHaveBeenCalledWith(back);
  });
});
