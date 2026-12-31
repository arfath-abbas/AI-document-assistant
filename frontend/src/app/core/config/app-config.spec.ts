import { loadAppConfig } from './app-config';

function fakeFetch(status: number, body: unknown): typeof fetch {
  return (async () => new Response(JSON.stringify(body), { status })) as unknown as typeof fetch;
}

describe('loadAppConfig', () => {
  it('reads the Keycloak settings', async () => {
    const keycloak = { url: 'http://localhost:8180', realm: 'docassist', clientId: 'docassist-web' };

    expect(await loadAppConfig(fakeFetch(200, { keycloak }))).toEqual({ keycloak, apiUrl: '' });
  });

  it('takes the API address when it is elsewhere, without a trailing slash', async () => {
    const keycloak = { url: 'https://login.example.com', realm: 'docassist', clientId: 'docassist-web' };
    const config = await loadAppConfig(fakeFetch(200, { keycloak, apiUrl: 'https://api.example.com/' }));
    expect(config.apiUrl).toBe('https://api.example.com');
  });

  it('refuses an API address that is not an http(s) address', async () => {
    const keycloak = { url: 'x', realm: 'r', clientId: 'c' };
    await expect(loadAppConfig(fakeFetch(200, { keycloak, apiUrl: 'api.example.com' }))).rejects.toThrow('apiUrl');
    await expect(loadAppConfig(fakeFetch(200, { keycloak, apiUrl: 'javascript:alert(1)' }))).rejects.toThrow('apiUrl');
  });

  it('explains what is missing or broken', async () => {
    await expect(loadAppConfig(fakeFetch(404, {}))).rejects.toThrow('HTTP 404');
    await expect(loadAppConfig(fakeFetch(200, { keycloak: { url: 'x' } }))).rejects.toThrow('keycloak.realm');
  });
});
