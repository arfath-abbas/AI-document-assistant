package io.github.arfathabbas.docassist.chat;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param topK     passages given to the model per question
 * @param fallback the second chat model, used when the first (Gemini) fails
 */
@ConfigurationProperties("docassist.chat")
public record ChatProperties(int topK, Fallback fallback) {

    public ChatProperties {
        if (fallback == null) {
            fallback = new Fallback(null, null, null, Duration.ofMinutes(1), Duration.ofSeconds(60));
        }
    }

    /**
     * An OpenAI-compatible chat API (Groq's free tier by default).
     *
     * @param apiKey          leave empty to run on the first model only
     * @param baseUrl         the API's address, up to and including {@code /v1}
     * @param model           the model's name at that provider
     * @param primaryCooldown after the first model fails, questions go straight to this one
     *                        for this long (it's probably out of quota or down), instead of
     *                        making every user wait for the first one to fail again
     * @param timeout         how long to wait for this model's reply
     */
    public record Fallback(String apiKey, String baseUrl, String model, Duration primaryCooldown, Duration timeout) {

        public boolean enabled() {
            return apiKey != null && !apiKey.isBlank();
        }
    }
}
