# AI Document Assistant

Upload PDFs, ask questions in plain English, and get answers that stream in word by word with **citations** to the exact page and passage they came from. Each user's documents are private to them.

Built with Angular, Spring Boot, Spring AI, Postgres + pgvector and Keycloak, on free tiers only.

**Live site: https://documentassistanceai.netlify.app** (the Angular app on Netlify). **The backend server isn't set up yet, so for now the site shows "The demo is offline right now".** Everything below, including the demo GIF and measurements, comes from running the whole app locally. The site starts working, with no new deployment, once the backend and Keycloak are online.

> **Status:** milestone 9. All features are built and tested; the frontend is live on Netlify, and the backend/server hosting is the one piece still to do. Sign in (or create an account, or use GitHub), upload PDFs or try the sample, ask questions and watch the answer stream in; clicking a citation opens the PDF page beside the answer with the passage highlighted. Light and dark themes, and a phone layout. Every user only ever sees their own documents. Answer quality is measured on a fixed question set, and CI fails if search gets worse. Free-tier limits with clear messages, a backup model when Gemini is out of quota, and clean-up of abandoned accounts' files. Tested end to end in a real browser, with accessibility checks; API described in OpenAPI, backend packaged as a multi-architecture container image, deployment guide ready (only the frontend is deployed so far). Planned design and decisions: [`docs/PROJECT_CONTEXT.md`](docs/PROJECT_CONTEXT.md).

![Asking a question, opening the cited page with the passage highlighted, and switching to the dark theme](docs/images/demo.gif)

| Reading room | Night reading | On a phone |
|---|---|---|
| ![The reading room: library, answer with numbered citations, and the cited PDF page with the passage highlighted](docs/images/reading-room.png) | ![The same in the dark theme](docs/images/reading-room-dark.png) | ![The source on a phone, one pane at a time](docs/images/phone.png) |

## Architecture

```mermaid
flowchart LR
    subgraph Browser
        UI[Angular app<br/>reading room + pdf.js viewer]
    end
    KC[Keycloak<br/>login, PKCE]
    subgraph Backend[Spring Boot backend]
        API[REST + SSE API<br/>JWT checks, limits]
        W[Ingestion workers<br/>PDFBox, splitter, ONNX embedder]
        R[Retrieval<br/>vector + full-text, RRF]
        L[Answers<br/>Spring AI, citation filter]
    end
    PG[(Postgres + pgvector<br/>jobs, passages, row-level security)]
    S3[(S3-compatible storage<br/>original PDFs)]
    GM[Gemini]
    GQ[Groq, fallback]
    UI -- sign in --> KC
    UI -- "upload, ask, token" --> API
    API --> PG
    API --> S3
    API -- "queue a job" --> PG
    PG -- "SKIP LOCKED" --> W
    W --> S3
    W -- passages + vectors --> PG
    API --> R --> PG
    R --> L
    L --> GM
    L -. "if Gemini fails" .-> GQ
    API -. "events and answer tokens (SSE)" .-> UI
```

## How it works so far
1. **Sign in**: Keycloak (self-hosted) handles accounts, passwords and "Sign in with GitHub". The Angular app uses the authorization code flow with PKCE: the browser goes to Keycloak's page, comes back with a one-time code, and only that tab can turn it into tokens. Every API call carries the access token; Spring Security checks its signature, issuer, expiry and that it was issued for this API.
2. **Upload** (`POST /api/documents`): the file is checked, stored in S3-compatible object storage under the user's folder, and queued. The reply comes at once; the browser follows the progress live (`GET /api/documents/events`, Server-Sent Events).
3. **Process in the background**: worker threads take jobs from a queue table in Postgres (`SELECT … FOR UPDATE SKIP LOCKED`, so two workers never take the same job). A job held by a worker that crashed is taken over once its lease runs out; temporary errors are retried with a growing wait. Apache PDFBox reads the text page by page; it's split into passages of about 250 words that never cross a page break, so each passage has one exact page number.
4. **Embed**: each passage is turned into 384 numbers by the open-source [bge-small-en-v1.5](https://huggingface.co/BAAI/bge-small-en-v1.5) model, run inside the Java app with ONNX Runtime (no API calls, no quota). Stored in Postgres with pgvector.
5. **Ask** (`POST /api/questions/stream`): two searches run over the user's own documents: pgvector finds passages close in meaning to the question, and Postgres full-text search finds passages containing its words. The two rankings are merged (reciprocal rank fusion) into the best 6 passages. Running headers and footers ("Page 3 of 60") were stripped during processing so they don't blur the matches. Gemini gets them numbered and must cite them like `[2]`. The answer streams to the browser as Server-Sent Events while it's written. Citation numbers that weren't one of the passages are removed before they're shown, even mid-stream, and the app says "not found" instead of guessing.
6. **Read**: the Angular app renders the answer as Markdown (raw HTML from the model is shown as text, so a document can't inject markup), with each `[n]` as a highlighter-style marker.
7. **Check the source**: clicking a marker opens the cited page in a side panel, drawn with [pdf.js](https://mozilla.github.io/pdf.js/) from the original file (`GET /api/documents/{id}/file`, owner-checked), with the passage marked like a highlighter. The stored passage text and pdf.js's text of the page never match exactly (different PDF readers, joined hyphenations, removed headers), so both are reduced to letters and digits and the passage is found by short anchors at its start and end. pdf.js is only downloaded the first time a source is opened.

**Keeping users apart, twice over.** Every query filters by the signed-in user. On top of that, each request's database connection switches to a restricted Postgres role with **row-level security**, so the database itself hides other users' rows, even from a query that forgot its filter. Tests check both layers.

**Staying within free tiers.** Each person can keep 10 documents and ask 30 questions a day, one at a time; everyone together gets 400 questions a day, below the free model quotas. Counts live in Postgres and are taken in a single statement, so simultaneous requests can't sneak past a limit (tested with 8 at once). Only questions that reach the model count, and one that fails is given back. When a limit is reached the API answers 429 (or 409 for documents) with a message for the user and when to try again; the app shows what's left and why a button is off. If Gemini fails before writing anything, the question goes to **Groq** (`gpt-oss-120b`, OpenAI-compatible API) instead, and Gemini is skipped for a minute. Documents of people who haven't signed in for 30 days are deleted, files included.

## Measured so far

| What | Result |
|---|---|
| Uploading IRS Publication 15 (60 pages, 1.9 MB) | Reply in 0.5 s; searchable ~15 s later (1.5 s reading + splitting, 12.9 s embedding 268 passages, 0.15 s saving) |
| Backend killed halfway through processing, then restarted | The job was picked up again by itself and finished (once its 60 s lease ran out) |
| Search finds the answering page in the 6 passages given to the model | 54 of 55 questions (98%); right page ranked first for 78% |
| Answers citing a page that answers the question | 52 of 55 (95%) |
| Questions the documents can't answer, replied "not found" | 10 of 10 |
| Time to the answer appearing (Gemini 3.5 Flash-Lite, free tier) | median 2.7 s, 95th percentile 5.3 s, almost all of it waiting for Gemini |
| Backend memory (`-Xmx512m`) | ~450 MB idle, 676 MB at peak while processing the 36-page sample and answering; the Java heap itself is under 100 MB, most of the rest is the embedding model and ONNX Runtime |
| Lighthouse, welcome page (production build, gzip) | Mobile: performance 95, accessibility 100, best practices 100, SEO 100. Desktop: 100 / 100 / 100 / 100 |
| Download size | 87 kB (gzipped) to first screen; the reading room adds 35 kB, the PDF viewer 112 kB the first time a source is opened |
| Backend container image | 613 MB (Temurin 25 JRE + the jar); starts in 17 s and reports healthy, running as a non-root user |

Quality numbers are from 65 questions about three public-domain government PDFs (`eval/`). How they're measured, what still goes wrong, and why hybrid search and header removal were kept: [`docs/evaluation.md`](docs/evaluation.md).

Laptop: AMD Ryzen AI 9 HX PRO 375, JDK 25. All numbers are from this laptop; they'll be re-measured on the server, and on the live site, once it's running.

## Layout

| Folder | What it is |
|---|---|
| `backend` | Spring Boot app (Java 25, Maven): login checks, upload, ingestion, search, chat API |
| `frontend` | Angular app |
| `keycloak` | The `docassist` realm (login settings), loaded by Keycloak on first start |
| `docker-compose.yml` | Postgres with pgvector, SeaweedFS (S3-compatible file storage) and Keycloak for local development |
| `scripts` | `dev-up.ps1` / `dev-down.ps1`: the same services with plain Podman on Windows (no compose tool needed); `keycloak-github.ps1`: adds GitHub sign-in |
| `e2e` | Playwright end-to-end tests of the whole app, with accessibility checks |
| `eval` | Question set with known answers, and the public-domain PDFs it's about |
| `deploy` | Compose file and Caddyfile for running the backend image on a server |
| `docs` | Project notes, decisions, the evaluation write-up, the deployment guide, the OpenAPI description and the pictures above |

The frontend is organised by role: `core/` (API clients, login, theme, HTTP helpers), `shared/` (small reusable pieces), and `features/` (`chat` for the reading room, `reader` for the PDF source viewer, `welcome`), one folder per component.

## Deploying

[`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) is the guide: Netlify, Vercel or Cloudflare Pages for the frontend (config for each is in `frontend/`; deployed before the backend exists, it shows an "offline" notice instead of a blank page), a container on a server for the backend (CI publishes `ghcr.io/arfath-abbas/ai-document-assistant-backend` for x64 and arm64 after every green push to `main`), Postgres with pgvector, Keycloak and Oracle Object Storage as the supporting services. It also lists what has been tested (the image, the frontend with its security headers, the API on a different address from the app) and what couldn't be without a real server.

## Prerequisites
- JDK 25
- Node 24 and npm 11
- Podman (or Docker)

## Run locally

1. Start the helper services, either with a compose tool:
   ```sh
   podman compose up -d
   ```
   or, on Windows without one (safe to run again; does nothing if already running):
   ```powershell
   .\scripts\dev-up.ps1          # stop with .\scripts\dev-down.ps1 [-StopMachine]
   ```
   | Service | Address | Dev credentials |
   |---|---|---|
   | Postgres + pgvector | `localhost:5433`, database `docassist` | `docassist` / `docassist` |
   | SeaweedFS S3 API | `http://localhost:8333` | `docassist` / `docassist-secret` |
   | Keycloak | `http://localhost:8180` (admin console), realm `docassist` | `admin` / `admin` (console only) |

   The ports differ from the defaults so this project can run next to the trading-dashboard project. Override them with `POSTGRES_PORT`, `S3_PORT` and `KEYCLOAK_PORT`.
2. Get a free Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey) and put it in an environment variable (never in a file in the repo):
   ```powershell
   $env:GEMINI_API_KEY = '<your key>'      # PowerShell; use export on macOS/Linux
   ```
   The free tier may use prompts to improve Google's products, so don't upload sensitive documents.

   Optional: a free [Groq key](https://console.groq.com/keys) as backup for when Gemini's quota runs out (`$env:GROQ_API_KEY = '<your key>'`). Without it the app runs on Gemini alone.
3. Start the backend (from `backend/`):
   ```sh
   ./mvnw spring-boot:run                       # http://localhost:8090
   ```
   The first start downloads the embedding model (130 MB, checked by SHA-256) to `~/.cache/docassist/models`.
4. Start the Angular app (from `frontend/`):
   ```sh
   npm install
   npm start                                    # http://localhost:4201
   ```
   Open http://localhost:4201 and choose **Create an account** (any made-up email works locally; nothing is sent). The dev server forwards `/api` to the backend, so the browser talks to one address. (Port 4201, not Angular's usual 4200, so the trading-dashboard app can run at the same time.) No PDF to hand? **Try a sample PDF** adds the FTC's public-domain guide to protecting personal information, with questions to try once it's ready.
5. Optional, **Sign in with GitHub**: create a GitHub OAuth app (GitHub → Settings → Developer settings → OAuth Apps) with homepage `http://localhost:4201` and callback `http://localhost:8180/realms/docassist/broker/github/endpoint`, then:
   ```powershell
   $env:GITHUB_CLIENT_ID = '...'; $env:GITHUB_CLIENT_SECRET = '...'
   .\scripts\keycloak-github.ps1                # -Remove to take it off again
   ```

Keycloak reads `keycloak/docassist-realm.json` only when the realm doesn't exist yet. To start over with a changed file (this deletes the local accounts): `podman rm -f da-keycloak; podman volume rm da-keycloak-data; .\scripts\dev-up.ps1`.

## Tests

```sh
cd backend && ./mvnw verify          # unit + Testcontainers tests (needs Podman/Docker running); fails below 80% coverage
cd frontend && npm test -- --watch=false
cd e2e && npm ci && npx playwright install chromium && npx playwright test   # end-to-end, see below
```

**End-to-end tests** (`e2e/`, Playwright) drive the whole app in a real browser: sign up through Keycloak's registration page, upload a PDF and wait for processing, ask and read the streamed answer, open the cited page and check the passage is marked, page through the PDF, ask something the document can't answer, remove the document, switch themes, use the sample PDF, check two users can't see each other's documents (also by calling the API with the other user's token), and the phone layout. Every screen is checked with [axe](https://github.com/dequelabs/axe-core) for WCAG 2.2 A/AA problems in both themes. They need the helper services running (`podman compose up -d` or `scripts/dev-up.ps1`) and start the backend and Angular dev server themselves; the backend runs with a predictable stand-in for Gemini (`E2eApplication`, via `spring-boot:test-run`), so no API key is needed. `PW_CHANNEL=msedge` uses an installed Edge instead of downloading Chromium. Test accounts are named `e2e-…`.

Backend tests use real Postgres + pgvector, SeaweedFS and Keycloak containers and the real embedding model; only Gemini is replaced by a scripted stand-in, so tests need no API key. Most tests sign in with tokens made by the test itself (signed with a key it serves the way Keycloak does); one test starts the real Keycloak from the realm file and checks the app accepts the tokens it issues. Isolation tests check that one user can't list, open, delete, search or cite another's documents, and that the database hides other users' rows even from an unfiltered query. The queue tests run 8 workers claiming at once and check none get the same job; one test runs the real web server and worker to check that progress and answer pieces reach the client as they happen, and only the owner's progress.

`RetrievalEvaluationIntegrationTest` runs every question in `eval/golden-set.json` through the search and fails the build if the right page reaches the model for fewer than 80% of them (report in `backend/target/evaluation/retrieval.md`). Grading Gemini's actual answers uses about 175 API calls, so it only runs on request:

```sh
cd backend && ./mvnw test -Dtest=AnswerEvaluationIntegrationTest -Ddocassist.eval.answers=true   # needs GEMINI_API_KEY, ~18 min
```

CI runs all of these on every push and pull request (`.github/workflows/ci.yml`): the backend on both x64 and arm64, the frontend, and the end-to-end tests against the compose services. The end-to-end job also starts the packaged jar on its own, since tests run with the test classpath and can miss a dependency only the jar lacks (it happened once).

## API

The API is described in OpenAPI 3.1: [`docs/openapi.json`](docs/openapi.json) (kept in step by a test), or live at http://localhost:8090/v3/api-docs with Swagger UI at http://localhost:8090/swagger-ui.html. Every `/api` call needs a Keycloak access token (`Authorization: Bearer …`). Errors are RFC 9457 problem details whose `detail` is written for users.
