package io.github.arfathabbas.docassist.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.function.Supplier;

import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.TestcontainersConfiguration;
import io.github.arfathabbas.docassist.chat.Answer;
import io.github.arfathabbas.docassist.chat.AnswerEvent;
import io.github.arfathabbas.docassist.chat.AnswerService;
import io.github.arfathabbas.docassist.chat.ChatProperties;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.ingestion.IngestionService;
import io.github.arfathabbas.docassist.retrieval.PassageSearch;
import io.github.arfathabbas.docassist.retrieval.RetrievedPassage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.FactCheckingEvaluator;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.Evaluator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Asks the real chat model (Gemini) every golden-set question and grades the answers. Uses
 * API quota (about 175 calls), so it only runs when asked for:
 *
 * <pre>
 * ./mvnw test -Dtest=AnswerEvaluationIntegrationTest -Ddocassist.eval.answers=true
 * </pre>
 *
 * with {@code GEMINI_API_KEY} set. Calls are spaced {@code -Ddocassist.eval.pause-seconds} apart
 * (default 4 s, i.e. 15 a minute) to stay inside the free tier's per-minute limit.
 *
 * <p>Writes {@code target/evaluation/answers.md}. Measured:
 * <ul>
 * <li>answered: the model gave an answer (not "not found") to an answerable question;</li>
 * <li>cites the right page: the answer cites at least one passage from an expected page;</li>
 * <li>supported / relevant: the same model, as judge, says every claim is backed by the
 * passages it was given (Spring AI {@link FactCheckingEvaluator}) and the answer fits the
 * question and passages ({@link RelevancyEvaluator});</li>
 * <li>declined: an unanswerable question got "not found";</li>
 * <li>first text / full answer: time until the user sees the first words, and until the
 * answer is complete, as the streaming endpoint delivers them.</li>
 * </ul>
 */
@Tag("answer-quality")
@EnabledIfSystemProperty(named = "docassist.eval.answers", matches = "true")
@SpringBootTest(properties = {"docassist.ingestion.workers=0", "docassist.ingestion.retry-delay=0s",
        "docassist.limits.questions-per-user-per-day=10000", "docassist.limits.questions-per-day=100000",
        "docassist.cleanup.enabled=false"})
@ImportTestcontainers(TestcontainersConfiguration.class)
@Import(QueueDrainer.Config.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnswerEvaluationIntegrationTest {

    /** Floors; below these the run fails (after writing the report). */
    static final double MIN_RIGHT_CITATION = 0.80;
    static final double MIN_DECLINED = 0.80;

    private static final Duration PAUSE = Duration.ofSeconds(Long.getLong("docassist.eval.pause-seconds", 4));
    /** {@code -Ddocassist.eval.only=irs-01,ftc-16} re-checks just those questions. */
    private static final Set<String> ONLY = Arrays.stream(System.getProperty("docassist.eval.only", "").split(","))
            .map(String::strip).filter(id -> !id.isEmpty()).collect(Collectors.toSet());
    private static final int TRIES = 4;
    private static final Duration RETRY_WAIT = Duration.ofSeconds(30);

    // The evaluators accept only an exact "yes", so ask for nothing but that word
    private static final String FACT_CHECK_PROMPT = """
            Evaluate whether or not the following claim is supported by the provided document.
            Reply with only the single word "yes" if the claim is supported, or "no" if it is \
            not. No punctuation or explanation.

            Document:
            {document}

            Claim:
            {claim}
            """;
    private static final String RELEVANCY_PROMPT = """
            Your task is to evaluate if the response for the query is in line with the context \
            information provided.

            Reply with only the single word YES if the response for the query is in line with \
            the context information, otherwise NO. No punctuation or explanation.

            Query:
            {query}

            Response:
            {response}

            Context:
            {context}
            """;

    private static final Logger log = LoggerFactory.getLogger(AnswerEvaluationIntegrationTest.class);

    @Autowired
    private IngestionService ingestion;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private DocumentStore documents;

    @Autowired
    private PassageSearch search;

    @Autowired
    private AnswerService answers;

    @Autowired
    private ChatProperties chat;

    @Autowired
    private ChatClient.Builder judgeClient;

    @Autowired
    private JdbcClient jdbc;

    private GoldenSet golden;
    private Map<String, UUID> documentIds;
    private Evaluator factCheck;
    private Evaluator relevancy;

    /**
     * @param firstTextMs null when no text was streamed (a "not found" reply)
     * @param supported   null when not judged (no answer)
     */
    record Result(GoldenSet.Question question, Answer answer, Long firstTextMs, long totalMs, boolean rightPage,
            Boolean supported, Boolean relevant) {
    }

    @BeforeAll
    void ingestTheGoldenDocuments() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        golden = GoldenSet.load();
        documentIds = GoldenDocuments.ingest(golden, ingestion, queue, documents);
        factCheck = FactCheckingEvaluator.builder(judgeClient).evaluationPrompt(FACT_CHECK_PROMPT).build();
        relevancy = RelevancyEvaluator.builder().chatClientBuilder(judgeClient)
                .promptTemplate(new PromptTemplate(RELEVANCY_PROMPT)).build();
    }

    @Test
    void answersAreGroundedCitedAndDeclinedWhenUnknown() throws IOException {
        long start = System.nanoTime();
        List<Result> results = new ArrayList<>();
        for (GoldenSet.Question question : golden.questions()) {
            if (!ONLY.isEmpty() && !ONLY.contains(question.id())) {
                continue;
            }
            Result result = evaluate(question);
            results.add(result);
            log.info("{}: found={} rightPage={} supported={} relevant={} firstText={}ms total={}ms",
                    question.id(), result.answer().found(), result.rightPage(), result.supported(),
                    result.relevant(), result.firstTextMs(), result.totalMs());
        }
        Duration took = Duration.ofNanos(System.nanoTime() - start);

        String report = report(results, took);
        Path file = Path.of("target", "evaluation", "answers.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, report);
        log.info("Answer evaluation (also in {}):\n{}", file.toAbsolutePath(), report);

        if (!ONLY.isEmpty()) {
            return; // a spot check, not a measurement
        }
        List<Result> answerable = results.stream().filter(r -> r.question().answerable()).toList();
        List<Result> unanswerable = results.stream().filter(r -> !r.question().answerable()).toList();
        assertThat(share(answerable, Result::rightPage)).as("answers citing an expected page")
                .isGreaterThanOrEqualTo(MIN_RIGHT_CITATION);
        assertThat(share(unanswerable, r -> !r.answer().found())).as("unanswerable questions declined")
                .isGreaterThanOrEqualTo(MIN_DECLINED);
    }

    private Result evaluate(GoldenSet.Question question) {
        Timed timed = withRetries(question.id(), () -> ask(question.question()));
        Answer answer = timed.answer();
        boolean rightPage = false;
        Boolean supported = null;
        Boolean relevant = null;
        if (answer.found()) {
            UUID expectedDocument = question.answerable() ? documentIds.get(question.document()) : null;
            rightPage = answer.citations().stream()
                    .anyMatch(c -> c.documentId().equals(expectedDocument) && question.pages().contains(c.page()));
            // The same passages the model was given (search is deterministic)
            List<Document> passages = search.search(GoldenDocuments.USER, question.question(), List.of(), chat.topK())
                    .stream().map(AnswerEvaluationIntegrationTest::document).toList();
            String claim = answer.answer().replaceAll("\\s*\\[\\d+]", "");
            supported = withRetries(question.id() + " fact check",
                    () -> factCheck.evaluate(new EvaluationRequest(passages, claim)).isPass());
            relevant = withRetries(question.id() + " relevancy",
                    () -> relevancy.evaluate(new EvaluationRequest(question.question(), passages, claim)).isPass());
        }
        return new Result(question, answer, timed.firstTextMs(), timed.totalMs(), rightPage, supported, relevant);
    }

    private record Timed(Answer answer, Long firstTextMs, long totalMs) {
    }

    /** Asks through the streaming path the browser uses, timing it as the user would see it. */
    private Timed ask(String question) {
        long start = System.nanoTime();
        Long firstText = null;
        int pieces = 0;
        Answer answer = null;
        for (AnswerEvent event : answers.stream(GoldenDocuments.USER, question, List.of()).toIterable()) {
            switch (event) {
                case AnswerEvent.Token token -> {
                    if (pieces++ == 0) {
                        firstText = millisSince(start);
                    }
                }
                case AnswerEvent.Done done -> answer = done.answer();
                case AnswerEvent.Failed failed -> throw new IllegalStateException(failed.message());
            }
        }
        if (answer == null) {
            throw new IllegalStateException("Stream ended without an answer");
        }
        log.info("Answer arrived in {} streamed pieces", pieces);
        return new Timed(answer, firstText, millisSince(start));
    }

    /** Spaces calls out and waits out rate limits ("busy"/429) instead of failing the whole run. */
    private static <T> T withRetries(String what, Supplier<T> call) {
        for (int attempt = 1; ; attempt++) {
            pause(PAUSE);
            try {
                return call.get();
            } catch (RuntimeException e) {
                if (attempt == TRIES) {
                    throw e;
                }
                log.warn("{} failed (try {} of {}), waiting {}: {}", what, attempt, TRIES, RETRY_WAIT, e.toString());
                pause(RETRY_WAIT);
            }
        }
    }

    private static Document document(RetrievedPassage passage) {
        return new Document(passage.text());
    }

    private static long millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static double share(List<Result> results, Predicate<Result> which) {
        return results.isEmpty() ? 0 : results.stream().filter(which).count() / (double) results.size();
    }

    private static String report(List<Result> results, Duration took) {
        List<Result> answerable = results.stream().filter(r -> r.question().answerable()).toList();
        List<Result> unanswerable = results.stream().filter(r -> !r.question().answerable()).toList();
        List<Result> answered = answerable.stream().filter(r -> r.answer().found()).toList();
        List<Result> judged = results.stream().filter(r -> r.supported() != null).toList();

        StringBuilder md = new StringBuilder();
        md.append("| Measure | Result |\n|---|---|\n");
        line(md, "Answerable questions answered", answered.size(), answerable.size());
        line(md, "Answers citing an expected page (of answerable)",
                answerable.stream().filter(Result::rightPage).count(), answerable.size());
        line(md, "Answers supported by their passages (judge)",
                judged.stream().filter(r -> r.supported()).count(), judged.size());
        line(md, "Answers relevant to the question (judge)",
                judged.stream().filter(r -> r.relevant()).count(), judged.size());
        line(md, "Unanswerable questions declined",
                unanswerable.stream().filter(r -> !r.answer().found()).count(), unanswerable.size());

        List<Long> firstText = answered.stream().map(Result::firstTextMs).filter(t -> t != null).sorted().toList();
        List<Long> total = answered.stream().map(Result::totalMs).sorted().toList();
        md.append("\n| Time (answered questions) | p50 | p95 |\n|---|---|---|\n");
        md.append("| First text shown | ").append(seconds(percentile(firstText, 50))).append(" | ")
                .append(seconds(percentile(firstText, 95))).append(" |\n");
        md.append("| Full answer | ").append(seconds(percentile(total, 50))).append(" | ")
                .append(seconds(percentile(total, 95))).append(" |\n");
        md.append("\nRun took ").append(took.toMinutes()).append(" min, including pauses between calls.\n");

        md.append("\nNot right:\n");
        for (Result r : results) {
            boolean ok = r.question().answerable()
                    ? r.rightPage() && Boolean.TRUE.equals(r.supported()) && Boolean.TRUE.equals(r.relevant())
                    : !r.answer().found();
            if (ok) {
                continue;
            }
            md.append("- ").append(r.question().id()).append(' ').append(r.question().question());
            if (!r.answer().found()) {
                md.append(": not found");
            } else {
                md.append(": cited ").append(r.answer().citations().stream().map(c -> c.filename() + " p" + c.page()).toList())
                        .append(r.question().answerable() ? ", expected " + r.question().pages() : "")
                        .append(", supported ").append(r.supported()).append(", relevant ").append(r.relevant())
                        .append("\n  > ").append(r.answer().answer().replace('\n', ' '));
            }
            md.append('\n');
        }
        return md.toString();
    }

    private static void line(StringBuilder md, String label, long count, int of) {
        md.append("| ").append(label).append(" | ").append(count).append(" / ").append(of).append(" (")
                .append(of == 0 ? "-" : String.format(Locale.ROOT, "%.0f%%", 100.0 * count / of)).append(") |\n");
    }

    /** Nearest-rank percentile of sorted values. */
    private static long percentile(List<Long> sorted, int p) {
        if (sorted.isEmpty()) {
            return 0;
        }
        int rank = (int) Math.ceil(p / 100.0 * sorted.size());
        return sorted.get(Math.max(0, rank - 1));
    }

    private static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f s", millis / 1000.0);
    }
}
