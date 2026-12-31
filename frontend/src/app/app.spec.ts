import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { KEYCLOAK_EVENT_SIGNAL, KeycloakEvent, KeycloakEventType } from 'keycloak-angular';
import Keycloak from 'keycloak-js';

import { App } from './app';

describe('App', () => {
  let keycloak: { authenticated: boolean; tokenParsed?: Record<string, unknown>; logout: ReturnType<typeof vi.fn> };
  const events = signal<KeycloakEvent>({ type: KeycloakEventType.Ready });

  async function render() {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([]),
        { provide: Keycloak, useValue: keycloak },
        { provide: KEYCLOAK_EVENT_SIGNAL, useValue: events },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    keycloak = { authenticated: false, logout: vi.fn() };
  });

  it('shows the app heading and no user for visitors', async () => {
    const element = await render();

    expect(element.querySelector('h1')?.textContent).toContain('AI Document Assistant');
    expect(element.querySelector('.user')).toBeNull();
  });

  it('shows who is signed in and signs them out', async () => {
    keycloak.authenticated = true;
    keycloak.tokenParsed = { preferred_username: 'ada', name: 'Ada Lovelace' };
    const element = await render();

    expect(element.querySelector('.user')?.textContent).toContain('Ada Lovelace');
    element.querySelector<HTMLButtonElement>('.tools button.secondary')!.click();
    expect(keycloak.logout).toHaveBeenCalledWith({ redirectUri: `${window.location.origin}/welcome` });
  });
});
