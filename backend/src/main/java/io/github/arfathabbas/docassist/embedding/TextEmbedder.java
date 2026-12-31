package io.github.arfathabbas.docassist.embedding;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Turns text into embeddings: lists of numbers where texts with similar meaning get similar
 * numbers. Questions and passages are embedded slightly differently (the model expects a
 * prefix on questions), so they have separate methods.
 */
public interface TextEmbedder {

    /**
     * Embeds document passages, in order. Each result has length {@link #dimensions()}.
     *
     * @param progress called with the number of passages embedded so far, after each batch
     */
    List<float[]> embedPassages(List<String> passages, IntConsumer progress);

    default List<float[]> embedPassages(List<String> passages) {
        return embedPassages(passages, done -> { });
    }

    /** Embeds one search question. */
    float[] embedQuery(String query);

    int dimensions();
}
