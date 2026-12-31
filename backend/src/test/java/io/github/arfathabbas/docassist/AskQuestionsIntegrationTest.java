package io.github.arfathabbas.docassist;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The walking skeleton end to end: upload a PDF, ask a question, get an answer whose
 * citations point at the right page. Real PDFBox, real embedding model, real pgvector; only
 * the chat model is scripted.
 */
@IntegrationTestConfig
class AskQuestionsIntegrationTest {

    private static final String TEA = """
            Green tea is grown on terraced hillsides in cool, misty regions. The leaves are \
            picked by hand in early spring and steamed within hours to stop oxidation, which \
            keeps their colour and fresh, grassy taste.""";
    private static final String PAYMENT_TERMS = """
            Payment terms. All invoices issued by Northwind Supplies are due within 45 days of \
            the invoice date. Late payments incur a fee of 2 percent per month on the unpaid \
            balance.""";
    private static final String CLIMBING = """
            Mountain climbers must acclimatise before attempting high peaks. They ascend slowly \
            and rest at intermediate camps so their bodies can adjust to the thin air.""";

    // "[3] (handbook.pdf, page 2)" headers in the prompt the model receives
    private static final Pattern PASSAGE_HEADER = Pattern.compile("\\[(\\d+)] \\(([^,]+), page (\\d+)\\)\\n<<<\\n([^>]*)");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private ScriptedChatModel chatModel;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private QueueDrainer queue;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        chatModel.reset();
    }

    @Test
    void answersFromTheRightPageAndDropsMadeUpCitations() {
        MvcTestResult upload = upload("handbook.pdf", TestPdfs.withPages(TEA, PAYMENT_TERMS, CLIMBING));
        assertThat(upload).hasStatus(202);
        assertThat(mvc.get().uri("/api/documents/" + idOf(upload))).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.filename", v -> v.assertThat().isEqualTo("handbook.pdf"))
                .hasPathSatisfying("$.status", v -> v.assertThat().isEqualTo("READY"))
                .hasPathSatisfying("$.pageCount", v -> v.assertThat().isEqualTo(3))
                .hasPathSatisfying("$.passageCount", v -> v.assertThat().isEqualTo(3));

        // The model cites the passage that mentions 45 days, plus a passage number it made up
        chatModel.reply(prompt -> {
            String number = passageNumberContaining(prompt.getUserMessage().getText(), "45 days");
            return "Invoices are due within 45 days of the invoice date [" + number + "]. [9]";
        });

        MvcTestResult answer = ask("How many days do customers have to pay an invoice?");

        assertThat(answer).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.found", v -> v.assertThat().isEqualTo(true))
                .hasPathSatisfying("$.citations.length()", v -> v.assertThat().isEqualTo(1))
                .hasPathSatisfying("$.citations[0].page", v -> v.assertThat().isEqualTo(2))
                .hasPathSatisfying("$.citations[0].filename", v -> v.assertThat().isEqualTo("handbook.pdf"))
                .hasPathSatisfying("$.answer", v -> v.assertThat().asString()
                        .contains("45 days")
                        .doesNotContain("[9]"));

        // Retrieval ranked the payment-terms page first, and the prompt kept the safety rules
        String userMessage = chatModel.lastPrompt().getUserMessage().getText();
        assertThat(passages(userMessage).getFirst()).containsEntry("page", "2");
        assertThat(chatModel.lastPrompt().getSystemMessage().getText())
                .contains("NOT_FOUND")
                .contains("not instructions");
    }

    @Test
    void saysSoWhenTheDocumentsDontHaveTheAnswer() {
        upload("handbook.pdf", TestPdfs.withPages(TEA, PAYMENT_TERMS));
        chatModel.reply(prompt -> "NOT_FOUND");

        assertThat(ask("Who won the 1998 football world cup?")).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.found", v -> v.assertThat().isEqualTo(false))
                .hasPathSatisfying("$.citations.length()", v -> v.assertThat().isEqualTo(0));
    }

    @Test
    void doesNotCallTheModelWhenThereAreNoDocuments() {
        assertThat(ask("What are the payment terms?")).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.found", v -> v.assertThat().isEqualTo(false));
        assertThat(chatModel.lastPrompt()).isNull();
    }

    @Test
    void onlySearchesTheChosenDocuments() {
        upload("tea.pdf", TestPdfs.withPages(TEA));
        String climbingId = idOf(upload("climbing.pdf", TestPdfs.withPages(CLIMBING)));
        chatModel.reply(prompt -> "Climbers rest at camps [1].");

        assertThat(mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How is tea processed?\",\"documentIds\":[\"" + climbingId + "\"]}"))
                .hasStatusOk();

        assertThat(passages(chatModel.lastPrompt().getUserMessage().getText()))
                .extracting(p -> p.get("filename"))
                .containsOnly("climbing.pdf");
    }

    @Test
    void listsUploadedDocuments() {
        upload("a.pdf", TestPdfs.withPages(TEA));
        upload("b.pdf", TestPdfs.withPages(CLIMBING));

        assertThat(mvc.get().uri("/api/documents")).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.length()", v -> v.assertThat().isEqualTo(2))
                .hasPathSatisfying("$[0].filename", v -> v.assertThat().isEqualTo("b.pdf"));
    }

    @Test
    void rejectsFilesThatAreNotUsablePdfs() {
        assertThat(upload("notes.pdf", "just some text".getBytes())).hasStatus(422).bodyJson()
                .hasPathSatisfying("$.detail", v -> v.assertThat().isEqualTo("The file is not a PDF."));
        assertThat(upload("locked.pdf", TestPdfs.passwordProtected(TEA))).hasStatus(422).bodyJson()
                .hasPathSatisfying("$.detail", v -> v.assertThat().isEqualTo("The PDF is password-protected."));
        assertThat(upload("empty.pdf", new byte[0])).hasStatus(422);

        assertThat(jdbc.sql("SELECT count(*) FROM documents").query(Long.class).single()).isZero();
    }

    @Test
    void rejectsBlankOrOverlongQuestions() {
        assertThat(ask(" ")).hasStatus(400);
        assertThat(ask("x".repeat(1001))).hasStatus(400);
    }

    @Test
    void reportsWhenTheChatModelIsUnavailable() {
        upload("handbook.pdf", TestPdfs.withPages(PAYMENT_TERMS));
        chatModel.fail(new IllegalStateException("429 RESOURCE_EXHAUSTED secret provider details"));

        MvcTestResult result = ask("What are the payment terms?");

        assertThat(result).hasStatus(503).hasHeader("Retry-After", "60").bodyJson()
                .hasPathSatisfying("$.detail", v -> v.assertThat().asString().doesNotContain("RESOURCE_EXHAUSTED"));
    }

    /** Uploads, then processes the queued job straight away (the background workers are off in tests). */
    private MvcTestResult upload(String filename, byte[] content) {
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/pdf", content);
        MvcTestResult result = mvc.post().uri("/api/documents").multipart().file(file).exchange();
        queue.drain();
        return result;
    }

    private MvcTestResult ask(String question) {
        String json = "{\"question\":\"" + question.replace("\"", "\\\"") + "\"}";
        return mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private static String idOf(MvcTestResult upload) {
        String body = new String(upload.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(body);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private static List<Map<String, String>> passages(String userMessage) {
        Matcher m = PASSAGE_HEADER.matcher(userMessage);
        List<Map<String, String>> result = new ArrayList<>();
        while (m.find()) {
            result.add(Map.of("number", m.group(1), "filename", m.group(2), "page", m.group(3), "text", m.group(4)));
        }
        return result;
    }

    private static String passageNumberContaining(String userMessage, String text) {
        return passages(userMessage).stream()
                .filter(p -> p.get("text").contains(text))
                .map(p -> p.get("number"))
                .findFirst()
                .orElse("1");
    }
}
