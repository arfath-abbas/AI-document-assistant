-- pgvector adds the vector column type and the HNSW index used for similarity search.
-- Creating it needs a superuser; on a shared server the database admin may need to run this.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE documents (
    id            uuid        PRIMARY KEY DEFAULT uuidv7(),
    filename      text        NOT NULL,
    size_bytes    bigint      NOT NULL,
    page_count    integer     NOT NULL,
    passage_count integer     NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);

-- One row per passage: a piece of one page's text plus its embedding
-- (384 numbers from bge-small-en-v1.5, normalised to length 1).
CREATE TABLE passages (
    id          bigint  GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id uuid    NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    ordinal     integer NOT NULL,
    page        integer NOT NULL,
    content     text    NOT NULL,
    embedding   vector(384) NOT NULL,
    UNIQUE (document_id, ordinal)
);

-- Approximate nearest-neighbour index for cosine distance (the <=> operator).
CREATE INDEX passages_embedding_idx ON passages USING hnsw (embedding vector_cosine_ops);
