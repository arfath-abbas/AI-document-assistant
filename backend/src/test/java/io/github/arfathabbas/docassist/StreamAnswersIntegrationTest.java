package io.github.arfathabbas.docassist;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The streamed answer endpoint, read the way the browser reads it: as Server-Sent Events. */
@IntegrationTestConfig
class StreamAnswersIntegrationTest {

    private static final String PAYMENT_TERMS = """
            Payment terms. All invoices issued by Northwind Supplies are due within 45 days of \
            the invoice date. Late payments incur a fee of 2 percent per month.""";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private ScriptedChatModel chatModel;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private QueueDrainer queue;

    record Event(String name, JsonNode data) {
    }

    @BeforeEach
    void reset() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        chatModel.reset();
    }

    @Test
    void streamsTokensThenTheFinalAnswerWithCitations() {
        upload(TestPdfs.withPages(PAYMENT_TERMS));
        chatModel.reply(prompt -> "Invoices are due within 45 days [1]. Fee is 2% [12].");

        List<Event> events = stream("When are invoices due?");

        List<Event> tokens = events.subList(0, events.size() - 1);
        assertThat(tokens).isNotEmpty().allSatisfy(e -> assertThat(e.name()).isEqualTo("token"));
        String streamed = String.join("", tokens.stream().map(e -> e.data().get("text").asString()).toList());
        assertThat(streamed).isEqualTo("Invoices are due within 45 days [1]. Fee is 2% .");

        Event done = events.getLast();
        assertThat(done.name()).isEqualTo("done");
        assertThat(done.data().get("found").asBoolean()).isTrue();
        assertThat(done.data().get("answer").asString()).isEqualTo("Invoices are due within 45 days [1]. Fee is 2%.");
        assertThat(done.data().get("citations")).hasSize(1);
        assertThat(done.data().get("citations").get(0).get("page").asInt()).isEqualTo(1);
    }

    @Test
    void sendsOnlyTheDoneEventWhenNothingIsFound() {
        upload(TestPdfs.withPages(PAYMENT_TERMS));
        chatModel.reply(prompt -> "NOT_FOUND");

        List<Event> events = stream("Who won the world cup?");

        assertThat(events).extracting(Event::name).containsExactly("done");
        assertThat(events.getFirst().data().get("found").asBoolean()).isFalse();
    }

    @Test
    void doesNotCallTheModelWithoutDocuments() {
        List<Event> events = stream("Anything?");

        assertThat(events).extracting(Event::name).containsExactly("done");
        assertThat(chatModel.lastPrompt()).isNull();
    }

    @Test
    void endsWithAnErrorEventIfTheModelFailsMidAnswer() {
        upload(TestPdfs.withPages(PAYMENT_TERMS));
        chatModel.reply(prompt -> "Invoices are due");
        chatModel.failStreamAfterReply(new IllegalStateException("connection reset by provider"));

        List<Event> events = stream("When are invoices due?");

        Event last = events.getLast();
        assertThat(last.name()).isEqualTo("error");
        assertThat(last.data().get("message").asString())
                .contains("try again")
                .doesNotContain("provider");
    }

    @Test
    void endsWithAnErrorEventIfTheModelFailsAtOnce() {
        upload(TestPdfs.withPages(PAYMENT_TERMS));
        chatModel.fail(new IllegalStateException("429 RESOURCE_EXHAUSTED"));

        assertThat(stream("When are invoices due?")).extracting(Event::name).containsExactly("error");
    }

    @Test
    void rejectsInvalidQuestionsAsProblemDetails() {
        MvcTestResult result = mvc.post().uri("/api/questions/stream")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON)
                .content("{\"question\":\" \"}")
                .exchange();

        assertThat(result).hasStatus(400).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private void upload(byte[] pdf) {
        MockMultipartFile file = new MockMultipartFile("file", "terms.pdf", "application/pdf", pdf);
        assertThat(mvc.post().uri("/api/documents").multipart().file(file)).hasStatus(202);
        queue.drain();
    }

    private List<Event> stream(String question) {
        MvcTestResult result = mvc.post().uri("/api/questions/stream")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON)
                .content(json.writeValueAsString(java.util.Map.of("question", question)))
                .exchange();
        assertThat(result).hasStatusOk().hasContentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM);
        return parse(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
    }

    /** Minimal SSE reader: events are separated by a blank line, with "event:" and "data:" fields. */
    private List<Event> parse(String body) {
        List<Event> events = new ArrayList<>();
        for (String block : body.split("\n\n")) {
            String name = "message";
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\n")) {
                if (line.startsWith("event:")) {
                    name = line.substring(6).strip();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5));
                }
            }
            if (!data.isEmpty()) {
                events.add(new Event(name, json.readTree(data.toString())));
            }
        }
        return events;
    }
}
