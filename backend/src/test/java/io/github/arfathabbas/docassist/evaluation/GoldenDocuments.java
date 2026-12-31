package io.github.arfathabbas.docassist.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.documents.DocumentStatus;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import io.github.arfathabbas.docassist.ingestion.IngestionService;

/** Uploads the golden-set PDFs for one user through the normal ingestion path and waits until they're ready. */
final class GoldenDocuments {

    static final String USER = "e7a10000-0000-4000-8000-00000000e7a1";

    private GoldenDocuments() {
    }

    /** @return golden-set document id → the app's document id */
    static Map<String, UUID> ingest(GoldenSet golden, IngestionService ingestion, QueueDrainer queue,
            DocumentStore documents) {
        Map<String, UUID> ids = new HashMap<>();
        for (GoldenSet.Document document : golden.documents()) {
            try {
                byte[] pdf = Files.readAllBytes(document.path());
                DocumentSummary queued = ingestion.submit(USER, document.path().getFileName().toString(), pdf);
                ids.put(document.id(), queued.id());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        queue.drain();
        ids.forEach((goldenId, id) -> {
            DocumentSummary ready = documents.find(USER, id).orElseThrow();
            if (ready.status() != DocumentStatus.READY) {
                throw new IllegalStateException(goldenId + " ended as " + ready.status() + ": " + ready.error());
            }
        });
        return ids;
    }
}
