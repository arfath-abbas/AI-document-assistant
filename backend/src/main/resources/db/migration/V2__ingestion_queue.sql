-- Milestone 3: uploads are processed in the background, so documents get a status and
-- progress, and a jobs table works as the queue.

ALTER TABLE documents
    ADD COLUMN status         text        NOT NULL DEFAULT 'READY',
    ADD COLUMN progress_done  integer     NOT NULL DEFAULT 0,
    ADD COLUMN progress_total integer     NOT NULL DEFAULT 0,
    ADD COLUMN error          text,
    -- Where the original PDF is kept in object storage (null for documents from before this)
    ADD COLUMN storage_key    text,
    ADD COLUMN updated_at     timestamptz NOT NULL DEFAULT now(),
    ADD CONSTRAINT documents_status_check
        CHECK (status IN ('QUEUED', 'READING', 'EMBEDDING', 'READY', 'FAILED'));

-- Documents from milestones 1-2 were processed during upload, so they are READY.
ALTER TABLE documents ALTER COLUMN status DROP DEFAULT;

-- One row per document waiting for or being processed; deleted when it finishes (the
-- document's status keeps the outcome). Workers take rows with SELECT ... FOR UPDATE SKIP
-- LOCKED, so two workers never take the same job.
CREATE TABLE ingestion_jobs (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id  uuid        NOT NULL UNIQUE REFERENCES documents (id) ON DELETE CASCADE,
    status       text        NOT NULL CHECK (status IN ('QUEUED', 'RUNNING')),
    attempts     integer     NOT NULL DEFAULT 0,
    -- QUEUED jobs wait until then (used to back off between retries)
    run_after    timestamptz NOT NULL DEFAULT now(),
    -- RUNNING jobs belong to a worker until then; the worker extends it while it works.
    -- If the worker dies, the job becomes available again once this has passed.
    locked_until timestamptz,
    -- Changes on every claim, so a worker that lost its job can't finish it later
    claim_token  uuid,
    last_error   text,
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX ingestion_jobs_runnable_idx ON ingestion_jobs (run_after) WHERE status = 'QUEUED';
