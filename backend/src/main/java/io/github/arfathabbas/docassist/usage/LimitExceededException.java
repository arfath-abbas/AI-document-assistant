package io.github.arfathabbas.docassist.usage;

import java.time.Duration;
import java.util.Optional;

/** A free-demo limit was reached. The message is written for the user. */
public class LimitExceededException extends RuntimeException {

    /** Which limit; sent to the client as {@code limit} in the problem details. */
    public enum Limit {
        DOCUMENTS,
        QUESTIONS_PER_USER,
        QUESTIONS_PER_DAY,
        ONE_QUESTION_AT_A_TIME
    }

    private final Limit limit;
    private final Duration retryAfter;

    public LimitExceededException(Limit limit, String message, Duration retryAfter) {
        super(message);
        this.limit = limit;
        this.retryAfter = retryAfter;
    }

    public Limit limit() {
        return limit;
    }

    /** When trying again makes sense; empty if only the user can fix it (e.g. remove a document). */
    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
