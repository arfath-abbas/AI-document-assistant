package io.github.arfathabbas.docassist.usage;

import java.time.LocalDate;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Daily question counts, per user and for everyone together (Flyway V5). */
@Repository
public class UsageStore {

    private final JdbcClient jdbc;

    public UsageStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Adds one to the user's count for the day if it's below {@code limit}, in one statement,
     * so two requests at once can't both take the last question.
     *
     * @return false if the user was already at the limit (nothing changed)
     */
    boolean countForUser(String ownerId, LocalDate day, int limit) {
        return jdbc.sql("""
                        INSERT INTO question_usage AS u (day, owner_id, questions) VALUES (:day, :ownerId, 1)
                        ON CONFLICT (day, owner_id) DO UPDATE SET questions = u.questions + 1
                        WHERE u.questions < :limit
                        RETURNING questions""")
                .param("day", day)
                .param("ownerId", ownerId)
                .param("limit", limit)
                .query(Integer.class)
                .optional()
                .filter(count -> count <= limit)
                .isPresent();
    }

    /** Like {@link #countForUser}, for everyone's total. */
    boolean countForEveryone(LocalDate day, int limit) {
        return jdbc.sql("""
                        INSERT INTO daily_usage AS u (day, questions) VALUES (:day, 1)
                        ON CONFLICT (day) DO UPDATE SET questions = u.questions + 1
                        WHERE u.questions < :limit
                        RETURNING questions""")
                .param("day", day)
                .param("limit", limit)
                .query(Integer.class)
                .optional()
                .filter(count -> count <= limit)
                .isPresent();
    }

    /** Gives a question back (it couldn't be answered). */
    void uncount(String ownerId, LocalDate day) {
        jdbc.sql("UPDATE question_usage SET questions = questions - 1"
                        + " WHERE day = :day AND owner_id = :ownerId AND questions > 0")
                .param("day", day)
                .param("ownerId", ownerId)
                .update();
        jdbc.sql("UPDATE daily_usage SET questions = questions - 1 WHERE day = :day AND questions > 0")
                .param("day", day)
                .update();
    }

    public int questionsAsked(String ownerId, LocalDate day) {
        return jdbc.sql("SELECT questions FROM question_usage WHERE day = :day AND owner_id = :ownerId")
                .param("day", day)
                .param("ownerId", ownerId)
                .query(Integer.class)
                .optional()
                .orElse(0);
    }

    public int questionsAskedByEveryone(LocalDate day) {
        return jdbc.sql("SELECT questions FROM daily_usage WHERE day = :day")
                .param("day", day)
                .query(Integer.class)
                .optional()
                .orElse(0);
    }

    /** Forgets per-user counts from before {@code day} (they're only needed for today). */
    public int forgetUserCountsBefore(LocalDate day) {
        return jdbc.sql("DELETE FROM question_usage WHERE day < :day").param("day", day).update();
    }

    public void forgetUser(String ownerId) {
        jdbc.sql("DELETE FROM question_usage WHERE owner_id = :ownerId").param("ownerId", ownerId).update();
    }
}
