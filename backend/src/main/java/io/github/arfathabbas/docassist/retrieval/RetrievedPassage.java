package io.github.arfathabbas.docassist.retrieval;

import java.util.UUID;

/**
 * A passage found for a question.
 *
 * @param similarity cosine similarity to the question, from -1 to 1 (higher is closer)
 */
public record RetrievedPassage(
        long passageId,
        UUID documentId,
        String filename,
        int page,
        String text,
        double similarity) {
}
