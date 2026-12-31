package io.github.arfathabbas.docassist.retrieval;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param mode       how passages are found: {@code VECTOR} (meaning only) or {@code HYBRID}
 *                   (meaning plus keywords, merged)
 * @param candidates in hybrid mode, how many passages each of the two searches proposes
 * @param rrfK       the k of Reciprocal Rank Fusion: a passage ranked r-th by a search scores
 *                   1/(k + r) from it; the usual 60 keeps one search's top hit from dominating
 */
@ConfigurationProperties("docassist.retrieval")
public record RetrievalProperties(SearchMode mode, int candidates, int rrfK) {

    public enum SearchMode { VECTOR, HYBRID }
}
