package io.github.arfathabbas.docassist;

import java.time.Duration;
import java.util.Optional;

import io.github.arfathabbas.docassist.ingestion.DocumentProcessor;
import io.github.arfathabbas.docassist.ingestion.JobQueue;
import io.github.arfathabbas.docassist.ingestion.JobQueue.Job;

/** Does a worker's job on the test's own thread: process every runnable queued job, then return. */
public class QueueDrainer {

    private final JobQueue queue;
    private final DocumentProcessor processor;

    public QueueDrainer(JobQueue queue, DocumentProcessor processor) {
        this.queue = queue;
        this.processor = processor;
    }

    /** @return how many jobs were processed (retries count again) */
    public int drain() {
        int processed = 0;
        Optional<Job> job;
        while ((job = queue.claim(Duration.ofMinutes(1))).isPresent()) {
            processor.process(job.get());
            if (++processed > 100) {
                throw new IllegalStateException("Queue doesn't empty; a job keeps coming back");
            }
        }
        return processed;
    }
}
