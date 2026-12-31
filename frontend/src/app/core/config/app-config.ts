/**
 * Settings that differ per deployment, read from `/app-config.json` before the app starts,
 * so one build works everywhere (locally, hosted). Nothing secret goes in here: the file is
 * public, like the rest of the app.
 */
export interface AppConfig {
  keycloak: {
    /** Keycloak's address, e.g. http://localhost:8180 */
    url: string;
    realm: string;
    /** The public browser client in that realm */
    clientId: string;
  };
  /**
   * Where the backend API is, when it isn't on the same address as the app (e.g. the app on
   * Cloudflare Pages, the API on its own server): "https://api.example.com", no trailing
   * slash. Empty (or left out) means the same address, as when running locally.
   */
  apiUrl: string;
}

export async function loadAppConfig(fetchFn: typeof fetch = fetch): Promise<AppConfig> {
  const response = await fetchFn('/app-config.json', { cache: 'no-cache' });
  if (!response.ok) {
    throw new Error(`Could not load /app-config.json (HTTP ${response.status})`);
  }
  const config = (await response.json()) as Partial<AppConfig>;
  const keycloak = config.keycloak;
  if (!keycloak?.url || !keycloak.realm || !keycloak.clientId) {
    throw new Error('/app-config.json needs keycloak.url, keycloak.realm and keycloak.clientId');
  }
  return { keycloak, apiUrl: normaliseApiUrl(config.apiUrl) };
}

/** "", or the address without a trailing slash; anything that isn't an http(s) address is refused. */
function normaliseApiUrl(value: unknown): string {
  if (value === undefined || value === null || value === '') {
    return '';
  }
  if (typeof value !== 'string' || !/^https?:\/\/[^\s/]+(:\d+)?(\/[^\s]*)?$/i.test(value)) {
    throw new Error('/app-config.json: apiUrl must be an http(s) address like https://api.example.com');
  }
  return value.replace(/\/+$/, '');
}
