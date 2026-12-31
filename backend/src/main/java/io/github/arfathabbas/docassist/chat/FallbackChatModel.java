package io.github.arfathabbas.docassist.chat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * Asks the primary chat model (Gemini) and, if it fails before writing anything, asks the
 * fallback (Groq) instead. Once text has reached the user, a failure isn't hidden: switching
 * models mid-answer would mix two different answers.
 *
 * <p>After the primary fails, it's skipped for a while ({@code cooldown}): it's most likely
 * out of quota or down, and trying it first would only make each user wait for it to fail.
 */
final class FallbackChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(FallbackChatModel.class);

    private final ChatModel primary;
    private final @Nullable ChatModel fallback;
    private final Duration cooldown;
    private final Clock clock;
    private volatile Instant primaryPausedUntil = Instant.MIN;

    FallbackChatModel(ChatModel primary, @Nullable ChatModel fallback, Duration cooldown, Clock clock) {
        this.primary = primary;
        this.fallback = fallback;
        this.cooldown = cooldown;
        this.clock = clock;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        if (fallback == null) {
            return primary.call(prompt);
        }
        if (!primaryPaused()) {
            try {
                return primary.call(prompt);
            } catch (RuntimeException e) {
                pausePrimary(e);
            }
        }
        return fallback.call(forFallback(prompt));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        ChatModel second = fallback;
        if (second == null) {
            return primary.stream(prompt);
        }
        if (primaryPaused()) {
            return second.stream(forFallback(prompt));
        }
        return Flux.defer(() -> {
            AtomicBoolean wrote = new AtomicBoolean();
            return primary.stream(prompt)
                    .doOnNext(response -> {
                        if (hasText(response)) {
                            wrote.set(true);
                        }
                    })
                    .onErrorResume(e -> !wrote.get(), e -> {
                        pausePrimary(e);
                        return second.stream(forFallback(prompt));
                    });
        });
    }

    /**
     * The primary's options: {@code ChatClient} puts them into each prompt, and the primary
     * expects its own options class there.
     */
    @Override
    public ChatOptions getOptions() {
        return primary.getOptions();
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return primary.getDefaultOptions();
    }

    private boolean primaryPaused() {
        return clock.instant().isBefore(primaryPausedUntil);
    }

    private void pausePrimary(Throwable error) {
        primaryPausedUntil = clock.instant().plus(cooldown);
        log.warn("Primary chat model failed ({}); using the fallback for the next {}", error.toString(), cooldown);
    }

    /** The same messages without the primary's options (its model name means nothing to the fallback). */
    private static Prompt forFallback(Prompt prompt) {
        return new Prompt(prompt.getInstructions());
    }

    private static boolean hasText(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return false;
        }
        String text = response.getResult().getOutput().getText();
        return text != null && !text.isEmpty();
    }
}
