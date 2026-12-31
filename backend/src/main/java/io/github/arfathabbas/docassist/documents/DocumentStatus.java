package io.github.arfathabbas.docassist.documents;

/** Where a document is on its way from upload to searchable. */
public enum DocumentStatus {
    /** Uploaded; waiting for a worker. Also while waiting to retry after a temporary error. */
    QUEUED,
    /** A worker is reading the PDF's text. */
    READING,
    /** A worker is embedding the passages ({@code progressDone} of {@code progressTotal}). */
    EMBEDDING,
    /** Searchable. */
    READY,
    /** Couldn't be processed; {@code error} says why. */
    FAILED;

    public boolean finished() {
        return this == READY || this == FAILED;
    }
}
