import { bootstrapApplication } from '@angular/platform-browser';
import { App } from './app/app';
import { appConfig } from './app/app.config';
import { loadAppConfig } from './app/core/config/app-config';
import { showOfflineNotice } from './app/core/startup/offline-notice';
import { ensureReachable } from './app/core/startup/reachability';

// Read the deployment settings (Keycloak address etc.) first; login setup needs them. Then make
// sure the login service answers: if it's down the login library would wait for ever and the
// page stay blank. If anything fails the app can't start; say so instead of showing nothing.
loadAppConfig()
  .then(async (config) => {
    await ensureReachable(`${config.keycloak.url}/realms/${encodeURIComponent(config.keycloak.realm)}`);
    return bootstrapApplication(App, appConfig(config));
  })
  .catch((error) => showOfflineNotice(document, error));
