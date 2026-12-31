// Tells the app (the parent of this hidden frame) that Keycloak sent the browser back here.
// A separate file, not an inline script, so the Content-Security-Policy can forbid inline scripts.
parent.postMessage(location.href, location.origin);
