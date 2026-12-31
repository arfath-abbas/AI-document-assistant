package io.github.arfathabbas.docassist.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.documents.DocumentEvents;
import io.github.arfathabbas.docassist.documents.DocumentStatus;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import io.github.arfathabbas.docassist.storage.FileStorage;
import io.github.arfathabbas.docassist.storage.StorageException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import reactor.core.Disposable;

/** Upload → queue → background processing → READY or FAILED, with real storage and database. */
@IntegrationTestConfig
class DocumentProcessingIntegrationTest {

    private static final String TEXT = "Invoices are due within 45 days of the invoice date.";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private JobQueue jobs;

    @Autowired
    private DocumentProcessor processor;

    @Autowired
    private DocumentStore documents;

    @Autowired
    private FileStorage storage;

    @Autowired
    private DocumentEvents events;

    @Autowired
    private JdbcClient jdbc;

    private final List<DocumentSummary> published = new CopyOnWriteArrayList<>();
    private Disposable listening;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        listening = events.updates().subscribe(published::add);
    }

    @AfterEach
    void tearDown() {
        listening.dispose();
    }

    @Test
    void storesTheFileQueuesItAndProcessesItInTheBackground() {
        MvcTestResult upload = upload("terms.pdf", TestPdfs.withPages(TEXT, TEXT + " Page two."));

        assertThat(upload).hasStatus(202).bodyJson()
                .hasPathSatisfying("$.status", v -> v.assertThat().isEqualTo("QUEUED"))
                .hasPathSatisfying("$.pageCount", v -> v.assertThat().isEqualTo(2))
                .hasPathSatisfying("$.passageCount", v -> v.assertThat().isEqualTo(0));
        UUID id = idOf(upload);
        String key = documents.storageKey(id).orElseThrow();
        assertThat(storage.get(key)).startsWith("%PDF-".getBytes(StandardCharsets.US_ASCII));
        assertThat(jobCount()).isEqualTo(1);

        assertThat(queue.drain()).isEqualTo(1);

        DocumentSummary ready = documents.find(id).orElseThrow();
        assertThat(ready.status()).isEqualTo(DocumentStatus.READY);
        assertThat(ready.passageCount()).isEqualTo(2);
        assertThat(ready.progressDone()).isEqualTo(2);
        assertThat(jobCount()).isZero();
        assertThat(published).extracting(DocumentSummary::status).containsSubsequence(
                DocumentStatus.QUEUED, DocumentStatus.READING, DocumentStatus.EMBEDDING, DocumentStatus.READY);
        assertThat(published).filteredOn(d -> d.status() == DocumentStatus.EMBEDDING)
                .extracting(DocumentSummary::progressDone).first().isEqualTo(0);
    }

    @Test
    void failsAScannedPdfWithAClearReason() {
        UUID id = idOf(upload("scan.pdf", TestPdfs.withPages((String) null)));

        queue.drain();

        DocumentSummary failed = documents.find(id).orElseThrow();
        assertThat(failed.status()).isEqualTo(DocumentStatus.FAILED);
        assertThat(failed.error()).contains("no selectable text");
        assertThat(jobCount()).isZero();
    }

    @Test
    void retriesTemporaryErrorsThenGivesUp() {
        UUID id = idOf(upload("terms.pdf", TestPdfs.withPages(TEXT)));
        storage.delete(documents.storageKey(id).orElseThrow()); // every read of the file now fails

        assertThat(queue.drain()).isEqualTo(3);

        DocumentSummary failed = documents.find(id).orElseThrow();
        assertThat(failed.status()).isEqualTo(DocumentStatus.FAILED);
        assertThat(failed.error()).isEqualTo(DocumentProcessor.GAVE_UP);
        assertThat(published).extracting(DocumentSummary::error).contains(DocumentProcessor.RETRYING);
    }

    @Test
    void recoversWhenATemporaryErrorGoesAway() {
        byte[] pdf = TestPdfs.withPages(TEXT);
        UUID id = idOf(upload("terms.pdf", pdf));
        String key = documents.storageKey(id).orElseThrow();
        storage.delete(key);

        processor.process(jobs.claim(Duration.ofMinutes(1)).orElseThrow());
        assertThat(documents.find(id).orElseThrow().status()).isEqualTo(DocumentStatus.QUEUED);

        storage.put(key, pdf, "application/pdf");
        queue.drain();

        DocumentSummary ready = documents.find(id).orElseThrow();
        assertThat(ready.status()).isEqualTo(DocumentStatus.READY);
        assertThat(ready.error()).isNull();
    }

    @Test
    void deletesTheDocumentItsPassagesAndTheFile() {
        UUID id = idOf(upload("terms.pdf", TestPdfs.withPages(TEXT)));
        queue.drain();
        String key = documents.storageKey(id).orElseThrow();

        assertThat(mvc.delete().uri("/api/documents/" + id)).hasStatus(204);

        assertThat(mvc.get().uri("/api/documents/" + id)).hasStatus(404);
        assertThat(jdbc.sql("SELECT count(*) FROM passages").query(Long.class).single()).isZero();
        assertThatThrownBy(() -> storage.get(key)).isInstanceOf(StorageException.class);
        assertThat(mvc.delete().uri("/api/documents/" + id)).hasStatus(404);
    }

    @Test
    void aDocumentDeletedWhileQueuedIsNeverProcessed() {
        UUID id = idOf(upload("terms.pdf", TestPdfs.withPages(TEXT)));

        assertThat(mvc.delete().uri("/api/documents/" + id)).hasStatus(204);

        assertThat(queue.drain()).isZero();
    }

    @Test
    void refusesUnusableFilesBeforeStoringAnything() {
        assertThat(upload("notes.pdf", "hello".getBytes(StandardCharsets.UTF_8))).hasStatus(422);
        assertThat(upload("locked.pdf", TestPdfs.passwordProtected(TEXT))).hasStatus(422);

        assertThat(jdbc.sql("SELECT count(*) FROM documents").query(Long.class).single()).isZero();
        assertThat(jobCount()).isZero();
    }

    @Test
    void searchesOnlyReadyDocuments() {
        idOf(upload("queued.pdf", TestPdfs.withPages(TEXT)));

        assertThat(mvc.post().uri("/api/questions").contentType("application/json")
                .content("{\"question\":\"When are invoices due?\"}"))
                .hasStatusOk().bodyJson()
                .hasPathSatisfying("$.found", v -> v.assertThat().isEqualTo(false));
    }

    private MvcTestResult upload(String filename, byte[] content) {
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/pdf", content);
        return mvc.post().uri("/api/documents").multipart().file(file).exchange();
    }

    private static UUID idOf(MvcTestResult upload) {
        String body = new String(upload.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(body);
        assertThat(m.find()).as("upload response: %s", body).isTrue();
        return UUID.fromString(m.group(1));
    }

    private long jobCount() {
        return jdbc.sql("SELECT count(*) FROM ingestion_jobs").query(Long.class).single();
    }
}
