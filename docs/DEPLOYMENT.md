# Deploying

Everything needed to host the app is in the repo, but **only the frontend is deployed so far** (Netlify, https://documentassistanceai.netlify.app, showing the "demo is offline" notice): the server the backend is meant for (an Oracle Cloud Always Free ARM machine shared with the owner's other two projects) doesn't exist yet. What has been tested, and what hasn't, is at the end.

```mermaid
flowchart LR
    B[Browser]
    subgraph CF[Cloudflare Pages]
        F[Angular app<br/>static files]
    end
    subgraph S[Shared ARM server]
        C[Caddy<br/>HTTPS]
        A[Backend<br/>Spring Boot]
        K[Keycloak]
        P[(Postgres<br/>+ pgvector)]
    end
    O[(Oracle Object Storage<br/>S3 API)]
    G[Gemini API]
    Q[Groq API<br/>fallback]
    B -->|app files| F
    B -->|sign in| K
    B -->|API calls + token| C --> A
    A -->|checks token keys| K
    A --> P
    A -->|original PDFs| O
    A --> G
    A -.->|if Gemini fails| Q
```

## 1. Pieces and where they run

| Piece | Where | Notes |
|---|---|---|
| Angular app | Netlify, Vercel or Cloudflare Pages (all free) | Static files from `frontend/dist`. Config for each is in the repo (section 6). |
| Backend | Container on the server | Image `ghcr.io/arfath-abbas/ai-document-assistant-backend` (amd64 and arm64), built and pushed by CI on every green push to `main`. |
| Postgres 18 + pgvector 1.0 | The server (shared) | A database and user of its own. |
| Keycloak | The server (shared) | The `docassist` realm, from `keycloak/docassist-realm.json`. |
| Original PDFs | Oracle Object Storage (free 20 GB, S3-compatible) | Shared with the other projects, hence the per-user limits. |
| Chat models | Gemini free tier, Groq free tier as backup | Keys as environment variables. |

The first start of the backend downloads the embedding model (130 MB, checked against a fixed SHA-256) into the `/models` volume, so the server needs outgoing internet access, and the volume should be kept.

## 2. Postgres

The backend's migrations (Flyway, run at startup) need a user that can:

- `CREATE EXTENSION vector` (V1). If the user isn't a superuser, an admin has to run `CREATE EXTENSION vector;` in the database once beforehand.
- `CREATE ROLE docassist_app` and grant it rights (V3). Needs `CREATEROLE`. Without it, an admin can create the role once and hand it to the app's user (`CREATE ROLE docassist_app NOLOGIN; GRANT docassist_app TO docassist WITH ADMIN OPTION;`); the migration skips creating a role that exists. That route is untested: the migration has only run with a user allowed to create roles. Role names are server-wide, so no other project may use this name.

Every request then runs as `docassist_app` with row-level security, so even a query missing its user filter can't read another user's rows. The connecting user is not restricted by it (background work needs that), so don't use a superuser needlessly.

## 3. Object storage

The backend speaks the S3 API. For Oracle Object Storage:

1. Create a bucket (or let the app create `docassist-documents` at startup, which needs permission to).
2. Create a **Customer Secret Key** for a user allowed to read and write that bucket: its pair is `S3_ACCESS_KEY` / `S3_SECRET_KEY`.
3. `S3_ENDPOINT` is `https://<namespace>.compat.objectstorage.<region>.oraclecloud.com`, and `S3_REGION` the region id. The client already uses path-style requests and sends checksums only where required, which Oracle's compatibility layer needs.

## 4. Keycloak

1. Import the realm (the compose file in the repo does this for local use with `--import-realm`; for the server, import `keycloak/docassist-realm.json` in the admin console, or start Keycloak with the file in `/opt/keycloak/data/import`).
2. In the realm, client `docassist-web`, add the hosted frontend's address to **Valid redirect URIs** (`https://<your-pages-domain>/*`) and **Web origins** (`https://<your-pages-domain>`). The file only knows `http://localhost:4201`.
3. Keycloak must be served over https at a stable address. The backend's `KEYCLOAK_ISSUER` has to equal it exactly (`https://login.example.com/realms/docassist`): that value is compared with the `iss` of every token. `KEYCLOAK_JWKS` (the signing keys) may use an internal address.
4. Optional, "Sign in with GitHub": create a GitHub OAuth app with the callback `https://login.example.com/realms/docassist/broker/github/endpoint` and run `scripts/keycloak-github.ps1` against that Keycloak, as in the README.

## 5. The backend

On the server (with Docker or Podman Compose):

```sh
cp -r deploy ~/docassist && cd ~/docassist
cp .env.example .env     # fill in every value; never commit .env
docker compose up -d
```

`deploy/docker-compose.yml` starts the backend and Caddy, which gets the HTTPS certificate for `API_HOST` by itself (the name must point at the server; ports 80 and 443 open) and passes events through unbuffered. `DOCASSIST_ALLOWED_ORIGINS` must list the frontend's address, or the browser will refuse the API's answers (CORS).

Check it: `https://<API_HOST>/actuator/health` says `UP`, and `https://<API_HOST>/swagger-ui.html` shows the API. The container has a health check of its own (`docker ps` shows `healthy`).

Memory: with `-Xmx512m` the app measured about 450 MB idle and 676 MB at peak on the laptop; the container defaults to a 384 MB heap and a 1 GB limit. Re-measure on the server and adjust `BACKEND_HEAP_MB`.

## 6. The frontend

The same build works on every host; `app-config.json` says where Keycloak and the API are. `npm run build:hosted` builds and then writes that file from environment variables (`frontend/scripts/write-app-config.mjs`):

| Variable | Value |
|---|---|
| `DOCASSIST_KEYCLOAK_URL` | Keycloak's address, e.g. `https://login.example.com` (https, no path) |
| `DOCASSIST_API_URL` | The API's address, e.g. `https://api.example.com`; leave out only if the API is on the app's own address |
| `DOCASSIST_KEYCLOAK_REALM`, `DOCASSIST_KEYCLOAK_CLIENT_ID` | Only if they differ from `docassist` and `docassist-web` |

Without `DOCASSIST_KEYCLOAK_URL` the local settings stay, so the command also works on a laptop. Set the variables in the host's settings, never in a file.

**Netlify** (the closest fit): new site from the GitHub repo, base directory `frontend`; `netlify.toml` sets the build command and folder. `public/_headers` (security headers, caching) and `public/_redirects` (every path serves the app, for client-side routing) are used as they are.

**Vercel**: import the repo, set the root directory to `frontend`; `vercel.json` has the build command, the output folder, the same headers (Vercel doesn't read `_headers`) and the rewrite for client-side routing. A test keeps its headers equal to `_headers`.

**Cloudflare Pages**: build command `npm run build:hosted`, output `dist/ai-document-assistant/browser`, root `frontend`. It reads `_headers` and routes unknown paths to the app by itself. Or from a terminal: `npm run build:hosted` with the variables set, then `npx wrangler pages deploy dist/ai-document-assistant/browser --project-name docassist`.

The Content-Security-Policy allows `https:` for connections and frames, because the API and Keycloak are on other addresses; tighten `connect-src` and `frame-src` to those two addresses (in `_headers` and `vercel.json`) once they're known.

**Until the server exists** the frontend can be deployed on its own. Visitors then see "The demo is offline right now" with a retry button and a link to the repository, instead of a blank page: at start-up the app checks that Keycloak answers (6 s limit) and shows that notice if not. Once the backend is up, the same site works with no new deployment, as long as `DOCASSIST_KEYCLOAK_URL` and `DOCASSIST_API_URL` already name the final addresses (and Keycloak lists the site as an allowed redirect, section 4).
## Current state

| Piece | State |
|---|---|
| Frontend | Live on Netlify at https://documentassistanceai.netlify.app (base directory `frontend`, build `npm run build:hosted`, publish `dist/ai-document-assistant/browser`). Its variables `DOCASSIST_KEYCLOAK_URL` and `DOCASSIST_API_URL` hold **placeholder addresses ending in `.invalid`**, so visitors see the offline notice. |
| Backend image | Published by CI to `ghcr.io/arfath-abbas/ai-document-assistant-backend`. |
| Server, Postgres, Keycloak, object storage, Groq key, domain | Not set up yet. |

**To bring the live site to life, once the server runs:**

1. Keycloak, client `docassist-web`: add `https://documentassistanceai.netlify.app/*` to the valid redirect URIs and `https://documentassistanceai.netlify.app` to the web origins.
2. Backend `.env`: `DOCASSIST_ALLOWED_ORIGINS=https://documentassistanceai.netlify.app`.
3. Netlify, Site configuration > Environment variables: set `DOCASSIST_KEYCLOAK_URL` to Keycloak's real address and `DOCASSIST_API_URL` to the backend's own address (two different values), then trigger a deploy.
4. Open the site and run the checklist below.

A harmless console message appears on the live site: "Content Security Policy blocked an inline script". The script isn't ours (it's not in the HTML the site serves; Netlify adds one as the page is delivered), it's blocked, and nothing visible depends on it.

## 7. After the first deployment

- Sign up, add the sample PDF, ask a question, open a source: the whole path, on the real server.
- Switch Gemini off (wrong key) to see the Groq fallback answer, once a `GROQ_API_KEY` is set.
- Measure again and update the README's numbers, which are from a laptop: processing time of the 36-page sample on the 2-CPU ARM server, memory, and Lighthouse on the live address.
- Pin `BACKEND_TAG` to a commit id when a version should stay put.

## What's tested, and what isn't

Tested:

- The image: built for amd64, run as a non-root user against the real Postgres, storage and Keycloak containers, started in 17 s, and reported healthy by its own health check. Built for arm64 too (it only copies the jar, so the architecture is that of the base image), but an arm64 container hasn't been run.
- The frontend with its start-up check: with Keycloak unreachable the offline notice shows (and "Try again" brings the app back once it answers); an end-to-end test covers it.
- The settings writer for the hosts (`write-app-config.mjs`): unset, set and invalid values. The `netlify.toml`, `vercel.json` and `_redirects` files are consistency-tested against `_headers`, but no host has read them yet.
- The frontend build with the headers in `_headers` applied: sign-in, sample, streamed answer, cited page with the passage marked and the PDF viewer, with no browser errors.
- The frontend and API on different addresses (`apiUrl`): the same journey, including the login token, the streamed answer and the file download across origins (CORS).
- The embedding model's arm64 libraries: CI runs the backend tests on an arm64 runner.

Not tested, because it needs the real accounts and server:

- The compose file and Caddyfile, Oracle Object Storage, the Keycloak hostname setup, GHCR publishing (the CI job runs on the first push after this change), and any of the three static hosts.
