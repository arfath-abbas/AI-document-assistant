# AI Document Assistant – Project Context

Living notes for this project. Read this first in any new session, then continue the discussion.
Update this file after every decision.

## Status

- **Phase:** building. Owner said "go ahead" on 31 Dec 2026. At the owner's request Kiro chose all the open decisions (#8–#22 below); the owner may override any of them.
- **Milestone 0 (skeleton + CI): done.** Committed by the owner (`505aee3`); GitHub Actions CI passed.
- **Milestone 1 (walking skeleton, backend only): done.** 38 backend tests (incl. Testcontainers pgvector and the real embedding model), 96% instruction / 91% branch coverage. IRS Publication 15 (60 pages) ingested in 14.2 s. The owner tried it with a real Gemini key: works. Committed by the owner (`b1d6dcb`); CI passed on x64 **and arm64** (the ONNX model runs on ARM).
- The owner keeps the Gemini key out of files; on the work laptop it's set per PowerShell window (`$env:GEMINI_API_KEY`) or as a user environment variable. Running the backend locally also needs `JAVA_TOOL_OPTIONS` with the Zscaler truststore (see Local environment).
- **Milestone 2 (streaming + basic chat screen): done.** Committed by the owner (`37a904f`), plus the frontend folder restructure (`7833ecc`); CI passed (x64, arm64, frontend).
- **Milestone 3 (background processing, progress, original files in S3 storage): built and verified locally** on 31 Dec 2026: 73 backend tests and 41 Angular tests pass; production build OK (initial 70 kB gzipped, chat page lazy 29 kB). Live: IRS Publication 15 upload replied in 0.5 s (was 14.2 s), progress arrived live through the dev server, READY after ~15 s; killing the backend mid-embedding and restarting it resumed the job (READY 65 s after restart, attempt 2). **The owner hasn't tried it in a browser yet.** Not committed yet.
- Milestone 3 committed by the owner (`3065a62`).
- **Milestone 4 (login, GitHub sign-in, per-user isolation with row-level security): built and verified locally** on 31 Dec 2026: 88 backend tests (incl. a real Keycloak container) and 49 Angular tests pass; production build OK (initial 79 kB gzipped). Live: two users created in the local realm, signed in with a scripted authorization-code + PKCE flow (code without the verifier refused), Alice uploaded and got a cited answer; Bob got an empty list, 404 on her document (view and delete) and "not found" when asking about it. GitHub sign-in script tested with dummy credentials (login page showed the GitHub button), then removed again; **real GitHub sign-in needs the owner's own GitHub OAuth app.** **The owner hasn't tried it in a browser yet.** Not committed yet.
- Milestone 4 committed by the owner (`7aeecb7`); CI passed (x64, arm64, frontend).
- **Milestone 5 (retrieval quality: golden set, evaluation, CI gate, hybrid search): built and measured locally** on 31 Dec 2026: 95 backend tests pass (1 skipped: the on-demand answer evaluation), 94% instruction / 87% branch coverage; 49 Angular tests unchanged. Hybrid search kept (measured better), header/footer removal kept (measured better). Write-up with all numbers: `docs/evaluation.md`. Not committed yet.
- Next: milestone 6 (reading-room UI, citation side panel, PDF viewer with highlight, themes, sample-PDF button).

## Built so far (milestone 5)

- **Golden set** `eval/golden-set.json` + `eval/documents/` (open decision settled): IRS Publication 15 (2027, 60 pages), NIST CSF 2.0 (32 pages), FTC "Protecting Personal Information" (36 pages), all US government works (public domain). 55 answerable questions (18 "keyword" = uses the document's exact term, 37 "paraphrase" = reworded) with expected PDF page numbers, plus 10 unanswerable. Written by reading the documents before tuning; not edited to favour a setting.
- **Hybrid search** (#15, kept): Flyway `V4` adds `passages.content_tsv` (generated `to_tsvector('english', content)`) with a GIN index. `PassageSearch` in `HYBRID` mode runs the vector search and a full-text search (`plainto_tsquery('english', question)`, i.e. all words, ranked by `ts_rank_cd`), 30 candidates each (`docassist.retrieval.candidates`), merged by Reciprocal Rank Fusion `sum(1 / (60 + rank))` (`rrf-k`), in one SQL statement. `docassist.retrieval.mode` / `DOCASSIST_RETRIEVAL_MODE` = `HYBRID` (default) or `VECTOR`. The first version OR-ed the question's word stems; it measured worse than vector-only (hit@6 93%, MRR 0.76: common words matched too many passages) and was replaced. `RetrievedPassage.similarity` renamed `score` (RRF scores aren't similarities). Document filter now `ANY(CAST(:documentIds AS uuid[]))` with a `:filtered` flag.
- **Header/footer removal** (kept): `RepeatedLineRemover` drops lines among the first/last 4 non-blank lines of a page that recur there on ≥ half the pages (≥ 3), digits ignored. `docassist.ingestion.remove-repeated-lines: true` (new 9th `IngestionProperties` field). Fixes the "Page 33 of 60 Fileid: …" noise seen in milestone 3.
- **CI retrieval gate** `RetrievalEvaluationIntegrationTest` (test package `evaluation`, with `GoldenSet`, `GoldenDocuments`): ingests the 3 PDFs through the real pipeline as user `e7a10000-…e7a1`, runs every answerable question in both modes, writes `backend/target/evaluation/retrieval.md` (hit@1/3/6, MRR, by question kind, misses) and fails if the configured mode's **hit@6 < 80%** (open decision settled; k = `docassist.chat.top-k` = 6, not 5 as first written in #19). Adds ~60 s to the build. `QueueDrainer.Config` is now a nested test config imported by `@IntegrationTestConfig`.
- **Answer evaluation, on demand** `AnswerEvaluationIntegrationTest`: only with `-Ddocassist.eval.answers=true` (and `GEMINI_API_KEY`); own Spring context with the real Gemini model. Asks all 65 questions through `AnswerService.stream` (the browser's path), times first text and full answer, checks a citation hits an expected page, declines on unanswerable, and judges answered ones with Spring AI `FactCheckingEvaluator` and `RelevancyEvaluator` (same Gemini model as judge; their prompts replaced to ask for a bare yes/no, because they only accept an exact "yes"). ~175 calls spaced 4 s apart (`-Ddocassist.eval.pause-seconds`), each retried up to 4× with 30 s waits; `-Ddocassist.eval.only=id,id` for spot checks. Writes `backend/target/evaluation/answers.md`; fails below 80% right citations or 80% declined. ~18 min.
- Known misses (details in `docs/evaluation.md`): nist-04 (reworded beyond what bge-small connects; "Current/Target Profile"), irs-11 (right page retrieved, model too careful and said not found), nist-20 (true answer from other pages, missed the "primary audience" page).

## Built so far (milestone 4)

- **Keycloak realm** `keycloak/docassist-realm.json` (the single source for login settings; dev scripts, compose and a test all load it). Sign-up on, no email check (no mail server), brute-force protection, password ≥ 10 characters and not the username/email, access tokens 5 min, SSO idle 30 min. Client `docassist-web`: public, standard flow only (no implicit, no direct password grants), **PKCE S256 required**, redirect/web origin `http://localhost:4201`, and an **audience mapper** adding `docassist-api` to access tokens. Hosted URLs get added in milestone 9.
- `dev-up.ps1` mounts `keycloak/` into the container and starts `start-dev --import-realm`; a pre-milestone-4 container without the mount is replaced automatically (its data volume is kept). Keycloak skips the file once the realm exists; README explains starting over.
- `scripts/keycloak-github.ps1`: adds/updates/removes the GitHub identity provider through the Keycloak admin API, with `GITHUB_CLIENT_ID`/`GITHUB_CLIENT_SECRET` from the environment (never in a file). Needs a GitHub OAuth app with callback `http://localhost:8180/realms/docassist/broker/github/endpoint`. (In this agent's shell, running PowerShell scripts that call Keycloak directly sometimes hung; running them as a background job worked. Normal terminals are fine.)
- **Backend**: `spring-boot-starter-security-oauth2-resource-server`. All `/api/**` need a token; `/actuator/health` and `/info` are public. Stateless, CSRF off (bearer tokens, no cookies), CORS for `docassist.security.allowed-origins` (`DOCASSIST_ALLOWED_ORIGINS`, default `http://localhost:4201`) on `/api/**`. JWT settings: `issuer-uri` (`KEYCLOAK_ISSUER`) **and** `jwk-set-uri` (`KEYCLOAK_JWKS`); with only `issuer-uri` Spring fetches Keycloak's discovery document at startup, so the app (and tests) wouldn't start without Keycloak. `audiences: docassist-api`. User id = token `sub` (`CurrentUser`).
- **Isolation layer 1**: every request-side query takes the owner (`DocumentStore` methods with `ownerId`, `PassageSearch` filters `p.owner_id`); another user's document behaves as missing (404). The events stream only forwards the user's own documents. The owner id is never sent to the browser (`@JsonIgnore`). Storage keys are `users/<user id>/documents/<doc id>.pdf` (ids that aren't plain UUID-like strings are hashed, so a crafted token can't make a path).
- **Isolation layer 2, row-level security** (Flyway `V3`): `documents.owner_id` and a copy on `passages` (older documents became owner `before-login`, visible to nobody). Role `docassist_app` (NOLOGIN, granted to the migration user) with only what requests need: SELECT/INSERT/DELETE on documents, SELECT on passages, INSERT on ingestion_jobs. RLS enabled (not forced) with policies `owner_id = current_setting('app.user_id')`. `RowLevelSecurityDataSource` (wraps the pool via a BeanPostProcessor) runs one `set_config('role', …), set_config('app.user_id', …)` on every connection checkout: the user's id and `docassist_app` on a request thread, `none` (the owner, unrestricted) for workers/migrations. **On the shared server, `CREATE ROLE` needs CREATEROLE: an admin may have to create `docassist_app` once.**
- **Tests**: `TestJwts` makes Keycloak-shaped tokens with its own RSA key and serves the public key set from a tiny local HTTP server; `TestLogin` points `jwk-set-uri`/`issuer-uri` at it (imported next to `TestcontainersConfiguration`). `@IntegrationTestConfig` logs MockMvc requests in by default (`MockMvcBuilderCustomizer`). `LoginIntegrationTest`: 401 without/with bad tokens (expired, other issuer, wrong audience, other key, garbage), health public, CORS only for the frontend origin. `UserIsolationIntegrationTest`: list/get/delete/ask/stream across users, owner id not in JSON, unfiltered `SELECT count(*)` as Bob sees 0 rows, forged insert refused by RLS, UPDATE not permitted, per-user storage folder. `KeycloakLoginIntegrationTest`: real Keycloak 26.8.4 from the realm file; checks the client is public/PKCE/no password grant/no implicit, sign-up and brute-force protection on; then (password grant switched on for a moment via the admin API) the app accepts the real token and `sub` matches the user id. `RealServerIntegrationTest` also checks another user's events stream gets nothing.
- **Frontend**: `keycloak-angular` 22 + `keycloak-js` 26. `public/app-config.json` (Keycloak url/realm/client; read before bootstrap by `core/config/app-config.ts`, so one build works for every deployment), `public/silent-check-sso.html`. `core/auth/auth.ts` (`provideAuth`: check-sso, PKCE S256, session iframe off, auto token refresh, 30-minute inactivity sign-out; Bearer token only on `/api` URLs), `core/auth/auth-guard.ts` (`signedInGuard` → `/welcome`, `signedOutGuard` → `/`), `core/http/session-expired-interceptor.ts` (401 from `/api` → sign in again). New `features/welcome/welcome-page` (what the app does, Sign in / Create an account, note about the Gemini free tier). Header shows the signed-in name and Sign out.

## Built so far (milestone 3)

- **Upload** (`POST /api/documents`) now returns **202** quickly with the document in status `QUEUED`. `PdfTextExtractor.inspect` checks it first (PDF? password? ≤ 300 pages?) so obviously bad files still get an immediate 422; a PDF with no selectable text is only found during processing and ends as `FAILED`. Order: file stored first, then document row + job row in one transaction; if the database step fails the file is removed again.
- **Statuses** (`documents.status`, Flyway `V2`): `QUEUED → READING → EMBEDDING (progressDone/progressTotal, updated after each batch of 16) → READY`, or `FAILED` with `error` written for the user. Documents from milestones 1–2 became `READY`. Search only uses `READY` documents.
- **Queue** = `ingestion_jobs` table (decision #12). `JobQueue.claim` = one `UPDATE … WHERE id = (SELECT … FOR UPDATE SKIP LOCKED)` that takes the oldest runnable job: `QUEUED` with `run_after` passed, or `RUNNING` with an expired lease (`locked_until`). Each claim sets a new `claim_token`; `renew`, `complete` and `retryLater` only work with the current token, so a worker that lost its job can't save or fail it. Finished jobs are deleted (the document keeps the outcome). Deleting a document cascades to its job.
- **Worker** (`IngestionWorker`, SmartLifecycle): `docassist.ingestion.workers` platform threads (default 1; embedding keeps a core busy), polling every 2 s and woken at once by an upload; lease 60 s, renewed every 20 s while working. `DocumentProcessor`: `RejectedPdfException` → `FAILED` at once; any other error → retry after 10 s, 20 s… up to 3 tries (status back to `QUEUED` with "trying again shortly"), then `FAILED` ("please try uploading again"). Saving the passages and deleting the job happen in one transaction, and only if the job is still ours. A document deleted mid-processing is noticed at the next progress update and the work stops.
- **Live updates**: `GET /api/documents/events` (SSE via `SseEmitter`, 30-minute timeout, keep-alive comment every 25 s): a `ready` event once live, then a `document` event per change, from the in-memory `DocumentEvents` (Reactor sink; each subscriber has its own 1,000-item buffer). One app instance only; several would need e.g. Postgres LISTEN/NOTIFY. Clients load the list after `ready` and keep the newest `updatedAt` per document.
- **Delete** (`DELETE /api/documents/{id}`, 204/404): rows (passages and job cascade), then the stored file (a failure there is only logged). Added because failed uploads otherwise pile up.
- **Storage** (decision #13): `FileStorage` / `S3FileStorage` on AWS SDK v2 (`s3` + the small `url-connection-client`; Apache and Netty clients excluded). Settings `docassist.storage.s3.*` (`S3_ENDPOINT`, `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`), path-style, bucket `docassist-documents` created at startup if missing. Object key `documents/<uuid>.pdf` (milestone 4 adds the user). SDK checksums set to `WHEN_REQUIRED`, since SDK ≥ 2.30 adds checksums by default that several S3-compatible services (incl. Oracle's) reject.
- **Tests**: `TestcontainersConfiguration` now holds static Postgres + **SeaweedFS** containers shared by all test contexts (`@ImportTestcontainers`); a second set per context made Podman on Windows drop a request ("localhost:2375 failed to respond"). In `@IntegrationTestConfig` the workers are off and tests process jobs on their own thread with `QueueDrainer` (no timing guesses). `JobQueueIntegrationTest`: 8 concurrent claims never share a job, lease take-over with stale tokens refused, retry delay, oldest first, cascade on delete. `DocumentProcessingIntegrationTest`: statuses and events, scanned PDF fails, temporary errors retried 3× then give up, recovery after a temporary error, delete (incl. while queued), unusable files refused before anything is stored, only READY searched. `RealServerIntegrationTest` (real server + real worker): events stream shows `QUEUED, READING, EMBEDDING, READY` live, and the answer-flush check from milestone 2; it stops its worker afterwards so it can't take other tests' jobs.
- **Frontend**: `DocumentsStore` (new, `features/chat/state/`) connects to the events stream, loads the list after `ready`, applies changes that arrive meanwhile, keeps the newest version, reconnects (1 s after the server ends the stream; 1, 2, 4… up to 30 s after errors; `RECONNECT_DELAY_MS` token so tests use 100 ms). Multi-file upload, one after another. `ChatStore` now only holds the conversation and asks `DocumentsStore.searchIds()` (ticked and READY). New `document-item` component (status text, progress bar while indexing, failure reason, Remove with a confirm), `shared/busy-overlay` (spinner + backdrop over the documents panel during upload/delete; also blocks double clicks, per the owner's UI preference). `core/http/sse/sse-stream.ts` (`readSse`) shared by the answers and documents streams.
- Seen on the real PDF, for milestone 5: some passages start with page header noise ("Page 33 of 60 Fileid: …").

## Built so far (milestone 2)

- `POST /api/questions/stream` (`text/event-stream`): `token` events `{"text"}`, then exactly one `done` event (same JSON as `POST /api/questions`: `{found, answer, citations}`) or one `error` event `{"message"}` (safe to show; provider details only logged). Search runs before streaming starts, so validation and database errors are still normal HTTP problem details (client sends `Accept: text/event-stream, application/problem+json`). No documents → only `done` (not found), no model call. The model call stops if the client disconnects. `spring.mvc.async.request-timeout: 120s`. The plain `POST /api/questions` stays for scripts and the quality measurements in milestone 5.
- Decision #16 adjusted: no separate `citations` event; citations come with `done`, together with the **final cleaned answer text**, which the UI shows in place of the streamed pieces (they can differ slightly, e.g. a space left where a made-up citation was removed).
- `StreamingAnswer` holds back the start of the reply until it can't be `NOT_FOUND` (so the code word never flashes up), then passes pieces through `CitationStreamFilter`, which holds text from an unfinished `[` until it's clear whether it's a marker (capped at ~30 characters) and drops made-up numbers even when split across pieces. `CitationParser.rewrite` is shared by both.
- Tests: `ScriptedChatModel` now streams in 3-character pieces (splits markers) and can fail mid-stream; `StreamAnswersIntegrationTest` reads the SSE body; `StreamFlushingIntegrationTest` runs the real server (random port) with a model that waits 300 ms between pieces and checks the client receives them spread out (it passes, so nothing buffers the stream).
- Splitter fix found on the real IRS PDF: words broken at line ends with a **soft hyphen (U+00AD)** or U+2010 came out as "Thurs- day"; now joined, and leftover soft hyphens removed. Documents uploaded before this fix keep the old text (re-upload to fix).
- `frontend/` (basic screen; the full "reading room" design is milestone 6): `ChatPage` (lazy route) with `DocumentPanel` (upload button, list with checkboxes to limit the search, upload errors from problem details) and `ChatTurnView` (question, streamed answer, "Searching your documents…", Stop, sources as `<details>` with file, page and passage text; clicking a `[n]` marker opens its source). State in `ChatStore` (signals); one question at a time. `AnswersApi` streams with **HttpClient + fetch backend + `reportProgress`** (not `EventSource`, which can't POST or send the Authorization header needed in milestone 4) and its own `SseParser`. Answers rendered with **marked 18** (MIT): raw HTML tokens are escaped, then Angular's `[innerHTML]` sanitiser runs; `[n]` become `<a class="cite" href="#cite-n">` handled by a click listener. Design tokens (CSS variables) in `styles.scss` for milestone 6 to build on.
- Dev server now on **port 4201** (`angular.json`), because the trading-dashboard dev server uses 4200.
- **Frontend folder layout (owner asked for it: no crowded folders):** organised by role and feature, one folder per component (its `.ts`, `.html`, `.scss`, `.spec.ts`), at most ~4 files per folder. Import aliases `@core/*`, `@features/*` and `@shared/*` (`tsconfig.json` `paths`) instead of long `../../../` paths; imports inside a feature stay relative. Keep this pattern for new code (layout as of milestone 3):
  ```
  src/app/
    app.ts|html|scss|spec.ts, app.config.ts, app.routes.ts   (shell, providers, routes)
    core/                     app-wide, no UI
      api/models.ts           JSON shapes
      api/answers/            answers-api (+spec): streamed answers
      api/documents/          documents-api (+spec): list, upload, delete, live events
      auth/                   auth (provideAuth), auth-guard (+spec)
      config/                 app-config (+spec): reads /app-config.json
      http/                   problem, session-expired-interceptor (+specs)
      http/sse/               sse-parser (+spec), sse-stream (readSse over HttpClient)
    shared/
      busy-overlay/           spinner + backdrop for quick actions
    features/
      chat/                   the chat screen
        chat-page/            page component (lazy route), composes the parts below
        chat-turn/            one question + streamed answer + sources (+spec)
        document-panel/       upload button + document list
        document-item/        one document: status, progress, remove (+spec)
        state/                chat-store, documents-store (signals) (+specs)
        rendering/            answer-html: Markdown + citation links (+spec)
      welcome/
        welcome-page/         for visitors: what it is, Sign in / Create an account (+spec)
  ```
- Measured: Gemini 3.5 Flash-Lite takes ~1.5–6 s to the first piece (it "thinks" first), then a short answer arrives within ~0.3 s. Setting the thinking level to MINIMAL or LOW made no consistent difference over 3 tries each, so left at the default.

## Built so far (milestone 1)

- Endpoints: `POST /api/documents` (multipart `file`, ≤ 20 MB; ingests during the request for now) → 201 with id, filename, pages, passages; `GET /api/documents`; `POST /api/questions` `{question (≤ 1000 chars), documentIds?}` → `{found, answer, citations[{number, documentId, filename, page, text}]}`. Errors are RFC 9457 problem details: 422 for unusable PDFs (not a PDF, damaged, password-protected, > 300 pages, no selectable text), 400 for bad questions, 413 for too large, 503 + `Retry-After: 60` when the chat model fails (provider details are only logged).
- Packages under `io.github.arfathabbas.docassist`: `ingestion` (`PdfTextExtractor`, `PassageSplitter`, `IngestionService`), `embedding` (`TextEmbedder`, `OnnxTextEmbedder`, `ModelFiles`), `documents` (`DocumentStore`, `DocumentController`), `retrieval` (`PassageSearch`), `chat` (`AnswerService`, `CitationParser`, `QuestionController`), `storage` (`Vectors`), `web` (`ApiExceptionHandler`).
- Flyway `V1`: `CREATE EXTENSION vector`; `documents` (uuid v7 ids via Postgres 18 `uuidv7()`); `passages` (document, ordinal, page, content, `vector(384)`), HNSW index with `vector_cosine_ops`. No owner column yet (milestone 4; the dev database can simply be recreated).
- **Embeddings, how #9 is built:** own `OnnxTextEmbedder` (ONNX Runtime 1.32 + DJL HuggingFace tokenizers 0.36) instead of Spring AI's transformers module, because that module pulls in the PyTorch engine (a large native download at runtime) and only does mean pooling, while bge-small expects the [CLS] token output. Vectors are normalised to length 1. Questions get the model card's prefix "Represent this sentence for searching relevant passages: ". Model files pinned to Hugging Face revision `5c38ec7`, checked by SHA-256, downloaded once to `~/.cache/docassist/models/bge-small-en-v1.5` (`DOCASSIST_MODEL_DIR`). Both native libraries ship linux-aarch64 builds; CI now also runs the backend on GitHub's free `ubuntu-24.04-arm` runner to prove it.
- **Passages (#14, adjusted):** ~**250** words (not 350: ~330 tokens, safely under the model's 512-token limit), ~40 words of overlap, whole sentences (Java `BreakIterator`), never across a page break, paragraphs kept as blank lines, hyphenated line breaks joined, control characters removed (Postgres text can't hold NUL), very long "sentences" cut into pieces.
- **Prompt and citations (#15):** passages numbered `[n] (file, page p)` inside `<<<` `>>>` quotes (quote markers inside document text are broken up); system prompt says use only the passages, cite as `[n]`, reply exactly `NOT_FOUND` if the answer isn't there, and treat passage text as data, not instructions. `CitationParser` keeps valid numbers, rewrites `[1, 3]` as `[1][3]` and removes made-up numbers. No documents → "not found" without calling the model (saves quota).
- Gemini via `spring-ai-starter-model-google-genai`: model `gemini-3.5-flash-lite` (`GEMINI_CHAT_MODEL`), temperature 0.2, key from `GEMINI_API_KEY`. All other Spring AI model types switched off with `spring.ai.model.*=none`. Spring AI retry cut to 2 attempts (default is 10 with back-off up to 3 minutes). Without a key the app fails at startup with "Incomplete Google GenAI configuration".
- Tests: `@IntegrationTestConfig` = full app + Testcontainers pgvector + real embedding model + `ScriptedChatModel` (stand-in for Gemini that records the prompt); `TestPdfs` builds PDFs with PDFBox. The end-to-end test checks that the payment-terms page ranks first for a payment question, that a made-up citation `[9]` is removed, document filtering, error cases, and that a provider error doesn't leak to the client.
- Build gotchas fixed: Testcontainers 2 needs `commons-lang3` added explicitly (DJL's older `commons-compress` wins Maven's version choice and doesn't bring it); the JVM runs with `-Duser.timezone=UTC` (Windows reports `Asia/Calcutta`, which the Postgres 18 image rejects at connect time) and `--enable-native-access=ALL-UNNAMED` (ONNX/tokenizer native libraries), set in the Spring Boot plugin and surefire.

## Measured numbers

| What | Result | How / where |
|---|---|---|
| Ingestion, IRS Publication 15 (60 pages, 1.9 MB, public domain) | **14.2 s**: read + split 1.6 s, embed 12.2 s (273 passages, ~45 ms each, batches of 16), save 0.2 s | Live run, local Postgres, owner's laptop (AMD Ryzen AI 9 HX PRO 375, JDK 25), 31 Dec 2026. Re-measure on the 2-CPU ARM server |
| Upload reply, same PDF (milestone 3, background processing) | **0.5 s** to `202 QUEUED`; READY after ~15 s (read + split 1.5 s, embed 12.9 s for 268 passages, save 0.15 s); 18 progress events | Live run through the Angular dev-server proxy, 31 Dec 2026 |
| Crash recovery | Backend killed at 32/268 passages, restarted: job taken over when the 60 s lease ran out, READY 65 s after restart (attempt 2) | Same run |
| Retrieval, golden set (55 answerable questions) | Hybrid: hit@1 78%, hit@3 95%, **hit@6 98%**, MRR 0.86. Vector only: 76% / 93% / 98% / 0.84. Header removal off: hybrid hit@6 96%, MRR 0.83 | `RetrievalEvaluationIntegrationTest`, 31 Dec 2026; `docs/evaluation.md` |
| Answers, golden set (Gemini 3.5 Flash-Lite) | 53/55 answered, **52/55 cite an expected page**, 53/53 supported and relevant (self-judged), **10/10 unanswerable declined** | `AnswerEvaluationIntegrationTest`, 31 Dec 2026 |
| Time to answer shown (streaming path, 53 answered) | p50 **2.7 s**, p95 **5.3 s**; full answer arrives with the first text (Gemini thinks, then sends 2–7 pieces at once) | Same run |
| Backend memory | not measured yet | |

## Built so far (milestone 0)

- `backend/`: single Spring Boot 4.2.1 app (Java 25), base package `io.github.arfathabbas.docassist`, artifact `docassist-backend`. Spring AI BOM 2.1.1 imported (no AI starters yet). Port **8090** (`SERVER_PORT`), virtual threads on, `/actuator/health` test. JaCoCo report on `verify`; Mockito loaded as a Java agent. Maven wrapper (Maven 3.9.16), same as the trading repo.
- `frontend/`: Angular 22.3 (CLI 22.3.2), standalone, zoneless, SCSS, routing, no SSR, Vitest. Placeholder page. Dev-server proxy sends `/api` to 8090. Analytics off.
- `docker-compose.yml` + `scripts/dev-up.ps1` / `dev-down.ps1` / `podman-common.ps1` (containers `da-postgres`, `da-s3`, `da-keycloak`; volumes `da-*-data`):
  - Postgres `pgvector/pgvector:1.0.0-pg18` (Postgres 18.7, pgvector 1.0.0 available; the extension is created by Flyway in milestone 1) on **5433**, `docassist`/`docassist`.
  - SeaweedFS `chrislusf/seaweedfs:4.59` `mini -dir=/data`, S3 API on **8333**. Setting `AWS_ACCESS_KEY_ID`/`AWS_SECRET_ACCESS_KEY` (`docassist`/`docassist-secret`) turns authentication on (anonymous requests get 403; without a key SeaweedFS allows everything). Health check `GET /healthz`. ~100–170 MB RAM.
  - Keycloak `quay.io/keycloak/keycloak:26.8.4` `start-dev` on **8180**, admin `admin`/`admin`, heap capped at 512 MB (~600–825 MB RAM). Readiness via the management port 9000 (`/health/ready`) using bash `/dev/tcp`, since the image has no curl. Realm import comes in milestone 4.
  - Ports chosen so this project runs alongside trading-dashboard (Postgres 5432, apps 8080/8081). Overridable with `POSTGRES_PORT`, `S3_PORT`, `KEYCLOAK_PORT`.
- `.github/workflows/ci.yml`: backend `mvnw verify` (Temurin 25) + coverage artifact; frontend `npm ci`, tests, build (Node 24). Copied from the trading repo.
- Root `README.md`, `.gitignore`, `.gitattributes` (LF in repo, CRLF for `.cmd`/`.ps1`).

## About the owner

- Full-stack developer, 4+ years: Angular, Java, AWS. Job hunting for fintech and backend roles.
- Building 3 complex portfolio projects for the resume, one per GitHub repo, worked on in parallel in separate workspaces:
  1. `invoice-financing-platform`: Spring Boot trade-finance API (separate repo, `C:\Personal\Invoice-financing-platform`).
  2. **`ai-document-assistant`: this repo.** The owner's proof of GenAI skills: a real version of a hackathon proof-of-concept they built.
  3. `trading-dashboard`: Angular real-time dashboard + Spring Boot order matching engine (separate repo, `C:\Personal\Trading-Dashboard`).
- Every tool must solve a real problem in the project, so the owner can defend it in interviews.

## How to work with the owner

- Explain in plain, simple terms with everyday examples. Define technical terms on first use.
- Ask 1–2 questions at a time, as A/B/C options plus "D. Not sure, explain more", with a recommendation and the reason.
- Keep answers concise.

## What this project is

A full-stack app: users upload PDFs, ask questions, and get answers with **citations** to the exact source passages.

### Agreed scope

- **Upload and processing pipeline**: text extraction, chunking, embeddings, stored in **Postgres with pgvector**.
- **RAG API** in Spring Boot that calls an LLM on a **free tier** (not AWS Bedrock, which isn't free).
- **Streaming chat UI** in Angular (answers appear word by word).
- **Authentication** (self-hosted Keycloak, JWT) and **per-user document isolation** (a user can never see or retrieve another user's documents).
- **Async ingestion** so big uploads don't block the user.

## Decisions already made (apply to all 3 projects)

| # | Decision | Reason |
|---|---|---|
| 1 | Backend: **Java + Spring Boot** only (no Quarkus). Maven. Use the current LTS Java and the current stable Spring Boot | Matches job-ad keywords |
| 2 | Frontend: **Angular**, in its own `frontend/` folder with its own `package.json` and build | Separate deployable unit |
| 3 | **One repo** for this project: `backend/`, `frontend/`, `docker-compose.yml`, `docs/`, `README.md`. Public on GitHub (`github.com/arfath-abbas/AI-document-assistant`) | One link, one README, one `compose up` for recruiters |
| 4 | **Free tiers only** for running and hosting | Owner is job hunting |
| 5 | Local dev: Spring Boot and Angular run directly (`mvn spring-boot:run`, `ng serve`). **Podman** (already installed, free) runs only the helper services (Postgres + pgvector, Keycloak, a queue if needed), plus Testcontainers. Our own apps are containerised only for deployment | Helper services don't run well natively on Windows |
| 6 | Repo lives at `C:\Personal\AI-document-assistant` | Outside the work OneDrive folder |
| 7 | The shared server setup is decided in the **invoice-financing** workspace, not here | Avoids 3 workspaces designing it separately |

## Project decisions (chosen by Kiro at the owner's request, 31 Dec 2026; owner may override)

| # | Decision | Options considered | Reason |
|---|---|---|---|
| 8 | **Chat model (LLM):** Gemini API free tier, current **Flash-Lite** model, as the main provider. **Groq** (`gpt-oss-120b`, OpenAI-compatible API) as the **fallback** when Gemini returns "quota used up" (HTTP 429) or is down before the first word is sent. Model names live in config, not code | Gemini only; Groq only; both with fallback | Flash-Lite gives the most free requests (~500/day, measured); Groq adds ~100/day and is very fast. Running out of free quota is a real problem here, and the fallback is an interview talking point |
| 9 | **Embeddings:** open-source **`bge-small-en-v1.5`** (384 numbers per passage, English) run **inside the Spring Boot app** via ONNX Runtime (our own small embedder, not Spring AI's transformers module; see milestone 1 notes). Queries get the model's recommended search prefix | Gemini Embedding 2 (free, ~1,000 requests/day); Voyage AI (200M free tokens once, then paid); local model | No quota or cost for uploads, works offline and in CI, and passages are turned into numbers on our own server. Costs ~200–300 MB RAM. Changing the model later means re-processing all documents, so it's fixed early. Check that it runs on the arm64 image in milestone 1 |
| 10 | **Spring AI 2.1.x** (2.1.1 at time of writing; matches Spring Boot 4.2) for model calls: `ChatClient`, streaming, retries, the Gemini and OpenAI-compatible (Groq) clients, evaluators. Embeddings (ONNX Runtime) and PDF reading (PDFBox) are called directly, since Spring AI's versions didn't fit (milestone 1 notes). **Our own SQL** (`JdbcClient` + Flyway) for the passages table instead of Spring AI's `PgVectorStore` | Spring AI fully; plain HTTP calls to each API; Spring AI for models + own SQL for storage | Spring AI is a job-ad keyword and saves glue code. Own SQL gives us control of the table: owner column, row-level security, hybrid search (#13, #15) |
| 11 | **Vectors in self-hosted Postgres 18 + pgvector 1.0** (`pgvector/pgvector` image), one Postgres on the shared server with a separate database per project; Podman locally; Testcontainers in tests. HNSW index (a fast "nearest neighbour" index) | Neon free plan (1 GB, sleeps when idle, ships pgvector 0.8); self-hosted | Neon's pgvector 0.8 silently returns too few results when filtering by user unless tuned; 1.0 fixes this by default. No size cap or wake-up delay; the shared server runs Postgres anyway |
| 12 | **Ingestion queue: a jobs table in Postgres**, picked up by worker threads inside the same Spring Boot app with `SELECT … FOR UPDATE SKIP LOCKED` (each worker grabs a different job without waiting). Retries with back-off (max 3), and a lease time so a job left by a crashed worker is picked up again. 1–2 workers (embedding is CPU-heavy on a 2-CPU server). **Progress**: each document has a status (Uploaded → Reading → Embedding → Ready / Failed with a reason) and pages done / total, pushed to the browser over the same SSE mechanism as #15 | Kafka; Spring `@Async` (lost on restart); Postgres jobs table | Survives restarts, needs no extra service, easy to test. The other two projects already show Kafka; this shows a different, well-known pattern |
| 13 | **Original PDFs in object storage via the S3 API** (AWS SDK v2): **Oracle Object Storage** (Always Free 20 GB, S3-compatible) when hosted; **SeaweedFS** (S3-compatible, single container) locally and in Testcontainers. Postgres keeps only metadata and passages | Postgres `bytea`; server disk; Cloudflare R2; Oracle Object Storage; MinIO (archived in April 2026, no images) | Files survive a server rebuild; same S3 code everywhere; S3 is a job-ad keyword. The 20 GB is shared with the other projects, so per-user limits apply (#17) |
| 14 | **Reading and splitting PDFs:** Apache PDFBox, page by page. Passages of ~250 words (changed from 350 in milestone 1: ~330 tokens, safely under the model's 512-token limit) with ~15% overlap, split at paragraph/sentence boundaries and **never across a page break**, so each passage has one exact page number. Store page, position on the page and text. PDFs with no selectable text (scans) are rejected with a clear message (OCR is a stretch goal) | Fixed-size splits; page-aware paragraph splits; one passage per page | Exact page numbers make citations precise and the "open at page" feature simple |
| 15 | **Retrieval + citations:** **hybrid search** = pgvector similarity + Postgres full-text search, merged with Reciprocal Rank Fusion (a simple way to combine two ranked lists); top ~6 passages, always filtered by the user (and optionally by chosen documents). The prompt numbers the passages and asks the model to cite like `[2]`; the backend **drops citation numbers that weren't in the passages**. If nothing relevant is found, the app says so instead of guessing. Passages are treated as data in the prompt (a document may contain "ignore your instructions" text). UI: citation chips → side panel with the passage text and page → **open the PDF at that page with the passage highlighted** (pdf.js, Apache 2.0). Hybrid stays only if the quality measurements (#19) show it helps (milestone 5: it did, MRR 0.86 vs 0.84, exact-term hit@3 100% vs 94%; kept) | Vector-only search; hybrid | Full-text catches exact words that vectors miss (names, invoice numbers, codes). Checkable citations are the project's main feature |
| 16 | **Streaming answers: Server-Sent Events (SSE)** (a one-way stream from server to browser over normal HTTP). The browser uses `fetch` with a POST body and the JWT header (the built-in `EventSource` can't send headers). Events: `token`, `citations`, `done`, `error`. Spring MVC on virtual threads returning Spring AI's streamed `Flux`. Answers are shown as **sanitised Markdown** | SSE; WebSocket | Answers only flow one way, so SSE is the simpler fit; the trading project already shows WebSocket. Sanitising stops a malicious document from injecting HTML into the page |
| 17 | **Users and isolation:** **Keycloak** (one shared instance on the server, its own realm `docassist`), with self-sign-up (no email check) and **"Sign in with GitHub"**. Angular logs in with Authorization Code + PKCE (the standard secure login flow for browser apps); the backend is a Spring Security OAuth2 resource server checking the JWT. Isolation in **two layers**: every query filters by the user's id from the JWT, and **Postgres row-level security** (the database itself hides other users' rows) as a safety net. Object keys are prefixed by user id. Integration tests prove user B can't list, read, search or cite user A's documents. A **"Try with a sample PDF"** button for first-time visitors | Keycloak; own guest login (as in trading); Keycloak + GitHub login | Keycloak is already in the agreed scope and shared with invoice-financing, so its ~1–1.5 GB RAM is paid once. GitHub login keeps sign-up quick for recruiters. Two layers of isolation is a strong security story |
| 18 | **Limits** (numbers in config): PDF ≤ 20 MB and ≤ 300 pages; ≤ 10 documents per user; ≤ 30 questions per user per day and 1 question at a time; a **global daily cap** kept below the free LLM quotas, after which users see "Today's free demo quota is used up, try tomorrow" instead of errors. Accounts inactive for 30 days are deleted with their files and passages. Counters stored in Postgres | Per-user limits only; per-user + global caps | Keeps one heavy visitor from using up the free quotas or the shared 20 GB |
| 19 | **Measuring answer quality:** a golden set of 3 public-domain/openly licensed PDFs with ~50 questions, each with the expected page(s), plus ~10 questions the documents can't answer. **Retrieval** (hit rate @5 = right page in the top 5; MRR = how high it ranks) runs in **CI on every push** (local embeddings, so no quota) and fails the build below a set score. **Answers** (citations point to expected pages, refusals on unanswerable questions, faithfulness judged by an LLM via Spring AI evaluators) run on demand, because they use free quota. Also measure ingestion seconds per page, time to first word and total answer time (p50/p95). Results go in `docs/` and the README | Manual spot checks; automated golden set | Gives real numbers for the README and resume, and stops quality getting worse unnoticed |
| 20 | **Visual style: "reading room"**: warm paper-coloured light theme plus a "night reading" dark theme (follows the device, toggle remembered in the browser), own design tokens (CSS variables), Angular CDK for behaviour only (no Material look). Fonts (free): **Source Serif 4** for headings and answers, **IBM Plex Sans** for the interface, **IBM Plex Mono** for page references. Ink-blue accent; citations look like **highlighter marks** in the answer and in the PDF. Three panes: library (left), conversation (centre), source viewer (right, slides in); tabs on mobile. WCAG AA contrast in both themes | Dark terminal (already used by trading); clean SaaS template; reading room | Fits a document app, looks clearly different from the trading project and from generic templates |
| 21 | **Order of work: walking skeleton first**, then widen (see Milestones). CI from milestone 0 | Layer by layer; UI first with fake data; walking skeleton | Proves the whole pipeline early, same approach as the trading project |
| 22 | **Shape:** one Spring Boot app (`backend/`, modules as packages: documents, ingestion, retrieval, chat, users), with the ingestion workers and embedding model inside it. Angular: latest stable (22.x at time of writing), standalone, zoneless, Vitest; Playwright for end-to-end tests | One app; separate ingestion service | Two JVMs would cost more RAM on the shared server; the job table (#12) lets ingestion move to its own process later if needed |

## Quality bar (agreed)

- Unit tests, Testcontainers integration tests, end-to-end tests, 80%+ backend coverage (JaCoCo).
- OpenAPI docs, Docker/OCI images (arm64-compatible), GitHub Actions CI.
- README with an architecture diagram, a 2-minute demo video/GIF and measured numbers (e.g. ingestion time per page, answer latency, retrieval quality).
- A distinctive visual identity, not a generic template look.
- Resume line written only after it's built and measured, e.g. "Built a full-stack document Q&A app (Angular, Spring Boot, pgvector, [LLM provider]) with streaming answers and source citations."

## Free hosting facts (checked during planning; re-check before relying on them)

- LLM (checked 31 Dec 2026): Gemini free tier, measured by users at ~5 requests/min and 20/day on Flash, ~15/min and 500/day on Flash-Lite; Google no longer publishes the numbers (see the AI Studio rate-limit page per project). Gemini's free tier may use prompts to improve Google's products, so the README must say "don't upload sensitive documents". Groq free plan: `gpt-oss-120b`, `gpt-oss-20b`, `qwen3.8-27b`, about 100 requests/day and 200K tokens/day each (down from ~1,000/day; Llama models left the free tier in Aug 2026). Mistral no longer gives free API keys (Nov 2026).
- Embeddings: Gemini Embedding 2 is free (~1,000 requests/day); Voyage AI gives 200M tokens once; OpenAI has no free tier. We run our own (#9).
- Spring AI 2.0.x supports Spring Boot 4.0/4.1; **2.1.x is built on Spring Boot 4.2** (2.1.1 released 18 Dec 2026).
- Postgres: Neon free plan (supports pgvector, but ships 0.8.x), or self-hosted. pgvector **1.0** (8 Dec 2026) turns on iterative HNSW scans by default, fixing "filtered search returns too few rows"; needs Postgres 15+.
- Object storage: Oracle Always Free includes 20 GB object storage with an S3-compatible API. MinIO community edition is archived (no images since Oct 2025); local S3 alternatives: SeaweedFS, Garage, RustFS.
- Keycloak needs roughly 1–1.5 GB RAM per instance (Keycloak sizing guide ~1,250 MB), so share one instance across projects.
- Backends + Keycloak: one Oracle Cloud Always Free ARM server (2 CPU / 12 GB RAM since June 2026), **shared by all 3 projects**. Keep JVM memory lean and images arm64-compatible. Don't set up cloud hosting until asked.
- No managed Kafka on a free tier (Aiven's free Kafka is retired on 16 Jan 2027). If Kafka is needed, self-host it.
- Frontend: Cloudflare Pages / Netlify / GitHub Pages.
- AWS: new accounts get up to $200 in credits, and the free plan closes after 6 months, so use it only for short demos.
- Render free services sleep after 15 idle minutes, so they're not suitable.
- CI: GitHub Actions (free for public repos). Images: GitHub Container Registry.

## Local environment (checked)

- JDK 25 LTS (`JAVA_HOME` = `C:\Users\615046875\.jdks\ms-25.0.4.1`, not on PATH), Maven 3.9.16, Node 24.21, npm 11.19.
- Angular CLI is not installed globally (use `npx`).
- Podman at `%LOCALAPPDATA%\Programs\Podman` (not on PATH), WSL2 machine `podman-machine-default`.
- The laptop sits behind Zscaler, so network CLI tools may need the CA bundle. Maven: `MAVEN_OPTS` pointing at a truststore copy with the Zscaler root (`%TEMP%\cacerts-zscaler`). npm/npx: `NODE_EXTRA_CA_CERTS`.
- **Podman has no compose provider** on this laptop; use `scripts/dev-up.ps1`. Keep `docker-compose.yml` in step with it. In Windows PowerShell 5.1, don't put double quotes inside arguments passed to `podman` (5.1 doesn't escape them). PowerShell 7 isn't installed.
- The AWS CLI v2 is installed and works against SeaweedFS with `--endpoint-url http://localhost:8333`.
- Java HTTPS (model download, Gemini) behind Zscaler: set `JAVA_TOOL_OPTIONS=-Djavax.net.ssl.trustStore=%TEMP%\cacerts-zscaler -Djavax.net.ssl.trustStorePassword=changeit`; unlike `MAVEN_OPTS` it also reaches the forked test JVMs and the app. `-Djavax.net.ssl.trustStoreType=Windows-ROOT` hung, so don't use it.

## Milestones (Kiro's proposed order, #21)

0. Repo skeleton (`backend/`, `frontend/`, `docker-compose.yml`, `scripts/dev-up.ps1`/`dev-down.ps1` for Postgres+pgvector, SeaweedFS, Keycloak), GitHub Actions CI.
1. **Walking skeleton** (no login yet): upload one PDF → PDFBox → passages → local embeddings → pgvector → ask → plain (non-streamed) answer from Gemini with `[n]` citations and page numbers. Check the ONNX model runs on an arm64 image.
2. Streaming chat (SSE) and a basic Angular chat screen.
3. Async ingestion: Postgres job queue, retries, progress statuses in the UI, originals in S3-compatible storage.
4. Login and isolation: Keycloak realm, GitHub login, Angular PKCE, resource server, row-level security, isolation integration tests.
5. Retrieval quality: golden set, evaluation harness, CI retrieval gate, hybrid search (kept only if it measures better).
6. UI: reading-room design, citation side panel, PDF viewer with highlighted passage, themes, sample-PDF button.
7. Limits and resilience: per-user and global caps, Groq fallback, friendly quota messages, inactive-account cleanup.
8. Quality: Playwright e2e, 80%+ JaCoCo, OpenAPI, accessibility pass, Lighthouse, measured numbers.
9. Deploy (arm64 images on GHCR, frontend on Cloudflare Pages, backend on the shared Oracle server once it exists), README with diagram, demo GIF, resume line.

Stretch goals: OCR for scanned PDFs, follow-up questions that use earlier turns of the conversation.

## Needs agreeing with the invoice-financing workspace (shared server owner)

- The shared Postgres must use an image with **pgvector 1.0** (e.g. `pgvector/pgvector:pg18`), one database per project.
- This project's migration creates the role `docassist_app` (needs CREATEROLE, or an admin creates it once) and uses row-level security.
- One shared **Keycloak** with a realm per project; this project's realm is `keycloak/docassist-realm.json` (hosted redirect URIs to add).
- The 20 GB Oracle Object Storage is shared (invoice-financing also stores files): agree a split.

## Open decisions (left for later design steps)

- Exact numbers for limits (#18). (The CI retrieval threshold and the golden-set PDFs were settled in milestone 5.)
- Whether answers keep a conversation history (stretch goal) and how long chats are stored.
