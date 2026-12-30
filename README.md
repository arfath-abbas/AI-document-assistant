# AI Document Assistant

Upload PDFs, ask questions in plain English, and get answers that stream in word by word with **citations** to the exact page and passage they came from. Each user's documents are private to them.

Built with Angular, Spring Boot, Spring AI, Postgres + pgvector and Keycloak, on free tiers only.

> **Status:** milestone 1 (walking skeleton, backend only). You can upload a PDF and ask a question over the REST API; the answer cites the page it came from. Streaming, the Angular screens, login and the rest follow. Planned design and decisions: [`docs/PROJECT_CONTEXT.md`](docs/PROJECT_CONTEXT.md).

## How it works so far

1. **Upload** (`POST /api/documents`): Apache PDFBox reads the text page by page. It's split into passages of about 250 words that never cross a page break, so each passage has one exact page number.
2. **Embed**: each passage is turned into 384 numbers by the open-source [bge-small-en-v1.5](https://huggingface.co/BAAI/bge-small-en-v1.5) model, run inside the Java app with ONNX Runtime (no API calls, no quota). Stored in Postgres with pgvector.
3. **Ask** (`POST /api/questions`): the question is embedded the same way, and pgvector finds the 6 closest passages. Gemini gets them numbered and must cite them like `[2]`. The backend removes any citation number that wasn't one of the passages, and answers "not found" instead of guessing.

## Measured so far

| What | Result |
|---|---|
| Ingesting IRS Publication 15 (60 pages, 1.9 MB) | 14.2 s total: 1.6 s reading + splitting, 12.2 s embedding 273 passages, 0.2 s saving |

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
4. Try it (in Windows PowerShell, type `curl.exe`, since `curl` there is a different command):
   ```sh
   curl -F "file=@some.pdf" http://localhost:8090/api/documents
   curl -H "Content-Type: application/json" -d '{"question":"What are the payment terms?"}' http://localhost:8090/api/questions
   ```
5. Start the Angular app (from `frontend/`; still a placeholder page):
   ```sh
   npm install
   npm start                                    # http://localhost:4200
   ```
   The dev server forwards `/api` to the backend, so the browser talks to one address.

## Tests

```sh
cd backend && ./mvnw verify          # unit + Testcontainers tests (needs Podman/Docker running) + JaCoCo report
cd frontend && npm test -- --watch=false
```

Backend tests use a real Postgres + pgvector container and the real embedding model; only Gemini is replaced by a scripted stand-in, so tests need no API key.

CI runs both on every push and pull request (`.github/workflows/ci.yml`), with the backend tested on both x64 and arm64.
