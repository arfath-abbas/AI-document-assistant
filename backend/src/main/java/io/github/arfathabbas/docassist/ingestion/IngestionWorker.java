package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.arfathabbas.docassist.ingestion.JobQueue.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Background threads that take jobs from the {@link JobQueue} and hand them to the
 * {@link DocumentProcessor}. Plain platform threads, not virtual ones: embedding keeps a CPU
 * core busy, so the thread count is the real limit on how much runs at once.
 *
 * <p>While a job runs, its lease is renewed every third of the lease time. Idle workers poll
 * the queue every {@code pollInterval}; an upload also wakes one up at once.
 */
@Component
public class IngestionWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(IngestionWorker.class);

    private final JobQueue queue;
    private final DocumentProcessor processor;
    private final IngestionProperties properties;
    private final Map<Long, Job> running = new ConcurrentHashMap<>();
    private final Object wakeUp = new Object();
    private volatile boolean active;
    private ExecutorService workers;
    private ScheduledExecutorService leaseRenewer;

    public IngestionWorker(JobQueue queue, DocumentProcessor processor, IngestionProperties properties) {
        this.queue = queue;
        this.processor = processor;
        this.properties = properties;
    }

    @Override
    public void start() {
        int count = properties.workers();
        active = true;
        if (count <= 0) {
            log.info("Ingestion workers are off (docassist.ingestion.workers=0)");
            return;
        }
        AtomicInteger number = new AtomicInteger();
        workers = Executors.newFixedThreadPool(count,
                task -> new Thread(task, "ingest-" + number.incrementAndGet()));
        for (int i = 0; i < count; i++) {
            workers.submit(this::loop);
        }
        leaseRenewer = Executors.newSingleThreadScheduledExecutor(task -> new Thread(task, "ingest-lease"));
        long every = Math.max(1, properties.lease().toMillis() / 3);
        leaseRenewer.scheduleWithFixedDelay(this::renewLeases, every, every, TimeUnit.MILLISECONDS);
        log.info("Started {} ingestion worker(s)", count);
    }

    /** Lets an idle worker check the queue now instead of at its next poll. */
    public void wakeUp() {
        synchronized (wakeUp) {
            wakeUp.notifyAll();
        }
    }

    private void loop() {
        while (active) {
            try {
                Optional<Job> job = queue.claim(properties.lease());
                if (job.isPresent()) {
                    running.put(job.get().id(), job.get());
                    try {
                        processor.process(job.get());
                    } finally {
                        running.remove(job.get().id());
                    }
                } else {
                    synchronized (wakeUp) {
                        wakeUp.wait(properties.pollInterval().toMillis());
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                // e.g. the database is down: wait a little and keep going
                log.warn("Ingestion worker error: {}", e.toString());
                sleep(properties.pollInterval());
            }
        }
    }

    private void renewLeases() {
        for (Job job : running.values()) {
            try {
                if (!queue.renew(job, properties.lease())) {
                    log.warn("Lost the lease on job {} (document {})", job.id(), job.documentId());
                }
            } catch (RuntimeException e) {
                log.warn("Could not renew lease on job {}: {}", job.id(), e.toString());
            }
        }
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void stop() {
        active = false;
        wakeUp();
        if (workers != null) {
            workers.shutdownNow();
            leaseRenewer.shutdownNow();
            try {
                // A job still running keeps its lease and is taken over after a restart
                workers.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return active;
    }
}
