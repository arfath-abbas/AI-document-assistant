# AI Document Assistant

Upload PDFs, ask questions in plain English, and get answers that stream in word by word with **citations** to the exact page and passage they came from. Each user's documents are private to them.

Built with Angular, Spring Boot, Spring AI, Postgres + pgvector and Keycloak, on free tiers only.

> **Status:** milestone 0 (project skeleton and CI). Features, an architecture diagram, a demo and measured numbers will be added as they're built. Planned design and decisions: [`docs/PROJECT_CONTEXT.md`](docs/PROJECT_CONTEXT.md).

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
2. Start the backend (from `backend/`):
   ```sh
   ./mvnw spring-boot:run                       # http://localhost:8090
   ```
3. Start the Angular app (from `frontend/`):
   ```sh
   npm install
   npm start                                    # http://localhost:4200
   ```
   The dev server forwards `/api` to the backend, so the browser talks to one address.

## Tests

```sh
cd backend && ./mvnw verify          # tests + JaCoCo coverage report
cd frontend && npm test -- --watch=false
```

CI runs both on every push and pull request (`.github/workflows/ci.yml`).
