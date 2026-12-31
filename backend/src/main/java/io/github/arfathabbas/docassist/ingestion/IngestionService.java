package io.github.arfathabbas.docassist.ingestion;

import java.util.UUID;

import io.github.arfathabbas.docassist.documents.DocumentEvents;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import io.github.arfathabbas.docassist.storage.FileStorage;
import io.github.arfathabbas.docassist.storage.StorageKeys;
import io.github.arfathabbas.docassist.usage.LimitExceededException;
import io.github.arfathabbas.docassist.usage.LimitExceededException.Limit;
import io.github.arfathabbas.docassist.usage.LimitProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Accepts an upload: checks it, stores the original file, records the document and queues
 * it for the background workers ({@link IngestionWorker}). Returns at once, so a big PDF
 * doesn't keep the user waiting.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final PdfTextExtractor extractor;
    private final FileStorage storage;
    private final DocumentStore documents;
    private final JobQueue queue;
    private final DocumentEvents events;
    private final TransactionTemplate transaction;
    private final IngestionWorker worker;
    private final LimitProperties limits;

    public IngestionService(PdfTextExtractor extractor, FileStorage storage, DocumentStore documents, JobQueue queue,
            DocumentEvents events, TransactionTemplate transaction, IngestionWorker worker, LimitProperties limits) {
        this.limits = limits;
        this.extractor = extractor;
        this.storage = storage;
        this.documents = documents;
        this.queue = queue;
        this.events = events;
        this.transaction = transaction;
        this.worker = worker;
    }

    /**
     * @throws RejectedPdfException if the file is clearly unusable (checked before anything is stored)
     */
    public DocumentSummary submit(String ownerId, String filename, byte[] pdf) {
        checkRoomForAnother(ownerId); // early, so a full account doesn't upload to storage for nothing
        int pages = extractor.inspect(pdf);
        UUID id = UUID.randomUUID();
        // Grouped by user, so one user's files can be listed or removed together
        String key = "users/" + StorageKeys.userFolder(ownerId) + "/documents/" + id + ".pdf";
        // File first: if storing it fails nothing is recorded; if the database step fails
        // afterwards, the file is removed again.
        storage.put(key, pdf, "application/pdf");
        DocumentSummary document;
        try {
            document = transaction.execute(status -> {
                documents.lockOwner(ownerId);
                checkRoomForAnother(ownerId); // again, now that no other upload of theirs can slip in
                DocumentSummary created = documents.createQueued(ownerId, id, filename, pdf.length, pages, key);
                queue.enqueue(id);
                return created;
            });
        } catch (RuntimeException e) {
            deleteQuietly(key);
            throw e;
        }
        log.info("Queued '{}' ({} pages, {} bytes) as {}", filename, pages, pdf.length, id);
        events.publish(document);
        worker.wakeUp();
        return document;
    }

    /** @throws LimitExceededException if the user already has as many documents as allowed */
    private void checkRoomForAnother(String ownerId) {
        int max = limits.documentsPerUser();
        if (documents.count(ownerId) >= max) {
            throw new LimitExceededException(Limit.DOCUMENTS,
                    "You already have %d documents, the most for one person on this free demo. Remove one to add another."
                            .formatted(max),
                    null);
        }
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Could not remove {} after a failed upload: {}", key, e.toString());
        }
    }
}
