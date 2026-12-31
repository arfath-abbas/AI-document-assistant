import { ensureReachable } from './reachability';

describe('ensureReachable', () => {
  it('accepts any answer, even an error page', async () => {
    const calls: [RequestInfo | URL, RequestInit | undefined][] = [];
    const fetchFn = (async (url: RequestInfo | URL, init?: RequestInit) => {
      calls.push([url, init]);
      return new Response('nope', { status: 503 });
    }) as typeof fetch;

    await expect(ensureReachable('https://login.example.com/realms/docassist', 1000, fetchFn)).resolves.toBeUndefined();

    expect(calls[0][0]).toBe('https://login.example.com/realms/docassist');
    expect(calls[0][1]?.mode).toBe('no-cors'); // works without the server allowing this site
  });

  it('fails when the network does', async () => {
    const fetchFn = (async () => {
      throw new TypeError('Failed to fetch');
    }) as typeof fetch;

    await expect(ensureReachable('https://down.example.com', 1000, fetchFn)).rejects.toThrow(
      'Nothing answered at https://down.example.com',
    );
  });

  it('fails when nothing answers in time', async () => {
    // A server that accepts the connection and never replies
    const fetchFn = ((_: RequestInfo | URL, init?: RequestInit) =>
      new Promise((_resolve, reject) => {
        init?.signal?.addEventListener('abort', () => reject(init.signal?.reason));
      })) as typeof fetch;

    await expect(ensureReachable('https://silent.example.com', 50, fetchFn)).rejects.toThrow('Nothing answered');
  });
});
