package io.github.arfathabbas.docassist.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for reading and splitting PDFs.
 *
 * @param maxPages     PDFs with more pages are rejected
 * @param targetWords  a passage is closed once it reaches about this many words
 * @param overlapWords about this many words from the end of one passage start the next
 *                     (on the same page), so a sentence near a split is still found
 */
@ConfigurationProperties("docassist.ingestion")
public record IngestionProperties(int maxPages, int targetWords, int overlapWords) {
}
