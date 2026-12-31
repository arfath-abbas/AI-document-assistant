package io.github.arfathabbas.docassist.usage;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Limits that keep the free demo within its free quotas and storage.
 *
 * @param documentsPerUser       documents one user may have at a time
 * @param questionsPerUserPerDay questions one user may ask per day (UTC)
 * @param questionsPerDay        questions all users together may ask per day; kept below the
 *                               chat models' free daily quotas, so users see a clear message
 *                               instead of errors when they run out
 * @param answerTimeout          after this long an unfinished answer no longer blocks the
 *                               user's next question (in case the end of a stream was missed)
 */
@ConfigurationProperties("docassist.limits")
public record LimitProperties(
        int documentsPerUser,
        int questionsPerUserPerDay,
        int questionsPerDay,
        Duration answerTimeout) {
}
