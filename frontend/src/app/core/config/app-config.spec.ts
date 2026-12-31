import { loadAppConfig } from './app-config';

function fakeFetch(status: number, body: unknown): typeof fetch {
  return (async () => new Response(JSON.stringify(body), { status })) as unknown as typeof fetch;
}

describe('loadAppConfig', () => {
  it('reads the Keycloak settings', async () => {
    const keycloak = { url: 'http://localhost:8180', realm: 'docassist', clientId: 'docassist-web' };

    expect(await loadAppConfig(fakeFetch(200, { keycloak }))).toEqual({ keycloak });
  });

  it('explains what is missing or broken', async () => {
    await expect(loadAppConfig(fakeFetch(404, {}))).rejects.toThrow('HTTP 404');
    await expect(loadAppConfig(fakeFetch(200, { keycloak: { url: 'x' } }))).rejects.toThrow('keycloak.realm');
  });
});
