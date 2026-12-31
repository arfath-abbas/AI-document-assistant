package io.github.arfathabbas.docassist.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.ScriptedChatModel;
import io.github.arfathabbas.docassist.TestJwts;
import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Alice can never see, change, search or cite Bob's documents, and the other way round,
 * checked at both layers: the API (every query filters by owner) and the database itself
 * (row-level security, which holds even for a query with no filter at all).
 */
@IntegrationTestConfig
class UserIsolationIntegrationTest {

    private static final String ALICE = "a1a1a1a1-0000-4000-8000-000000000001";
    private static final String BOB = "b0b0b0b0-0000-4000-8000-000000000002";
    private static final String TEXT = "Invoices are due within 45 days of the invoice date.";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private ScriptedChatModel chatModel;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DocumentStore documents;

    private UUID aliceDocument;

    @BeforeEach
    void aliceHasADocument() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        chatModel.reset();
        chatModel.reply(prompt -> "Due in 45 days [1].");
        MockMultipartFile file = new MockMultipartFile("file", "alice.pdf", "application/pdf", TestPdfs.withPages(TEXT));
        MvcTestResult upload = mvc.post().uri("/api/documents").multipart().file(file)
                .header(HttpHeaders.AUTHORIZATION, TestJwts.bearer(ALICE)).exchange();
        assertThat(upload).hasStatus(202);
        aliceDocument = idOf(upload);
        queue.drain();
    }

    @AfterEach
    void clearUser() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bobDoesNotSeeAlicesDocuments() {
        assertThat(as(BOB, mvc.get().uri("/api/documents"))).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.length()", v -> v.assertThat().isEqualTo(0));
        assertThat(as(BOB, mvc.get().uri("/api/documents/" + aliceDocument))).hasStatus(404);
        assertThat(as(BOB, mvc.get().uri("/api/documents/" + aliceDocument + "/file"))).hasStatus(404);
        assertThat(as(ALICE, mvc.get().uri("/api/documents/" + aliceDocument + "/file"))).hasStatusOk();

        assertThat(as(ALICE, mvc.get().uri("/api/documents"))).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.length()", v -> v.assertThat().isEqualTo(1))
                .hasPathSatisfying("$[0].status", v -> v.assertThat().isEqualTo("READY"));
    }

    @Test
    void theOwnerIdIsNeverSentToTheBrowser() {
        assertThat(as(ALICE, mvc.get().uri("/api/documents"))).hasStatusOk().bodyText().doesNotContain(ALICE);
    }

    @Test
    void bobCannotDeleteAlicesDocument() {
        assertThat(as(BOB, mvc.delete().uri("/api/documents/" + aliceDocument))).hasStatus(404);

        assertThat(as(ALICE, mvc.get().uri("/api/documents/" + aliceDocument))).hasStatusOk();
    }

    @Test
    void bobsQuestionsNeverReachAlicesPassages() {
        String json = "{\"question\":\"When are invoices due?\",\"documentIds\":[\"" + aliceDocument + "\"]}";

        assertThat(as(BOB, mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON).content(json)))
                .hasStatusOk().bodyJson()
                .hasPathSatisfying("$.found", v -> v.assertThat().isEqualTo(false));
        MvcTestResult streamed = as(BOB, mvc.post().uri("/api/questions/stream")
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM).content(json));
        assertThat(streamed).hasStatusOk().bodyText().contains("\"found\":false").doesNotContain("45 days");
        assertThat(chatModel.lastPrompt()).as("the model never saw Alice's text for Bob").isNull();

        assertThat(as(ALICE, mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON).content(json)))
                .hasStatusOk().bodyJson()
                .hasPathSatisfying("$.found", v -> v.assertThat().isEqualTo(true));
    }

    @Test
    void theDatabaseHidesOtherUsersRowsEvenFromAQueryWithoutAFilter() {
        assertThat(actingAs(BOB, () -> count("SELECT count(*) FROM documents"))).isZero();
        assertThat(actingAs(BOB, () -> count("SELECT count(*) FROM passages"))).isZero();
        assertThat(actingAs(ALICE, () -> count("SELECT count(*) FROM documents"))).isEqualTo(1);
        assertThat(actingAs(ALICE, () -> count("SELECT count(*) FROM passages"))).isEqualTo(1);
        // Background work (no user) sees everything
        assertThat(count("SELECT count(*) FROM documents")).isEqualTo(1);
    }

    @Test
    void theDatabaseRefusesWritesOnAnotherUsersBehalf() {
        assertThatThrownBy(() -> actingAs(BOB, () -> documents.createQueued(
                ALICE, UUID.randomUUID(), "forged.pdf", 1, 1, "x")))
                .hasMessageContaining("row-level security");
        assertThat(actingAs(BOB, () -> jdbc.sql("DELETE FROM documents").update())).isZero();
        // Requests have no reason to edit documents directly, so they aren't allowed to at all
        assertThatThrownBy(() -> actingAs(BOB, () -> jdbc.sql("UPDATE documents SET filename = 'x'").update()))
                .hasMessageContaining("permission denied");
        assertThat(count("SELECT count(*) FROM documents WHERE filename = 'alice.pdf'")).isEqualTo(1);
    }

    @Test
    void storesEachUsersFilesInTheirOwnFolder() {
        String key = jdbc.sql("SELECT storage_key FROM documents WHERE id = :id")
                .param("id", aliceDocument).query(String.class).single();

        assertThat(key).isEqualTo("users/" + ALICE + "/documents/" + aliceDocument + ".pdf");
    }

    private static MvcTestResult as(String user, MockMvcTester.MockMvcRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, TestJwts.bearer(user)).exchange();
    }

    /** Runs code on this thread as if serving the user's request (what the security filter sets up). */
    private static <T> T actingAs(String user, Supplier<T> work) {
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject(user).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        try {
            return work.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private static UUID idOf(MvcTestResult upload) {
        String body = new String(upload.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(body);
        assertThat(m.find()).isTrue();
        return UUID.fromString(m.group(1));
    }
}
