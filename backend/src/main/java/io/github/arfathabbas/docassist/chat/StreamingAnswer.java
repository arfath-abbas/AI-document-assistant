package io.github.arfathabbas.docassist.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Turns the model's reply pieces into {@link AnswerEvent}s for one answer.
 *
 * <p>The start of the reply is held back until it's clear it isn't {@code NOT_FOUND}, so the
 * user never sees that code word flash up. After that, pieces pass through a
 * {@link CitationStreamFilter}. At the end, the full reply is checked once more with
 * {@link CitationParser} to build the final answer and its citations.
 *
 * <p>Not thread-safe: one instance per answer.
 */
final class StreamingAnswer {

    private enum Phase { DECIDING, STREAMING, NOT_FOUND }

    private final Function<String, Answer> finalAnswer;
    private final CitationStreamFilter filter;
    private final StringBuilder reply = new StringBuilder();
    private Phase phase = Phase.DECIDING;

    /**
     * @param finalAnswer builds the final answer from the complete reply text
     */
    StreamingAnswer(int passageCount, Function<String, Answer> finalAnswer) {
        this.finalAnswer = finalAnswer;
        this.filter = new CitationStreamFilter(passageCount);
    }

    List<AnswerEvent> accept(String piece) {
        if (piece == null || piece.isEmpty()) {
            return List.of();
        }
        reply.append(piece);
        return switch (phase) {
            case NOT_FOUND -> List.of();
            case STREAMING -> token(filter.push(piece));
            case DECIDING -> decide();
        };
    }

    List<AnswerEvent> finish() {
        List<AnswerEvent> events = new ArrayList<>();
        if (phase == Phase.DECIDING) {
            String start = reply.toString().strip();
            phase = start.isEmpty() || start.startsWith(AnswerService.NOT_FOUND) ? Phase.NOT_FOUND : Phase.STREAMING;
            if (phase == Phase.STREAMING) {
                events.addAll(token(filter.push(reply.toString())));
            }
        }
        if (phase == Phase.NOT_FOUND) {
            return List.of(new AnswerEvent.Done(Answer.notFound()));
        }
        events.addAll(token(filter.flush()));
        events.add(new AnswerEvent.Done(finalAnswer.apply(reply.toString())));
        return events;
    }

    private List<AnswerEvent> decide() {
        String start = reply.toString().stripLeading();
        if (start.startsWith(AnswerService.NOT_FOUND)) {
            phase = Phase.NOT_FOUND;
            return List.of();
        }
        if (AnswerService.NOT_FOUND.startsWith(start)) {
            return List.of(); // could still become NOT_FOUND: keep waiting
        }
        phase = Phase.STREAMING;
        return token(filter.push(reply.toString()));
    }

    private static List<AnswerEvent> token(String text) {
        return text.isEmpty() ? List.of() : List.of(new AnswerEvent.Token(text));
    }
}
