package io.github.arfathabbas.docassist.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.ingestion.IngestionService;
import io.github.arfathabbas.docassist.storage.FileStorage;
import io.github.arfathabbas.docassist.storage.StorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** Users who stop using the demo have their data deleted after a while; active users keep theirs. */
@IntegrationTestConfig
class InactiveUsersIntegrationTest {

    private static final String GONE = "90000000-0000-4000-8000-000000000001";
    private static final String RECENT = "90000000-0000-4000-8000-000000000002";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private IngestionService ingestion;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private FileStorage storage;

    @Autowired
    private InactiveUsers inactiveUsers;

    @Autowired
    private UserActivity activity;

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE documents, user_activity, question_usage CASCADE").update();
        activity.forget(IntegrationTestConfig.USER);
    }

    @Test
    void notesWhenEachUserLastUsedTheApi() {
        assertThat(mvc.get().uri("/api/documents")).hasStatusOk();

        Long secondsAgo = jdbc.sql("SELECT extract(epoch FROM now() - last_seen_at)::bigint FROM user_activity"
                        + " WHERE owner_id = :owner")
                .param("owner", IntegrationTestConfig.USER).query(Long.class).single();
        assertThat(secondsAgo).isBetween(-5L, 60L);
    }

    @Test
    void deletesTheDataOfUsersGoneLongerThanTheLimit() {
        UUID goneDocument = ingestion.submit(GONE, "old.pdf", TestPdfs.withPages("Old text.")).id();
        UUID recentDocument = ingestion.submit(RECENT, "new.pdf", TestPdfs.withPages("New text.")).id();
        queue.drain();
        String goneKey = storageKey(goneDocument);
        lastSeen(GONE, "40 days");
        lastSeen(RECENT, "5 days");
        jdbc.sql("INSERT INTO question_usage (day, owner_id, questions) VALUES (:day, :owner, 3)")
                .param("day", LocalDate.now(ZoneOffset.UTC)).param("owner", GONE).update();

        assertThat(inactiveUsers.removeInactive()).isEqualTo(1);

        assertThat(count("SELECT count(*) FROM documents WHERE owner_id = '" + GONE + "'")).isZero();
        assertThat(count("SELECT count(*) FROM passages WHERE owner_id = '" + GONE + "'")).isZero();
        assertThat(count("SELECT count(*) FROM question_usage WHERE owner_id = '" + GONE + "'")).isZero();
        assertThat(count("SELECT count(*) FROM user_activity WHERE owner_id = '" + GONE + "'")).isZero();
        assertThatThrownBy(() -> storage.get(goneKey)).isInstanceOf(StorageException.class);

        assertThat(count("SELECT count(*) FROM documents WHERE id = '" + recentDocument + "'")).isEqualTo(1);
        assertThat(inactiveUsers.removeInactive()).as("nothing left to do").isZero();
    }

    @Test
    void forgetsOldDailyCountsButKeepsTodays() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        lastSeen(RECENT, "1 hour");
        for (LocalDate day : new LocalDate[] {today.minusDays(5), today.minusDays(1), today}) {
            jdbc.sql("INSERT INTO question_usage (day, owner_id, questions) VALUES (:day, :owner, 1)")
                    .param("day", day).param("owner", RECENT).update();
        }

        inactiveUsers.removeInactive();

        assertThat(count("SELECT count(*) FROM question_usage")).isEqualTo(2);
    }

    private void lastSeen(String owner, String ago) {
        jdbc.sql("INSERT INTO user_activity (owner_id, last_seen_at) VALUES (:owner, now() - CAST(:ago AS interval))"
                        + " ON CONFLICT (owner_id) DO UPDATE SET last_seen_at = EXCLUDED.last_seen_at")
                .param("owner", owner).param("ago", ago).update();
    }

    private String storageKey(UUID id) {
        return jdbc.sql("SELECT storage_key FROM documents WHERE id = :id").param("id", id).query(String.class).single();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
