import { REPO_URL, showOfflineNotice } from './offline-notice';

describe('showOfflineNotice', () => {
  beforeEach(() => {
    document.body.innerHTML = '<app-root></app-root>';
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
  });

  afterEach(() => vi.restoreAllMocks());

  it('replaces the empty page with a message that says what is going on', () => {
    showOfflineNotice(document, new Error('Failed to fetch'));

    expect(document.querySelector('app-root')).toBeNull();
    expect(document.querySelector('main h1')?.textContent).toBe('The demo is offline right now');
    expect(document.querySelector('main')?.getAttribute('aria-labelledby')).toBe('offline-title');
    expect(document.querySelector<HTMLAnchorElement>('a')?.href).toBe(REPO_URL);
    expect(document.title).toContain('Offline');
  });

  it('keeps the reason for the console and out of the page', () => {
    const error = new Error('<img src=x onerror=alert(1)>');

    showOfflineNotice(document, error);

    expect(console.error).toHaveBeenCalledWith('The app could not start', error);
    expect(document.body.innerHTML).not.toContain('onerror');
    expect(document.querySelector('img')).toBeNull();
  });

  it('offers to try again', () => {
    showOfflineNotice(document, new Error('x'));

    expect(document.querySelector('button')?.textContent).toBe('Try again');
  });
});
