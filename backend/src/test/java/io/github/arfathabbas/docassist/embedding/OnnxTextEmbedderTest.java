package io.github.arfathabbas.docassist.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Runs the real model (downloaded once to the cache directory, then reused). */
class OnnxTextEmbedderTest {

    private static OnnxTextEmbedder embedder;

    @BeforeAll
    static void loadModel() {
        String revision = "https://huggingface.co/BAAI/bge-small-en-v1.5/resolve/5c38ec7c405ec4b44b94cc5a9bb96e735b38267a/";
        String dir = System.getenv().getOrDefault("DOCASSIST_MODEL_DIR",
                System.getProperty("user.home") + "/.cache/docassist/models/bge-small-en-v1.5");
        embedder = new OnnxTextEmbedder(new EmbeddingProperties(
                Path.of(dir),
                URI.create(revision + "onnx/model.onnx"),
                "828e1496d7fabb79cfa4dcd84fa38625c0d3d21da474a00f08db0f559940cf35",
                URI.create(revision + "tokenizer.json"),
                "d241a60d5e8f04cc1b2b3e9ef7a4921b27bf526d9f6050ab90f9267a1f9e5c66",
                384, 512, 2, 0,
                "Represent this sentence for searching relevant passages: "));
    }

    @AfterAll
    static void close() throws Exception {
        embedder.close();
    }

    @Test
    void producesUnitLengthVectorsOfTheRightSize() {
        List<float[]> vectors = embedder.embedPassages(List.of("First passage.", "Second, longer passage of text.",
                "Third one, in a second batch."));

        assertThat(vectors).hasSize(3).allSatisfy(v -> {
            assertThat(v).hasSize(384);
            assertThat(length(v)).isCloseTo(1.0, within(1e-4));
        });
    }

    @Test
    void ranksTheMatchingPassageAboveUnrelatedOnes() {
        List<float[]> passages = embedder.embedPassages(List.of(
                "Invoices are due within 45 days of the invoice date.",
                "Green tea leaves are steamed to stop oxidation.",
                "Climbers rest at camps to adjust to thin air."));
        float[] question = embedder.embedQuery("When do I have to pay an invoice?");

        double payment = dot(question, passages.get(0));
        assertThat(payment).isGreaterThan(dot(question, passages.get(1)));
        assertThat(payment).isGreaterThan(dot(question, passages.get(2)));
    }

    @Test
    void sameTextGivesTheSameVectorAloneOrInABatch() {
        float[] alone = embedder.embedPassages(List.of("Short.")).getFirst();
        float[] batched = embedder.embedPassages(List.of("Short.", "A much longer sentence that forces padding.")).getFirst();

        assertThat(dot(alone, batched)).isCloseTo(1.0, within(1e-4));
    }

    @Test
    void cutsOffTextLongerThanTheModelLimit() {
        String huge = "word ".repeat(2_000);

        assertThat(embedder.embedPassages(List.of(huge)).getFirst()).hasSize(384);
    }

    private static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private static double length(float[] v) {
        return Math.sqrt(dot(v, v));
    }
}
