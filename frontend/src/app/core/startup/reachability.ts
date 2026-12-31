/** How long to wait for the login service before calling the demo offline. */
export const REACHABLE_TIMEOUT_MS = 6000;

/**
 * Checks that something answers at {@code url}, before the app starts. Needed because the
 * login library waits for a message from a hidden frame and, when the server is down, simply
 * never gives up: the page would stay blank for ever.
 *
 * The request is "no-cors": the browser doesn't show the answer, so it works whether or not
 * the server allows this site to read it, and any answer at all (even an error page) counts as
 * reachable. Only a network failure or silence for {@code timeoutMs} counts as unreachable.
 *
 * @throws Error if nothing answers in time
 */
export async function ensureReachable(
  url: string,
  timeoutMs = REACHABLE_TIMEOUT_MS,
  fetchFn: typeof fetch = fetch,
): Promise<void> {
  try {
    await fetchFn(url, { mode: 'no-cors', cache: 'no-store', signal: AbortSignal.timeout(timeoutMs) });
  } catch (error) {
    throw new Error(`Nothing answered at ${url}`, { cause: error });
  }
}
