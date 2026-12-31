package io.github.arfathabbas.docassist.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.QueueDrainer;
import io.github.arfathabbas.docassist.chat.ChatProperties;
import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.ingestion.IngestionService;
import io.github.arfathabbas.docassist.retrieval.PassageSearch;
import io.github.arfathabbas.docassist.retrieval.RetrievalProperties;
import io.github.arfathabbas.docassist.retrieval.RetrievalProperties.SearchMode;
import io.github.arfathabbas.docassist.retrieval.RetrievedPassage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Measures how often search finds the page that answers each golden-set question, for both
 * search modes, with the real embedding model and database. Costs no API quota, so it runs in
 * CI on every push and fails the build if the configured mode gets worse than the agreed floor.
 *
 * <p>Writes {@code target/evaluation/retrieval.md}. Metrics, over the answerable questions:
 * <ul>
 * <li>hit@k: share of questions where an expected page is among the top k passages (k = 6
 * is what the chat model gets);</li>
 * <li>MRR: mean of 1/rank of the first passage on an expected page (0 if not in the top k).</li>
 * </ul>
 */
@IntegrationTestConfig
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RetrievalEvaluationIntegrationTest {

    /** The configured mode must find the right page in the top 6 for at least this share. */
    static final double MIN_HIT_AT_K = 0.80;

    private static final Logger log = LoggerFactory.getLogger(RetrievalEvaluationIntegrationTest.class);

    @Autowired
    private IngestionService ingestion;

    @Autowired
    private QueueDrainer queue;

    @Autowired
    private DocumentStore documents;

    @Autowired
    private PassageSearch search;

    @Autowired
    private RetrievalProperties retrieval;

    @Autowired
    private ChatProperties chat;

    @Autowired
    private JdbcClient jdbc;

    private GoldenSet golden;
    private Map<String, UUID> documentIds;

    record Result(GoldenSet.Question question, int rank, List<Integer> pagesFound) {
        boolean hitWithin(int k) {
            return rank > 0 && rank <= k;
        }
    }

    record Metrics(int questions, double hit1, double hit3, double hitK, double mrr) {
    }

    @BeforeAll
    void ingestTheGoldenDocuments() {
        jdbc.sql("TRUNCATE documents CASCADE").update();
        golden = GoldenSet.load();
        long start = System.nanoTime();
        documentIds = GoldenDocuments.ingest(golden, ingestion, queue, documents);
        log.info("Golden documents ingested in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    @Test
    void findsTheAnsweringPageForMostQuestions() throws IOException {
        int k = chat.topK();
        Map<SearchMode, List<Result>> results = new EnumMap<>(SearchMode.class);
        for (SearchMode mode : SearchMode.values()) {
            List<Result> list = new ArrayList<>();
            for (GoldenSet.Question question : golden.answerable()) {
                list.add(evaluate(question, k, mode));
            }
            results.put(mode, list);
        }

        String report = report(results, k);
        Path file = Path.of("target", "evaluation", "retrieval.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, report);
        log.info("Retrieval evaluation (also in {}):\n{}", file.toAbsolutePath(), report);

        Metrics configured = metrics(results.get(retrieval.mode()), q -> true, k);
        assertThat(configured.hitK())
                .as("hit@%d of the configured %s search (see %s)", k, retrieval.mode(), file)
                .isGreaterThanOrEqualTo(MIN_HIT_AT_K);
    }

    private Result evaluate(GoldenSet.Question question, int k, SearchMode mode) {
        UUID expectedDocument = documentIds.get(question.document());
        List<RetrievedPassage> found = search.search(GoldenDocuments.USER, question.question(), List.of(), k, mode);
        int rank = 0;
        for (int i = 0; i < found.size(); i++) {
            RetrievedPassage passage = found.get(i);
            if (passage.documentId().equals(expectedDocument) && question.pages().contains(passage.page())) {
                rank = i + 1;
                break;
            }
        }
        List<Integer> pages = found.stream()
                .map(p -> p.documentId().equals(expectedDocument) ? p.page() : -p.page())
                .toList();
        return new Result(question, rank, pages);
    }

    private static Metrics metrics(List<Result> results, Predicate<GoldenSet.Question> which, int k) {
        List<Result> selected = results.stream().filter(r -> which.test(r.question())).toList();
        int n = selected.size();
        if (n == 0) {
            return new Metrics(0, 0, 0, 0, 0);
        }
        double hit1 = selected.stream().filter(r -> r.hitWithin(1)).count() / (double) n;
        double hit3 = selected.stream().filter(r -> r.hitWithin(3)).count() / (double) n;
        double hitK = selected.stream().filter(r -> r.hitWithin(k)).count() / (double) n;
        double mrr = selected.stream().mapToDouble(r -> r.rank() > 0 ? 1.0 / r.rank() : 0).sum() / n;
        return new Metrics(n, hit1, hit3, hitK, mrr);
    }

    private String report(Map<SearchMode, List<Result>> results, int k) {
        StringBuilder md = new StringBuilder();
        md.append("| Search | Questions | hit@1 | hit@3 | hit@").append(k).append(" | MRR |\n");
        md.append("|---|---|---|---|---|---|\n");
        for (SearchMode mode : SearchMode.values()) {
            row(md, mode.name().toLowerCase(Locale.ROOT) + ", all", metrics(results.get(mode), q -> true, k));
            row(md, mode.name().toLowerCase(Locale.ROOT) + ", exact terms",
                    metrics(results.get(mode), q -> "keyword".equals(q.kind()), k));
            row(md, mode.name().toLowerCase(Locale.ROOT) + ", reworded",
                    metrics(results.get(mode), q -> "paraphrase".equals(q.kind()), k));
        }
        md.append("\nConfigured mode: ").append(retrieval.mode()).append(". Floor for hit@").append(k)
                .append(": ").append(percent(MIN_HIT_AT_K)).append(".\n");
        for (SearchMode mode : SearchMode.values()) {
            md.append("\nMissed by ").append(mode.name().toLowerCase(Locale.ROOT))
                    .append(" (pages found; negative = another document):\n");
            results.get(mode).stream().filter(r -> !r.hitWithin(k)).forEach(r -> md.append("- ")
                    .append(r.question().id()).append(" ").append(r.question().question()).append(" expected ")
                    .append(r.question().pages()).append(", found ").append(r.pagesFound()).append('\n'));
        }
        return md.toString();
    }

    private static void row(StringBuilder md, String label, Metrics m) {
        md.append("| ").append(label).append(" | ").append(m.questions()).append(" | ").append(percent(m.hit1()))
                .append(" | ").append(percent(m.hit3())).append(" | ").append(percent(m.hitK())).append(" | ")
                .append(String.format(Locale.ROOT, "%.2f", m.mrr())).append(" |\n");
    }

    private static String percent(double share) {
        return String.format(Locale.ROOT, "%.0f%%", share * 100);
    }
}
