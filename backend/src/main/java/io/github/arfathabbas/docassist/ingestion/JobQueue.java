package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The ingestion queue: a Postgres table. Each upload adds a row; workers claim rows with
 * {@code FOR UPDATE SKIP LOCKED}, which makes Postgres hand each row to only one worker and
 * lets the others skip it without waiting.
 *
 * <p>A claimed job carries a lease ({@code locked_until}) and a fresh claim token. The worker
 * renews the lease while it works. If the worker dies, the lease runs out and another worker
 * takes the job over; the token then no longer matches, so the old worker (if it was only
 * slow) can't finish or fail a job it no longer owns.
 */
@Repository
public class JobQueue {

    private final JdbcClient jdbc;

    public JobQueue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A claimed job. {@code attempt} counts this try, starting at 1. */
    public record Job(long id, UUID documentId, int attempt, UUID token) {
    }

    /** Call inside the transaction that creates the document, so neither exists without the other. */
    public void enqueue(UUID documentId) {
        jdbc.sql("INSERT INTO ingestion_jobs (document_id, status) VALUES (:documentId, 'QUEUED')")
                .param("documentId", documentId)
                .update();
    }

    /**
     * Claims the oldest runnable job: a queued one whose retry wait is over, or a running one
     * whose worker's lease ran out (that worker crashed or hung).
     */
    public Optional<Job> claim(Duration lease) {
        return jdbc.sql("""
                UPDATE ingestion_jobs j
                SET status = 'RUNNING', attempts = j.attempts + 1, claim_token = gen_random_uuid(),
                    locked_until = clock_timestamp() + make_interval(secs => :leaseSeconds)
                WHERE j.id = (
                    SELECT id FROM ingestion_jobs
                    WHERE (status = 'QUEUED' AND run_after <= clock_timestamp())
                       OR (status = 'RUNNING' AND locked_until < clock_timestamp())
                    ORDER BY created_at
                    LIMIT 1
                    FOR UPDATE SKIP LOCKED)
                RETURNING j.id, j.document_id, j.attempts, j.claim_token
                """)
                .param("leaseSeconds", lease.toMillis() / 1000.0)
                .query((rs, row) -> new Job(rs.getLong("id"), rs.getObject("document_id", UUID.class),
                        rs.getInt("attempts"), rs.getObject("claim_token", UUID.class)))
                .optional();
    }

    /** Extends the lease. Returns false if the job is no longer this worker's. */
    public boolean renew(Job job, Duration lease) {
        return jdbc.sql("""
                UPDATE ingestion_jobs SET locked_until = clock_timestamp() + make_interval(secs => :leaseSeconds)
                WHERE id = :id AND claim_token = :token AND status = 'RUNNING'
                """)
                .param("leaseSeconds", lease.toMillis() / 1000.0)
                .param("id", job.id())
                .param("token", job.token())
                .update() == 1;
    }

    /** The job is done (succeeded, or failed for good): remove it. False if it's no longer ours. */
    public boolean complete(Job job) {
        return jdbc.sql("DELETE FROM ingestion_jobs WHERE id = :id AND claim_token = :token")
                .param("id", job.id())
                .param("token", job.token())
                .update() == 1;
    }

    /** Puts the job back in the queue to try again after {@code delay}. False if it's no longer ours. */
    public boolean retryLater(Job job, Duration delay, String error) {
        return jdbc.sql("""
                UPDATE ingestion_jobs
                SET status = 'QUEUED', run_after = clock_timestamp() + make_interval(secs => :delaySeconds),
                    locked_until = NULL, claim_token = NULL, last_error = :error
                WHERE id = :id AND claim_token = :token
                """)
                .param("delaySeconds", delay.toMillis() / 1000.0)
                .param("error", error)
                .param("id", job.id())
                .param("token", job.token())
                .update() == 1;
    }
}
