package io.github.arfathabbas.docassist.documents;

import java.time.Instant;
import java.util.UUID;

/** A stored document as shown to the user. */
public record DocumentSummary(
        UUID id,
        String filename,
        long sizeBytes,
        int pageCount,
        int passageCount,
        Instant createdAt) {
}
