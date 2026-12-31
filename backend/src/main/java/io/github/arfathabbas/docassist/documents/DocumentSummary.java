package io.github.arfathabbas.docassist.documents;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * A stored document as shown to the user.
 *
 * @param ownerId       the user it belongs to; never sent to the browser
 * @param progressDone  passages embedded so far (while {@code EMBEDDING})
 * @param progressTotal passages to embed (while {@code EMBEDDING})
 * @param error         why it {@code FAILED}; written for the user
 * @param updatedAt     changes on every status or progress change, so clients can ignore
 *                      updates older than what they already have
 */
public record DocumentSummary(
        UUID id,
        @JsonIgnore String ownerId,
        String filename,
        long sizeBytes,
        int pageCount,
        int passageCount,
        DocumentStatus status,
        int progressDone,
        int progressTotal,
        String error,
        Instant createdAt,
        Instant updatedAt) {
}
