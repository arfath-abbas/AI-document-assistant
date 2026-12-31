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
  return config as AppConfig;
}
