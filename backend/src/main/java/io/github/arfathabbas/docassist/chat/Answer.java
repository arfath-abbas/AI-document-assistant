package io.github.arfathabbas.docassist.chat;

import java.util.List;
import java.util.UUID;

/**
 * The reply to a question.
 *
 * @param found     false when the documents don't contain the answer
 * @param answer    the answer text, with {@code [n]} markers that match {@code citations}
 * @param citations the passages the answer cites, in order of first use
 */
public record Answer(boolean found, String answer, List<Citation> citations) {

    /** A cited passage; {@code number} is the marker used in the answer text. */
    public record Citation(int number, UUID documentId, String filename, int page, String text) {
    }

    static Answer notFound() {
        return new Answer(false, "I couldn't find the answer to that in your documents.", List.of());
    }
}
