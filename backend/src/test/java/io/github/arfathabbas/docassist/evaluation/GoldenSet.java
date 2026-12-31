package io.github.arfathabbas.docassist.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import tools.jackson.databind.json.JsonMapper;

/**
 * The questions with known answers in {@code eval/golden-set.json} (repo root), and the PDFs
 * they're about. Pages are PDF page numbers, as citations show them.
 */
record GoldenSet(String description, List<Document> documents, List<Question> questions) {

    /** The repo's {@code eval} folder; tests run with {@code backend/} as working directory. */
    static final Path FOLDER = Path.of("..", "eval");

    record Document(String id, String file, String title, String source, String licence) {
        Path path() {
            return FOLDER.resolve(file);
        }
    }

    /**
     * @param document the golden-set id of the document holding the answer; null if none does
     * @param kind     {@code keyword}, {@code paraphrase} or {@code unanswerable}
     */
    record Question(String id, String document, String kind, Set<Integer> pages, String question) {
        boolean answerable() {
            return !"unanswerable".equals(kind);
        }
    }

    static GoldenSet load() {
        try {
            return JsonMapper.builder().build().readValue(Files.readString(FOLDER.resolve("golden-set.json")),
                    GoldenSet.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    List<Question> answerable() {
        return questions.stream().filter(Question::answerable).toList();
    }

    List<Question> unanswerable() {
        return questions.stream().filter(q -> !q.answerable()).toList();
    }
}
