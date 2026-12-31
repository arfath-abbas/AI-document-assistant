// Writes the hosted settings into the built app's app-config.json, from environment variables
// set in the hosting service (Netlify, Vercel, Cloudflare Pages). Run after `ng build`:
//
//   DOCASSIST_KEYCLOAK_URL   required, e.g. https://login.example.com
//   DOCASSIST_API_URL        required when the API is on another address, e.g. https://api.example.com
//   DOCASSIST_KEYCLOAK_REALM (default docassist)
//   DOCASSIST_KEYCLOAK_CLIENT_ID (default docassist-web)
//
// Without DOCASSIST_KEYCLOAK_URL the file is left as built (the local development settings),
// so `npm run build:hosted` also works on a laptop.
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

export function hostedConfig(env) {
  const keycloakUrl = (env.DOCASSIST_KEYCLOAK_URL ?? '').trim().replace(/\/+$/, '');
  if (!keycloakUrl) {
    return null;
  }
  const apiUrl = (env.DOCASSIST_API_URL ?? '').trim().replace(/\/+$/, '');
  for (const [name, value] of [['DOCASSIST_KEYCLOAK_URL', keycloakUrl], ['DOCASSIST_API_URL', apiUrl]]) {
    if (value && !/^https:\/\/[^\s/]+(:\d+)?$/i.test(value)) {
      throw new Error(`${name} must be an https address without a path, like https://login.example.com (got "${value}")`);
    }
  }
  return {
    keycloak: {
      url: keycloakUrl,
      realm: (env.DOCASSIST_KEYCLOAK_REALM ?? 'docassist').trim(),
      clientId: (env.DOCASSIST_KEYCLOAK_CLIENT_ID ?? 'docassist-web').trim(),
    },
    ...(apiUrl ? { apiUrl } : {}),
  };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const file = new URL('../dist/ai-document-assistant/browser/app-config.json', import.meta.url);
  const config = hostedConfig(process.env);
  if (!config) {
    console.log('DOCASSIST_KEYCLOAK_URL is not set: app-config.json left as built (local settings).');
  } else {
    writeFileSync(file, JSON.stringify(config, null, 2) + '\n');
    console.log('app-config.json written:', JSON.stringify(config));
    if (!config.apiUrl) {
      console.log('No DOCASSIST_API_URL: the app will call /api on its own address.');
    }
  }
  JSON.parse(readFileSync(file, 'utf8')); // it must still be valid JSON
}
