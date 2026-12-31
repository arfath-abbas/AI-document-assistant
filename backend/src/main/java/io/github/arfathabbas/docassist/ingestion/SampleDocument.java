package io.github.arfathabbas.docassist.ingestion;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import io.github.arfathabbas.docassist.documents.DocumentStatus;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * A ready-made PDF for visitors who don't have one to hand: the FTC's "Protecting Personal
 * Information: A Guide for Business" (a US government work, so public domain; also part of
 * the golden set in {@code eval/}). The build copies it into the app (see {@code pom.xml}).
 */
@Service
public class SampleDocument {

    /** The name it's listed under. The frontend's sample questions are matched by it, too. */
    public static final String FILENAME = "FTC - Protecting Personal Information (sample).pdf";
    static final String RESOURCE = "samples/ftc-protecting-personal-information.pdf";

    private final IngestionService ingestion;
    private final DocumentStore documents;

    public SampleDocument(IngestionService ingestion, DocumentStore documents) {
        this.ingestion = ingestion;
        this.documents = documents;
    }

    /** What {@link #addFor} did: added the sample, or found the user already has it. */
    public record Added(DocumentSummary document, boolean created) {
    }

    /**
     * Adds the sample to the user's documents, unless they already have it (so a repeated
     * click doesn't add a second copy). A copy that failed to process doesn't count.
     */
    public Added addFor(String ownerId) {
        return documents.list(ownerId).stream()
                .filter(d -> FILENAME.equals(d.filename()) && d.status() != DocumentStatus.FAILED)
                .findFirst()
                .map(existing -> new Added(existing, false))
                .orElseGet(() -> new Added(ingestion.submit(ownerId, FILENAME, read()), true));
    }

    private static byte[] read() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("The sample PDF is missing from the build: " + RESOURCE, e);
        }
    }
}
