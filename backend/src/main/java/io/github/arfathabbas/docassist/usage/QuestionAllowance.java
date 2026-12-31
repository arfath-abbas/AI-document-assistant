package io.github.arfathabbas.docassist.usage;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.arfathabbas.docassist.usage.LimitExceededException.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Decides whether a user may ask a question now, and counts it: one question at a time per
 * user, at most so many per user per day, and at most so many per day for everyone together
 * (days in UTC). Only questions that reach the chat model count; one that couldn't be
 * answered is given back.
 *
 * <p>"One at a time" is tracked in memory, which is fine for the single app instance this
 * runs as; the daily counts are in Postgres.
 */
@Service
public class QuestionAllowance {

    private final UsageStore store;
    private final LimitProperties limits;
    private final TransactionTemplate transaction;
    private final Clock clock;
    /** Users waiting for an answer, and since when. */
    private final Map<String, Instant> answering = new ConcurrentHashMap<>();

    public QuestionAllowance(UsageStore store, LimitProperties limits, TransactionTemplate transaction, Clock clock) {
        this.store = store;
        this.limits = limits;
        this.transaction = transaction;
        this.clock = clock;
    }

    /**
     * Takes one question from the user's allowance. Call {@link Ticket#finish()} when the
     * answer is complete, or {@link Ticket#refund()} if it failed.
     *
     * @throws LimitExceededException if a limit is reached (nothing is counted then)
     */
    public Ticket begin(String ownerId) {
        Instant now = clock.instant();
        Instant previous = answering.putIfAbsent(ownerId, now);
        if (previous != null) {
            if (Duration.between(previous, now).compareTo(limits.answerTimeout()) < 0
                    || !answering.replace(ownerId, previous, now)) {
                throw new LimitExceededException(Limit.ONE_QUESTION_AT_A_TIME,
                        "You're already waiting for an answer. Let it finish, or stop it, before asking again.",
                        Duration.ofSeconds(5));
            }
        }
        LocalDate day = today();
        try {
            transaction.executeWithoutResult(status -> {
                if (!store.countForUser(ownerId, day, limits.questionsPerUserPerDay())) {
                    throw new LimitExceededException(Limit.QUESTIONS_PER_USER,
                            "You've asked %d questions today, the most for one person on this free demo. You can ask again after midnight UTC (%s)."
                                    .formatted(limits.questionsPerUserPerDay(), untilTomorrowText()),
                            untilTomorrow());
                }
                if (!store.countForEveryone(day, limits.questionsPerDay())) {
                    throw new LimitExceededException(Limit.QUESTIONS_PER_DAY,
                            "Today's free demo quota is used up for everyone. Please try again tomorrow; it resets at midnight UTC (%s)."
                                    .formatted(untilTomorrowText()),
                            untilTomorrow());
                }
            });
        } catch (RuntimeException e) {
            answering.remove(ownerId, now);
            throw e;
        }
        return new Ticket(ownerId, day, now);
    }

    /** How many questions the user has asked today. */
    public int askedToday(String ownerId) {
        return store.questionsAsked(ownerId, today());
    }

    /** Whether everyone together has used up today's questions. */
    public boolean usedUpForEveryone() {
        return store.questionsAskedByEveryone(today()) >= limits.questionsPerDay();
    }

    public Instant nextReset() {
        return today().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    private Duration untilTomorrow() {
        return Duration.between(clock.instant(), nextReset());
    }

    private String untilTomorrowText() {
        long minutes = Math.max(1, untilTomorrow().toMinutes());
        return minutes < 60 ? "in about %d minutes".formatted(minutes)
                : "in about %d hours".formatted(Math.round(minutes / 60.0));
    }

    /** One counted question. Both methods may be called more than once; only the first counts. */
    public final class Ticket {

        private final String ownerId;
        private final LocalDate day;
        private final Instant started;
        private final AtomicBoolean finished = new AtomicBoolean();
        private final AtomicBoolean refunded = new AtomicBoolean();

        private Ticket(String ownerId, LocalDate day, Instant started) {
            this.ownerId = ownerId;
            this.day = day;
            this.started = started;
        }

        /** The answer is complete (or was stopped): the user may ask the next question. */
        public void finish() {
            if (finished.compareAndSet(false, true)) {
                answering.remove(ownerId, started);
            }
        }

        /** The question couldn't be answered: give it back, then {@link #finish()}. */
        public void refund() {
            if (refunded.compareAndSet(false, true)) {
                store.uncount(ownerId, day);
            }
            finish();
        }
    }
}
