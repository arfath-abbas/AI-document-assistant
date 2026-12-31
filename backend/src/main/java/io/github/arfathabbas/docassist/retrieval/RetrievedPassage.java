package io.github.arfathabbas.docassist.retrieval;

import java.util.UUID;

/**
 * A passage found for a question.
 *
 * @param score higher is a better match; only comparable within one search (cosine
 *              similarity in vector mode, the fused rank score in hybrid mode)
 */
public record RetrievedPassage(
        long passageId,
        UUID documentId,
        String filename,
        int page,
        String text,
        double score) {
}
