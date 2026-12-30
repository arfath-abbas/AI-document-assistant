package io.github.arfathabbas.docassist.embedding;

import java.util.List;

/**
 * Turns text into embeddings: lists of numbers where texts with similar meaning get similar
 * numbers. Questions and passages are embedded slightly differently (the model expects a
 * prefix on questions), so they have separate methods.
 */
public interface TextEmbedder {

    /** Embeds document passages, in order. Each result has length {@link #dimensions()}. */
    List<float[]> embedPassages(List<String> passages);

    /** Embeds one search question. */
    float[] embedQuery(String query);

    int dimensions();
}
