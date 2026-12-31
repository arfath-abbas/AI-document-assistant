package io.github.arfathabbas.docassist.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * The Groq fallback as {@link ChatConfig} builds it, against a local stand-in for an
 * OpenAI-compatible API: right address, key, model and settings, and both replies and
 * streamed replies are read.
 */
class OpenAiCompatibleFallbackTest {

    record Request(String method, String path, String authorization, String body) {
    }

    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ChatModel model;

    @BeforeEach
    void startFakeApi() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/openai/v1/chat/completions", this::handle);
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1";
        model = ChatConfig.openAiCompatible(new ChatProperties.Fallback("test-key", baseUrl, "openai/gpt-oss-120b",
                Duration.ofMinutes(1), Duration.ofSeconds(10)));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst("Authorization"), body));
        boolean streaming = body.replace(" ", "").contains("\"stream\":true");
        String reply = streaming ? """
                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"openai/gpt-oss-120b","choices":[{"index":0,"delta":{"role":"assistant","content":"Due within "},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"openai/gpt-oss-120b","choices":[{"index":0,"delta":{"content":"45 days [1]."},"finish_reason":"stop"}]}

                data: [DONE]

                """ : """
                {"id":"c1","object":"chat.completion","created":1,"model":"openai/gpt-oss-120b",
                 "choices":[{"index":0,"message":{"role":"assistant","content":"Due within 45 days [1]."},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""";
        byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", streaming ? "text/event-stream" : "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private final Prompt prompt = new Prompt(List.of(new SystemMessage("Use the passages."), new UserMessage("When?")));

    @Test
    void asksTheConfiguredModelWithTheKey() {
        ChatResponse response = model.call(prompt);

        assertThat(response.getResult().getOutput().getText()).isEqualTo("Due within 45 days [1].");
        Request request = requests.getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.authorization()).isEqualTo("Bearer test-key");
        assertThat(request.body()).contains("\"model\":\"openai/gpt-oss-120b\"")
                .contains("\"reasoning_effort\":\"low\"")
                .contains("\"temperature\":0.2")
                .contains("Use the passages.")
                .contains("When?");
    }

    @Test
    void readsStreamedReplies() {
        List<String> pieces = model.stream(prompt)
                .map(r -> r.getResult() == null || r.getResult().getOutput().getText() == null
                        ? "" : r.getResult().getOutput().getText())
                .collectList().block(Duration.ofSeconds(10));

        assertThat(String.join("", pieces)).isEqualTo("Due within 45 days [1].");
    }
}
