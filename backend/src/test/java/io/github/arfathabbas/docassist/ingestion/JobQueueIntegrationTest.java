package io.github.arfathabbas.docassist.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.ingestion.JobQueue.Job;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The Postgres job queue's guarantees, checked against a real database. */
@IntegrationTestConfig
class JobQueueIntegrationTest {

    private static final Duration LEASE = Duration.ofMinutes(1);
    private static final String OWNER = "queue-test-user";

    @Autowired
    private JobQueue queue;

    @Autowired
    private DocumentStore documents;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
    }

    private UUID queuedDocument() {
        UUID id = UUID.randomUUID();
        documents.createQueued(OWNER, id, "doc.pdf", 100, 1, "documents/" + id + ".pdf");
        queue.enqueue(id);
        return id;
    }

    @Test
    void workersClaimingAtTheSameTimeNeverGetTheSameJob() throws Exception {
        for (int i = 0; i < 8; i++) {
            queuedDocument();
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Optional<Job>>> claims = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                claims.add(() -> queue.claim(LEASE));
            }
            List<Job> claimed = new ArrayList<>();
            for (Future<Optional<Job>> result : pool.invokeAll(claims)) {
                result.get().ifPresent(claimed::add);
            }

            Set<Long> ids = claimed.stream().map(Job::id).collect(Collectors.toSet());
            assertThat(ids).hasSize(claimed.size());
            assertThat(claimed).hasSize(8);
            assertThat(queue.claim(LEASE)).isEmpty();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anotherWorkerTakesOverWhenTheLeaseRunsOutAndTheOldOneCanNoLongerFinish() {
        UUID document = queuedDocument();
        Job first = queue.claim(LEASE).orElseThrow();
        assertThat(queue.claim(LEASE)).as("leased jobs are not handed out again").isEmpty();

        expireLeases();
        Job second = queue.claim(LEASE).orElseThrow();

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.documentId()).isEqualTo(document);
        assertThat(second.attempt()).isEqualTo(2);
        assertThat(second.token()).isNotEqualTo(first.token());
        assertThat(queue.renew(first, LEASE)).isFalse();
        assertThat(queue.complete(first)).isFalse();
        assertThat(queue.retryLater(first, Duration.ZERO, "late")).isFalse();
        assertThat(queue.renew(second, LEASE)).isTrue();
        assertThat(queue.complete(second)).isTrue();
        assertThat(queue.claim(LEASE)).isEmpty();
    }

    @Test
    void renewingKeepsTheJob() {
        queuedDocument();
        Job job = queue.claim(Duration.ofSeconds(1)).orElseThrow();

        assertThat(queue.renew(job, LEASE)).isTrue();
        jdbc.sql("UPDATE ingestion_jobs SET locked_until = locked_until - interval '30 seconds'").update();

        assertThat(queue.claim(LEASE)).isEmpty();
    }

    @Test
    void aRetriedJobWaitsForItsDelay() {
        queuedDocument();
        Job job = queue.claim(LEASE).orElseThrow();

        assertThat(queue.retryLater(job, Duration.ofMinutes(5), "storage down")).isTrue();
        assertThat(queue.claim(LEASE)).isEmpty();

        jdbc.sql("UPDATE ingestion_jobs SET run_after = now() - interval '1 second'").update();
        Job again = queue.claim(LEASE).orElseThrow();
        assertThat(again.attempt()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT last_error FROM ingestion_jobs").query(String.class).single())
                .isEqualTo("storage down");
    }

    @Test
    void handsOutTheOldestJobFirst() {
        UUID first = queuedDocument();
        UUID second = queuedDocument();

        assertThat(queue.claim(LEASE).orElseThrow().documentId()).isEqualTo(first);
        assertThat(queue.claim(LEASE).orElseThrow().documentId()).isEqualTo(second);
    }

    @Test
    void deletingTheDocumentRemovesItsJob() {
        UUID document = queuedDocument();

        documents.delete(OWNER, document);

        assertThat(queue.claim(LEASE)).isEmpty();
    }

    private void expireLeases() {
        jdbc.sql("UPDATE ingestion_jobs SET locked_until = now() - interval '1 second' WHERE status = 'RUNNING'")
                .update();
    }
}
