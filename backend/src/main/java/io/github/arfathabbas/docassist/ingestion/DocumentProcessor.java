package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.arfathabbas.docassist.documents.DocumentEvents;
import io.github.arfathabbas.docassist.documents.DocumentStatus;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import io.github.arfathabbas.docassist.embedding.TextEmbedder;
import io.github.arfathabbas.docassist.ingestion.JobQueue.Job;
import io.github.arfathabbas.docassist.ingestion.PassageSplitter.Passage;
import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import io.github.arfathabbas.docassist.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Processes one claimed job: read the stored PDF, split it into passages, embed them, save.
 * Each step updates the document's status and tells connected browsers.
 *
 * <p>Errors are sorted into two kinds. A {@link RejectedPdfException} means the file itself
 * is unusable, so the document fails at once with that message. Anything else (storage or
 * database briefly down, out of memory...) may be temporary, so the job is retried with a
 * growing wait, up to {@code maxAttempts} tries.
 */
@Component
public class DocumentProcessor {

    static final String RETRYING = "A temporary problem interrupted processing; trying again shortly.";
    static final String GAVE_UP = "Processing failed several times. Please try uploading the file again.";

    private static final Logger log = LoggerFactory.getLogger(DocumentProcessor.class);

    private final DocumentStore documents;
    private final JobQueue queue;
    private final FileStorage storage;
    private final PdfTextExtractor extractor;
    private final PassageSplitter splitter;
    private final TextEmbedder embedder;
    private final DocumentEvents events;
    private final TransactionTemplate transaction;
    private final IngestionProperties properties;

    public DocumentProcessor(DocumentStore documents, JobQueue queue, FileStorage storage, PdfTextExtractor extractor,
            PassageSplitter splitter, TextEmbedder embedder, DocumentEvents events, TransactionTemplate transaction,
            IngestionProperties properties) {
        this.documents = documents;
        this.queue = queue;
        this.storage = storage;
        this.extractor = extractor;
        this.splitter = splitter;
        this.embedder = embedder;
        this.events = events;
        this.transaction = transaction;
        this.properties = properties;
    }

    /** Thrown inside processing when the document was deleted meanwhile; nothing more to do. */
    private static final class DocumentGone extends RuntimeException {
        DocumentGone() {
            super(null, null, false, false);
        }
    }

    public void process(Job job) {
        UUID id = job.documentId();
        try {
            long start = System.nanoTime();
            String key = documents.storageKey(id).orElseThrow(DocumentGone::new);
            status(id, DocumentStatus.READING, 0, 0, null);
            byte[] pdf = storage.get(key);
            List<PageText> pages = extractor.extract(pdf);
            List<Passage> passages = splitter.split(pages);
            if (passages.isEmpty()) {
                throw new RejectedPdfException("The PDF has no usable text.");
            }
            long read = System.nanoTime();
            status(id, DocumentStatus.EMBEDDING, 0, passages.size(), null);
            List<float[]> embeddings = embedder.embedPassages(passages.stream().map(Passage::text).toList(),
                    done -> status(id, DocumentStatus.EMBEDDING, done, passages.size(), null));
            long embedded = System.nanoTime();
            // Saving and finishing the job happen together, and only if the job is still ours
            // (if the lease ran out, another worker has it and will save instead).
            Optional<DocumentSummary> ready = transaction.execute(tx ->
                    queue.complete(job) ? documents.saveReady(id, passages, embeddings) : Optional.empty());
            ready.ifPresent(events::publish);
            log.info("Processed {}: {} pages, {} passages; read+split {} ms, embed {} ms, save {} ms (attempt {})",
                    id, pages.size(), passages.size(), (read - start) / 1_000_000, (embedded - read) / 1_000_000,
                    (System.nanoTime() - embedded) / 1_000_000, job.attempt());
        } catch (DocumentGone e) {
            queue.complete(job);
            log.info("Document {} was deleted while queued or processing", id);
        } catch (RejectedPdfException e) {
            fail(job, e.getMessage());
            log.info("Document {} rejected: {}", id, e.getMessage());
        } catch (RuntimeException e) {
            if (job.attempt() < properties.maxAttempts()) {
                Duration delay = properties.retryDelay().multipliedBy(1L << (job.attempt() - 1));
                if (queue.retryLater(job, delay, e.toString())) {
                    statusQuietly(id, DocumentStatus.QUEUED, RETRYING);
                }
                log.warn("Processing {} failed (attempt {} of {}), retrying in {}: {}", id, job.attempt(),
                        properties.maxAttempts(), delay, e.toString());
            } else {
                fail(job, GAVE_UP);
                log.error("Processing {} failed for good after {} attempts", id, job.attempt(), e);
            }
        }
    }

    private void fail(Job job, String message) {
        Optional<DocumentSummary> failed = transaction.execute(tx -> queue.complete(job)
                ? documents.updateStatus(job.documentId(), DocumentStatus.FAILED, 0, 0, message)
                : Optional.empty());
        failed.ifPresent(events::publish);
    }

    private void status(UUID id, DocumentStatus status, int done, int total, String error) {
        events.publish(documents.updateStatus(id, status, done, total, error).orElseThrow(DocumentGone::new));
    }

    private void statusQuietly(UUID id, DocumentStatus status, String error) {
        try {
            documents.updateStatus(id, status, 0, 0, error).ifPresent(events::publish);
        } catch (RuntimeException e) {
            log.warn("Could not record status of {}: {}", id, e.toString());
        }
    }
}
