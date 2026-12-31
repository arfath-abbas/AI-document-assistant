package io.github.arfathabbas.docassist.documents;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.ingestion.SampleDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The original PDF for the viewer, and the "Try a sample PDF" document. */
@IntegrationTestConfig
class DocumentFileAndSampleIntegrationTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void noDocuments() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
    }

    @Test
    void returnsTheOriginalPdfUnchangedAndUncached() {
        byte[] pdf = TestPdfs.withPages("First page.", "Second page.");
        MvcTestResult upload = mvc.post().uri("/api/documents").multipart()
                .file(new MockMultipartFile("file", "Plan für 2027.pdf", "application/pdf", pdf)).exchange();
        UUID id = idOf(upload);

        MvcTestResult file = mvc.get().uri("/api/documents/" + id + "/file").exchange();

        assertThat(file).hasStatusOk().hasContentType("application/pdf");
        assertThat(file.getResponse().getContentAsByteArray()).isEqualTo(pdf);
        assertThat(file.getResponse().getHeader(HttpHeaders.CONTENT_LENGTH)).isEqualTo(String.valueOf(pdf.length));
        assertThat(file.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(file.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .startsWith("inline;")
                .contains("filename*=UTF-8''Plan%20f%C3%BCr%202027.pdf");
    }

    @Test
    void anUnknownDocumentHasNoFile() {
        assertThat(mvc.get().uri("/api/documents/" + UUID.randomUUID() + "/file").exchange()).hasStatus(404);
    }

    @Test
    void addsTheSampleOnceAndItBecomesSearchable() {
        MvcTestResult first = mvc.post().uri("/api/documents/sample").exchange();
        assertThat(first).hasStatus(202).bodyJson()
                .hasPathSatisfying("$.filename", v -> v.assertThat().isEqualTo(SampleDocument.FILENAME))
                .hasPathSatisfying("$.status", v -> v.assertThat().isEqualTo("QUEUED"));
        UUID id = idOf(first);

        MvcTestResult again = mvc.post().uri("/api/documents/sample").exchange();
        assertThat(again).hasStatusOk();
        assertThat(idOf(again)).as("no second copy").isEqualTo(id);

        queue.drain();
        assertThat(mvc.get().uri("/api/documents/" + id).exchange()).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.status", v -> v.assertThat().isEqualTo("READY"))
                .hasPathSatisfying("$.pageCount", v -> v.assertThat().isEqualTo(36));

        assertThat(mvc.delete().uri("/api/documents/" + id).exchange()).hasStatus(204);
        assertThat(mvc.post().uri("/api/documents/sample").exchange()).as("can be added again after removing it")
                .hasStatus(202);
    }

    private static UUID idOf(MvcTestResult result) {
        String body = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(body);
        assertThat(m.find()).as(body).isTrue();
        return UUID.fromString(m.group(1));
    }
}
