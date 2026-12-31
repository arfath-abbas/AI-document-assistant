package io.github.arfathabbas.docassist.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.ScriptedChatModel;
import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.usage.LimitExceededException.Limit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

/** The free-demo limits: questions per user and per day, one at a time, documents per user. */
@IntegrationTestConfig
class LimitsIntegrationTest {

    private static final String QUESTION = "{\"question\":\"When are invoices due?\"}";
    private static final Instant NOON = Instant.parse("2027-03-10T12:00:00Z");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private UsageStore store;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private LimitProperties limits;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private ScriptedChatModel chatModel;

    private final AtomicReference<Instant> now = new AtomicReference<>(NOON);

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE documents, question_usage, daily_usage CASCADE").update();
        chatModel.reset();
        chatModel.reply(prompt -> "Within 45 days [1].");
    }

    /** An allowance with small limits and a clock the test controls. */
    private QuestionAllowance allowance(int perUser, int perDay) {
        Clock clock = new Clock() {
            @Override
            public Instant instant() {
                return now.get();
            }

            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }
        };
        return new QuestionAllowance(store, new LimitProperties(10, perUser, perDay, Duration.ofMinutes(2)),
                transaction, clock);
    }

    @Test
    void eachUserGetsSoManyQuestionsADayStartingAgainAtMidnightUtc() {
        QuestionAllowance allowance = allowance(2, 100);
        allowance.begin("alice").finish();
        allowance.begin("alice").finish();

        assertThatThrownBy(() -> allowance.begin("alice"))
                .isInstanceOfSatisfying(LimitExceededException.class, e -> {
                    assertThat(e.limit()).isEqualTo(Limit.QUESTIONS_PER_USER);
                    assertThat(e.getMessage()).contains("2 questions today").contains("in about 12 hours");
                    assertThat(e.retryAfter()).contains(Duration.ofHours(12));
                });
        allowance.begin("bob").finish(); // others aren't affected
        assertThat(allowance.askedToday("alice")).isEqualTo(2);

        now.set(Instant.parse("2027-03-11T00:00:01Z"));
        allowance.begin("alice").finish();
        assertThat(allowance.askedToday("alice")).isEqualTo(1);
    }

    @Test
    void everyoneTogetherGetsSoManyQuestionsADay() {
        QuestionAllowance allowance = allowance(10, 3);
        allowance.begin("alice").finish();
        allowance.begin("bob").finish();
        allowance.begin("carol").finish();

        assertThatThrownBy(() -> allowance.begin("dave"))
                .isInstanceOfSatisfying(LimitExceededException.class, e -> {
                    assertThat(e.limit()).isEqualTo(Limit.QUESTIONS_PER_DAY);
                    assertThat(e.getMessage()).contains("used up for everyone");
                });
        assertThat(allowance.usedUpForEveryone()).isTrue();
        assertThat(allowance.askedToday("dave")).as("a refused question isn't counted").isZero();
    }

    @Test
    void theLastQuestionsGoToExactlyAsManyRequestsAsAllowed() throws Exception {
        QuestionAllowance allowance = allowance(100, 3);
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String user = "user-" + i;
            attempts.add(() -> {
                try {
                    allowance.begin(user).finish();
                    return true;
                } catch (LimitExceededException e) {
                    return false;
                }
            });
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            long granted = 0;
            for (Future<Boolean> result : pool.invokeAll(attempts)) {
                granted += result.get() ? 1 : 0;
            }
            assertThat(granted).isEqualTo(3);
        } finally {
            pool.shutdown();
        }
        assertThat(store.questionsAskedByEveryone(LocalDate.of(2027, 3, 10))).isEqualTo(3);
    }

    @Test
    void oneQuestionAtATimeUntilTheAnswerFinishesOrTimesOut() {
        QuestionAllowance allowance = allowance(10, 100);
        QuestionAllowance.Ticket first = allowance.begin("alice");

        assertThatThrownBy(() -> allowance.begin("alice"))
                .isInstanceOfSatisfying(LimitExceededException.class,
                        e -> assertThat(e.limit()).isEqualTo(Limit.ONE_QUESTION_AT_A_TIME));
        first.finish();
        QuestionAllowance.Ticket second = allowance.begin("alice");

        now.set(NOON.plus(Duration.ofMinutes(3))); // its end was never reported
        allowance.begin("alice").finish();
        second.finish(); // late, and harmless
        allowance.begin("alice").finish();
    }

    @Test
    void aQuestionThatCouldNotBeAnsweredIsGivenBack() {
        QuestionAllowance allowance = allowance(1, 1);
        allowance.begin("alice").refund();

        allowance.begin("alice").finish();
        assertThat(allowance.askedToday("alice")).isEqualTo(1);
    }

    @Test
    void theApiSaysWhyAndWhenToTryAgain() {
        uploadAndProcess();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        jdbc.sql("INSERT INTO question_usage (day, owner_id, questions) VALUES (:day, :owner, :n)")
                .param("day", today).param("owner", IntegrationTestConfig.USER)
                .param("n", limits.questionsPerUserPerDay()).update();

        MvcTestResult plain = mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON)
                .content(QUESTION).exchange();
        assertThat(plain).hasStatus(429).bodyJson()
                .hasPathSatisfying("$.limit", v -> v.assertThat().isEqualTo("QUESTIONS_PER_USER"))
                .hasPathSatisfying("$.detail", v -> v.assertThat().asString().contains("after midnight UTC"));
        assertThat(Long.parseLong(plain.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isPositive();

        MvcTestResult streamed = mvc.post().uri("/api/questions/stream").contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON).content(QUESTION).exchange();
        assertThat(streamed).as("refused before streaming starts").hasStatus(429);
        assertThat(chatModel.lastPrompt()).as("the model wasn't asked").isNull();
    }

    @Test
    void onlyQuestionsThatReachTheModelCount() {
        // No documents: answered "not found" without asking the model
        assertThat(mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .hasStatusOk();
        assertThat(usage()).bodyJson().hasPathSatisfying("$.questionsAsked", v -> v.assertThat().isEqualTo(0));

        uploadAndProcess();
        assertThat(mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .hasStatusOk();
        chatModel.fail(new IllegalStateException("model down"));
        assertThat(mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .hasStatus(503);
        assertThat(mvc.post().uri("/api/questions/stream").contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM).content(QUESTION)).hasStatusOk()
                .bodyText().contains("event:error");

        assertThat(usage()).hasStatusOk().bodyJson()
                .hasPathSatisfying("$.questionsAsked", v -> v.assertThat().isEqualTo(1))
                .hasPathSatisfying("$.questionsPerDay", v -> v.assertThat().isEqualTo(limits.questionsPerUserPerDay()))
                .hasPathSatisfying("$.demoQuotaUsedUp", v -> v.assertThat().isEqualTo(false))
                .hasPathSatisfying("$.documents", v -> v.assertThat().isEqualTo(1))
                .hasPathSatisfying("$.documentsMax", v -> v.assertThat().isEqualTo(10));
    }

    @Test
    void eachUserMayKeepSoManyDocuments() {
        for (int i = 0; i < limits.documentsPerUser(); i++) {
            assertThat(upload("doc-" + i + ".pdf")).hasStatus(202);
        }

        MvcTestResult tooMany = upload("one-more.pdf");
        assertThat(tooMany).hasStatus(409).bodyJson()
                .hasPathSatisfying("$.limit", v -> v.assertThat().isEqualTo("DOCUMENTS"))
                .hasPathSatisfying("$.detail", v -> v.assertThat().asString().contains("Remove one"));
        assertThat(tooMany.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isNull();
        assertThat(mvc.post().uri("/api/documents/sample")).hasStatus(409);
        assertThat(jdbc.sql("SELECT count(*) FROM documents").query(Long.class).single())
                .isEqualTo(limits.documentsPerUser());
    }

    private MvcTestResult usage() {
        return mvc.get().uri("/api/usage").exchange();
    }

    private MvcTestResult upload(String name) {
        return mvc.post().uri("/api/documents").multipart()
                .file(new MockMultipartFile("file", name, "application/pdf",
                        TestPdfs.withPages("Invoices are due within 45 days of the invoice date.")))
                .exchange();
    }

    private void uploadAndProcess() {
        assertThat(upload("terms.pdf")).hasStatus(202);
        queue.drain();
    }
}
