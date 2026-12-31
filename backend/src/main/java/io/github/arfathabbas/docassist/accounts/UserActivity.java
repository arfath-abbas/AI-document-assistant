package io.github.arfathabbas.docassist.accounts;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Remembers when each user last used the app (Flyway V5 {@code user_activity}). Written at
 * most once an hour per user, so ordinary requests don't each cost a database write.
 */
@Service
public class UserActivity {

    static final Duration WRITE_EVERY = Duration.ofHours(1);

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Map<String, Instant> lastWritten = new ConcurrentHashMap<>();

    public UserActivity(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void seen(String ownerId) {
        Instant now = clock.instant();
        Instant previous = lastWritten.get(ownerId);
        if (previous != null && Duration.between(previous, now).compareTo(WRITE_EVERY) < 0) {
            return;
        }
        if (lastWritten.size() > 10_000) {
            lastWritten.clear(); // only an optimisation; at worst a few extra writes
        }
        lastWritten.put(ownerId, now);
        jdbc.sql("""
                        INSERT INTO user_activity (owner_id, last_seen_at) VALUES (:ownerId, :now)
                        ON CONFLICT (owner_id) DO UPDATE SET last_seen_at = EXCLUDED.last_seen_at""")
                .param("ownerId", ownerId)
                .param("now", java.sql.Timestamp.from(now))
                .update();
    }

    /** Forgets what was written, so the next request writes again (after a clean-up removed the user). */
    void forget(String ownerId) {
        lastWritten.remove(ownerId);
    }
}
