-- Milestone 5: keyword search next to vector search (hybrid). Postgres full-text search
-- turns each passage into its words' stems ("deposits" -> "deposit"), without common words
-- like "the"; a GIN index makes looking up passages by those words fast.
ALTER TABLE passages
    ADD COLUMN content_tsv tsvector GENERATED ALWAYS AS (to_tsvector('english', content)) STORED;

CREATE INDEX passages_content_tsv_idx ON passages USING gin (content_tsv);
