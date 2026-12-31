package io.github.arfathabbas.docassist.accounts;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.Set;

import io.github.arfathabbas.docassist.documents.DocumentService;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import io.github.arfathabbas.docassist.usage.UsageStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Deletes everything a user stored (documents, passages, files, counts) once they haven't
 * used the app for {@code docassist.cleanup.inactive-after}. Their Keycloak account stays,
 * so they can sign in again and start afresh.
 */
@Service
public class InactiveUsers {

    private static final Logger log = LoggerFactory.getLogger(InactiveUsers.class);

    private final JdbcClient jdbc;
    private final DocumentStore documents;
    private final DocumentService documentService;
    private final UsageStore usage;
    private final UserActivity activity;
    private final CleanupProperties properties;
    private final Clock clock;

    public InactiveUsers(JdbcClient jdbc, DocumentStore documents, DocumentService documentService, UsageStore usage,
            UserActivity activity, CleanupProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.documents = documents;
        this.documentService = documentService;
        this.usage = usage;
        this.activity = activity;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return how many users' data was deleted */
    public int removeInactive() {
        Instant cutoff = clock.instant().minus(properties.inactiveAfter());
        Set<String> owners = new LinkedHashSet<>(jdbc.sql("SELECT owner_id FROM user_activity WHERE last_seen_at < :cutoff")
                .param("cutoff", Timestamp.from(cutoff))
                .query(String.class)
                .list());
        // Documents with no recorded activity at all (none should exist after V5): go by their age
        owners.addAll(jdbc.sql("""
                        SELECT DISTINCT d.owner_id FROM documents d
                        WHERE d.created_at < :cutoff
                          AND NOT EXISTS (SELECT 1 FROM user_activity a WHERE a.owner_id = d.owner_id)""")
                .param("cutoff", Timestamp.from(cutoff))
                .query(String.class)
                .list());
        int removed = 0;
        for (String owner : owners) {
            if (stillInactive(owner, cutoff)) {
                remove(owner, cutoff);
                removed++;
            }
        }
        // Per-user counts are only needed for today
        int forgotten = usage.forgetUserCountsBefore(LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(1));
        if (removed > 0 || forgotten > 0) {
            log.info("Clean-up: removed the data of {} inactive users, {} old question counts", removed, forgotten);
        }
        return removed;
    }

    /** Checked again just before deleting, in case they came back meanwhile. */
    private boolean stillInactive(String owner, Instant cutoff) {
        return jdbc.sql("SELECT last_seen_at FROM user_activity WHERE owner_id = :owner")
                .param("owner", owner)
                .query(Timestamp.class)
                .optional()
                .map(seen -> seen.toInstant().isBefore(cutoff))
                .orElse(true);
    }

    private void remove(String owner, Instant cutoff) {
        int count = 0;
        for (DocumentSummary document : documents.list(owner)) {
            if (documentService.delete(owner, document.id())) {
                count++;
            }
        }
        usage.forgetUser(owner);
        jdbc.sql("DELETE FROM user_activity WHERE owner_id = :owner AND last_seen_at < :cutoff")
                .param("owner", owner)
                .param("cutoff", Timestamp.from(cutoff))
                .update();
        activity.forget(owner);
        log.info("Removed {} documents of user {}, inactive since before {}", count, owner, cutoff);
    }
}
