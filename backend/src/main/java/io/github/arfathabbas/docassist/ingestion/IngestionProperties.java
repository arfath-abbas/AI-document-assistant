package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for reading, splitting and queueing PDFs.
 *
 * @param maxPages     PDFs with more pages are rejected
 * @param targetWords  a passage is closed once it reaches about this many words
 * @param overlapWords about this many words from the end of one passage start the next
 *                     (on the same page), so a sentence near a split is still found
 * @param workers      background threads processing uploads (embedding is CPU-heavy, so keep
 *                     this at 1–2 on a small server); 0 turns processing off (used in tests)
 * @param pollInterval how often idle workers look for new jobs
 * @param lease        how long a worker owns a job before another may take it over; the
 *                     worker renews it while it works, so this only matters if it crashed
 * @param maxAttempts  tries before a job that keeps failing on temporary errors gives up
 * @param retryDelay   wait before the first retry; doubles on each further try
 * @param removeRepeatedLines drop running headers and footers before splitting (see RepeatedLineRemover)
 */
@ConfigurationProperties("docassist.ingestion")
public record IngestionProperties(
        int maxPages,
        int targetWords,
        int overlapWords,
        int workers,
        Duration pollInterval,
        Duration lease,
        int maxAttempts,
        Duration retryDelay,
        boolean removeRepeatedLines) {
}
