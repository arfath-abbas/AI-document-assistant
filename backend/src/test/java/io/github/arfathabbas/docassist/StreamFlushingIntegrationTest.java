package io.github.arfathabbas.docassist;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.function.Function;

import org.junit.jupiter.api.Test;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import reactor.core.publisher.Flux;

/**
 * Runs the real web server (not MockMvc) to prove each piece of the answer reaches the client
 * as soon as the model produces it, rather than all at once at the end. The scripted model
 * here waits 300 ms between pieces.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.ai.model.chat=none")
@Import({TestcontainersConfiguration.class, StreamFlushingIntegrationTest.SlowModelConfig.class})
class StreamFlushingIntegrationTest {

    private static final long GAP_MS = 300;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @TestConfiguration(proxyBeanMethods = false)
    static class SlowModelConfig {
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

    @Test
    void sendsEachPieceAsSoonAsTheModelProducesIt() throws Exception {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        HttpClient client = HttpClient.newHttpClient();
        String base = "http://localhost:" + port;
        String boundary = "test-boundary";
        byte[] pdf = TestPdfs.withPages("Some text about parts.");
        byte[] multipart = multipart(boundary, pdf);
        HttpResponse<String> upload = client.send(HttpRequest.newBuilder(URI.create(base + "/api/documents"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipart)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(upload.statusCode()).isEqualTo(201);

        HttpRequest ask = HttpRequest.newBuilder(URI.create(base + "/api/questions/stream"))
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
