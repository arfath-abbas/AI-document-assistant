/** Where the project lives, for visitors who find the demo offline. */
export const REPO_URL = 'https://github.com/arfath-abbas/AI-document-assistant';

/**
 * Shown instead of the app when it can't start: its settings or the login service (Keycloak)
 * can't be reached. That's expected now and then on a free demo (a server being restarted, or
 * not set up yet), and a blank page would look broken. Built with the DOM directly because
 * Angular itself hasn't started. Uses text nodes only, so nothing in `error` can inject markup.
 */
export function showOfflineNotice(doc: Document, error: unknown): void {
  console.error('The app could not start', error);
  const main = doc.createElement('main');
  main.className = 'offline';
  main.setAttribute('aria-labelledby', 'offline-title');

  const eyebrow = element(doc, 'p', 'eyebrow', 'AI Document Assistant');
  const title = element(doc, 'h1', '', 'The demo is offline right now');
  title.id = 'offline-title';
  const why = element(
    doc,
    'p',
    '',
    "The app's server isn't answering. This is a free portfolio demo, so it can be down while it's being " +
      'restarted or set up. Nothing you uploaded is lost.',
  );

  const retry = element(doc, 'button', '', 'Try again');
  retry.setAttribute('type', 'button');
  retry.addEventListener('click', () => doc.defaultView?.location.reload());
  const code = element(doc, 'a', 'button secondary', 'See the project on GitHub');
  code.setAttribute('href', REPO_URL);
  const actions = element(doc, 'div', 'actions', '');
  actions.append(retry, code);

  main.append(eyebrow, title, why, actions);
  doc.body.replaceChildren(main);
  doc.title = 'Offline · AI Document Assistant';
}

function element(doc: Document, tag: string, className: string, text: string): HTMLElement {
  const created = doc.createElement(tag);
  if (className) {
    created.className = className;
  }
  created.textContent = text;
  return created;
}
