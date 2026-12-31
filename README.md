# AI Document Assistant

Upload PDFs, ask questions in plain English, and get answers that stream in word by word with **citations** to the exact page and passage they came from. Each user's documents are private to them.

Built with Angular, Spring Boot, Spring AI, Postgres + pgvector and Keycloak, on free tiers only.

> **Status:** milestone 3. A basic Angular screen lets you upload PDFs (processed in the background, with live progress), ask questions and watch the answer stream in; clicking a citation opens the passage it came from. Login, the final visual design and the rest follow. Planned design and decisions: [`docs/PROJECT_CONTEXT.md`](docs/PROJECT_CONTEXT.md).

## How it works so far

1. **Upload** (`POST /api/documents`): the file is checked, stored in S3-compatible object storage, and queued. The reply comes at once; the browser follows the progress live (`GET /api/documents/events`, Server-Sent Events).
2. **Process in the background**: worker threads take jobs from a queue table in Postgres (`SELECT … FOR UPDATE SKIP LOCKED`, so two workers never take the same job). A job held by a worker that crashed is taken over once its lease runs out; temporary errors are retried with a growing wait. Apache PDFBox reads the text page by page; it's split into passages of about 250 words that never cross a page break, so each passage has one exact page number.
3. **Embed**: each passage is turned into 384 numbers by the open-source [bge-small-en-v1.5](https://huggingface.co/BAAI/bge-small-en-v1.5) model, run inside the Java app with ONNX Runtime (no API calls, no quota). Stored in Postgres with pgvector.
4. **Ask** (`POST /api/questions/stream`): the question is embedded the same way, and pgvector finds the 6 closest passages. Gemini gets them numbered and must cite them like `[2]`. The answer streams to the browser as Server-Sent Events while it's written. Citation numbers that weren't one of the passages are removed before they're shown, even mid-stream, and the app says "not found" instead of guessing.
5. **Read**: the Angular app renders the answer as Markdown (raw HTML from the model is shown as text, so a document can't inject markup), with each `[n]` as a link to its source passage and page.

## Measured so far

| What | Result |
|---|---|
| Uploading IRS Publication 15 (60 pages, 1.9 MB) | Reply in 0.5 s; searchable ~15 s later (1.5 s reading + splitting, 12.9 s embedding 268 passages, 0.15 s saving) |
| Backend killed halfway through processing, then restarted | The job was picked up again by itself and finished (once its 60 s lease ran out) |
| Time to first word of an answer (Gemini 3.5 Flash-Lite, free tier) | ~1.5–6 s, mostly waiting for Gemini; short answers then arrive within ~0.3 s |

Laptop: AMD Ryzen AI 9 HX PRO 375, JDK 25. Re-measured on the server later.

## Layout

| Folder | What it is |
|---|---|
| `backend` | Spring Boot app (Java 25, Maven): upload, ingestion, search, chat API |
| `frontend` | Angular app |
| `docker-compose.yml` | Postgres with pgvector, SeaweedFS (S3-compatible file storage) and Keycloak for local development |
| `scripts` | `dev-up.ps1` / `dev-down.ps1`: the same services with plain Podman on Windows (no compose tool needed) |
| `docs` | Project notes and decisions |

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
   | Keycloak | `http://localhost:8180` | `admin` / `admin` |

   The ports differ from the defaults so this project can run next to the trading-dashboard project. Override them with `POSTGRES_PORT`, `S3_PORT` and `KEYCLOAK_PORT`.
2. Get a free Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey) and put it in an environment variable (never in a file in the repo):
   ```powershell
   $env:GEMINI_API_KEY = '<your key>'      # PowerShell; use export on macOS/Linux
   ```
   The free tier may use prompts to improve Google's products, so don't upload sensitive documents.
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
   Open http://localhost:4201. The dev server forwards `/api` to the backend, so the browser talks to one address. (Port 4201, not Angular's usual 4200, so the trading-dashboard app can run at the same time.)

The API can also be used directly (in Windows PowerShell, type `curl.exe`, since `curl` there is a different command):

```sh
curl -F "file=@some.pdf" http://localhost:8090/api/documents
curl -H "Content-Type: application/json" -d '{"question":"What are the payment terms?"}' http://localhost:8090/api/questions
curl -N -H "Content-Type: application/json" -d '{"question":"What are the payment terms?"}' http://localhost:8090/api/questions/stream
```

## Tests

```sh
cd backend && ./mvnw verify          # unit + Testcontainers tests (needs Podman/Docker running) + JaCoCo report
cd frontend && npm test -- --watch=false
```

Backend tests use real Postgres + pgvector and SeaweedFS containers and the real embedding model; only Gemini is replaced by a scripted stand-in, so tests need no API key. The queue tests run 8 workers claiming at once and check none get the same job; one test runs the real web server and worker to check that progress and answer pieces reach the client as they happen.

CI runs both on every push and pull request (`.github/workflows/ci.yml`), with the backend tested on both x64 and arm64.
