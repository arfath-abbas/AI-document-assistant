import { TestBed } from '@angular/core/testing';
import { ThemeService } from './theme';

describe('ThemeService', () => {
  let deviceDark: boolean;
  let listeners: ((event: { matches: boolean }) => void)[];

  beforeEach(() => {
    localStorage.clear();
    deviceDark = false;
    listeners = [];
    // jsdom has no matchMedia
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: (query: string) =>
        ({
          matches: deviceDark,
          media: query,
          addEventListener: (_: string, listener: (event: { matches: boolean }) => void) =>
            listeners.push(listener),
        }) as unknown as MediaQueryList,
    });
  });

  afterEach(() => {
    delete (window as { matchMedia?: unknown }).matchMedia;
    delete document.documentElement.dataset['theme'];
  });

  function create(): ThemeService {
    const service = TestBed.inject(ThemeService);
    TestBed.tick(); // runs the effect that sets data-theme
    return service;
  }

  it('follows the device until the user chooses', () => {
    deviceDark = true;
    const theme = create();
    expect(theme.theme()).toBe('dark');
    expect(document.documentElement.dataset['theme']).toBe('dark');

    listeners.forEach((listener) => listener({ matches: false }));
    TestBed.tick();
    expect(document.documentElement.dataset['theme']).toBe('light');
  });

  it('remembers the chosen theme and stops following the device', () => {
    const theme = create();
    theme.toggle();
    TestBed.tick();

    expect(theme.theme()).toBe('dark');
    expect(localStorage.getItem('docassist.theme')).toBe('dark');
    listeners.forEach((listener) => listener({ matches: false }));
    expect(theme.theme()).toBe('dark');
  });

  it('starts with the remembered theme', () => {
    localStorage.setItem('docassist.theme', 'dark');
    expect(create().theme()).toBe('dark');
  });
});
