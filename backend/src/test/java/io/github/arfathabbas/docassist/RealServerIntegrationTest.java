package io.github.arfathabbas.docassist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import io.github.arfathabbas.docassist.ingestion.IngestionWorker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import reactor.core.publisher.Flux;

/**
 * Runs the real web server (not MockMvc) and the real background ingestion worker, to check
 * what only shows up over a real connection: Server-Sent Events arriving as they happen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.ai.model.chat=none",
        "docassist.ingestion.workers=1",
        "docassist.ingestion.poll-interval=200ms"})
@ImportTestcontainers(TestcontainersConfiguration.class)
@Import({RealServerIntegrationTest.SlowModelConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RealServerIntegrationTest {

    private static final long GAP_MS = 300;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private IngestionWorker worker;

    private final HttpClient client = HttpClient.newHttpClient();

    @TestConfiguration(proxyBeanMethods = false)
    static class SlowModelConfig {
        /** Writes its answer in four pieces, 300 ms apart. */
        @Bean
        ChatModel slowChatModel() {
            Function<String, ChatResponse> piece =
                    text -> new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
            return new ChatModel() {
                @Override
                public ChatResponse call(Prompt prompt) {
                    return piece.apply("unused");
                }

                @Override
                public Flux<ChatResponse> stream(Prompt prompt) {
                    return Flux.just("First part. ", "Second part. ", "Third part. ", "Fourth part [1].")
                            .delayElements(Duration.ofMillis(GAP_MS))
                            .map(piece);
                }
            };
        }
    }

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
    }

    /**
     * Spring keeps this test's context (and its worker thread) alive for the rest of the run,
     * sharing the database with the other tests. Stop the worker so it can't take their jobs.
     */
    @AfterAll
    void stopWorker() {
        worker.stop();
    }

    @Test
    void reportsUploadProgressLiveAndTheWorkerMakesTheDocumentSearchable() throws Exception {
        List<String> events = new CopyOnWriteArrayList<>();
        HttpResponse<InputStream> stream = client.send(
                HttpRequest.newBuilder(url("/api/documents/events")).header("Accept", "text/event-stream").build(),
                HttpResponse.BodyHandlers.ofInputStream());
        CompletableFuture<Void> reading = CompletableFuture.runAsync(() -> readLines(stream.body(), events));
        await().atMost(Duration.ofSeconds(10)).until(() -> events.contains("event:ready"));

        HttpResponse<String> upload = upload(TestPdfs.withPages("Some text about parts.", "More about parts."));
        assertThat(upload.statusCode()).isEqualTo(202);
        assertThat(upload.body()).contains("\"status\":\"QUEUED\"");

        await().atMost(Duration.ofSeconds(30)).until(() -> events.stream().anyMatch(l -> l.contains("\"READY\"")));
        reading.cancel(true);
        stream.body().close();

        List<String> statuses = events.stream()
                .filter(l -> l.startsWith("data:") && l.contains("\"status\""))
                .map(l -> l.replaceAll(".*\"status\":\"([A-Z]+)\".*", "$1"))
                .distinct()
                .toList();
        assertThat(statuses).containsExactly("QUEUED", "READING", "EMBEDDING", "READY");
    }

    @Test
    void sendsEachAnswerPieceAsSoonAsTheModelProducesIt() throws Exception {
        HttpResponse<String> upload = upload(TestPdfs.withPages("Some text about parts."));
        String id = upload.body().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        await().atMost(Duration.ofSeconds(30)).until(() -> client.send(
                HttpRequest.newBuilder(url("/api/documents/" + id)).build(),
                HttpResponse.BodyHandlers.ofString()).body().contains("\"READY\""));

        HttpRequest ask = HttpRequest.newBuilder(url("/api/questions/stream"))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"What parts are there?\"}"))
                .build();
        HttpResponse<InputStream> response = client.send(ask, HttpResponse.BodyHandlers.ofInputStream());
        List<Long> tokenTimes = new ArrayList<>();
        long start = System.nanoTime();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:token")) {
                    tokenTimes.add((System.nanoTime() - start) / 1_000_000);
                }
            }
        }

        assertThat(tokenTimes).hasSizeGreaterThanOrEqualTo(3);
        long spread = tokenTimes.getLast() - tokenTimes.getFirst();
        // Pieces are produced over ~900 ms; if the server buffered them, they'd all arrive together
        assertThat(spread).as("time between first and last token, ms: %s", tokenTimes).isGreaterThan(GAP_MS * 2);
    }

    private URI url(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> upload(byte[] pdf) throws Exception {
        String boundary = "test-boundary";
        return client.send(HttpRequest.newBuilder(url("/api/documents"))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(multipart(boundary, pdf))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static void readLines(InputStream body, List<String> lines) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (Exception e) {
            // closed by the test
        }
    }

    private static byte[] multipart(String boundary, byte[] pdf) {
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"parts.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n";
        String tail = "\r\n--" + boundary + "--\r\n";
        byte[] h = head.getBytes(StandardCharsets.US_ASCII);
        byte[] t = tail.getBytes(StandardCharsets.US_ASCII);
        byte[] all = new byte[h.length + pdf.length + t.length];
        System.arraycopy(h, 0, all, 0, h.length);
        System.arraycopy(pdf, 0, all, h.length, pdf.length);
        System.arraycopy(t, 0, all, h.length + pdf.length, t.length);
        return all;
    }
}
