package io.github.arfathabbas.docassist.accounts;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Deleting the data of users who stopped using the demo (it shares free storage).
 *
 * @param enabled       run the clean-up on a schedule (off in tests, which call it directly)
 * @param inactiveAfter a user's documents are deleted after this long without using the app
 * @param interval      how often to look for such users
 */
@ConfigurationProperties("docassist.cleanup")
public record CleanupProperties(boolean enabled, Duration inactiveAfter, Duration interval) {
}
