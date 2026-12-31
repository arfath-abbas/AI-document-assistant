package io.github.arfathabbas.docassist.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

class FallbackChatModelTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2027-01-01T10:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public Instant instant() {
            return now.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    };

    /** Replies with its pieces, or fails after sending {@code failAfter} of them. */
    static class FakeModel implements ChatModel {
        final List<Prompt> prompts = new ArrayList<>();
        List<String> pieces;
        int failAfter = -1;

        FakeModel(String... pieces) {
            this.pieces = List.of(pieces);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            if (failAfter >= 0) {
                throw new IllegalStateException("429 quota used up");
            }
            return response(String.join("", pieces));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.defer(() -> {
                prompts.add(prompt);
                Flux<ChatResponse> out = Flux.fromIterable(pieces).map(FallbackChatModelTest::response);
                return failAfter < 0 ? out
                        : out.take(failAfter).concatWith(Flux.error(new IllegalStateException("429 quota used up")));
            });
        }
    }

    private final FakeModel gemini = new FakeModel("Gem", "ini");
    private final FakeModel groq = new FakeModel("Gr", "oq");
    private final FallbackChatModel model = new FallbackChatModel(gemini, groq, Duration.ofMinutes(1), clock);
    private final Prompt prompt = new Prompt(List.of(new UserMessage("Q")), ChatOptions.builder().model("gemini-x").build());

    @Test
    void usesThePrimaryWhileItWorks() {
        assertThat(text(model.stream(prompt))).isEqualTo("Gemini");
        assertThat(model.call(prompt).getResult().getOutput().getText()).isEqualTo("Gemini");
        assertThat(groq.prompts).isEmpty();
    }

    @Test
    void switchesToTheFallbackWhenThePrimaryFailsBeforeWriting() {
        gemini.failAfter = 0;

        assertThat(text(model.stream(prompt))).isEqualTo("Groq");
        Prompt sent = groq.prompts.getFirst();
        assertThat(sent.getUserMessage().getText()).isEqualTo("Q");
        assertThat(sent.getOptions()).as("not the primary's options (its model name)").isNotSameAs(prompt.getOptions());
        assertThat(sent.getOptions() == null || sent.getOptions().getModel() == null).isTrue();
    }

    @Test
    void doesNotSwitchModelsMidAnswer() {
        gemini.failAfter = 1;

        assertThatThrownBy(() -> text(model.stream(prompt))).hasMessageContaining("quota");
        assertThat(groq.prompts).isEmpty();
    }

    @Test
    void skipsThePrimaryForAWhileAfterItFails() {
        gemini.failAfter = 0;
        assertThat(model.call(prompt).getResult().getOutput().getText()).isEqualTo("Groq");
        gemini.failAfter = -1;

        now.set(now.get().plusSeconds(30));
        assertThat(text(model.stream(prompt))).isEqualTo("Groq");
        assertThat(gemini.prompts).hasSize(1);

        now.set(now.get().plusSeconds(31));
        assertThat(text(model.stream(prompt))).isEqualTo("Gemini");
    }

    @Test
    void offersThePrimarysOptionsSoChatClientBuildsPromptsTheyAccept() {
        ChatOptions own = ChatOptions.builder().model("gemini-x").build();
        ChatModel primary = new FakeModel("x") {
            @Override
            public ChatOptions getOptions() {
                return own;
            }

            @Override
            public ChatOptions getDefaultOptions() {
                return own;
            }
        };
        FallbackChatModel wrapped = new FallbackChatModel(primary, groq, Duration.ofMinutes(1), clock);

        assertThat(wrapped.getOptions()).isSameAs(own);
        assertThat(wrapped.getDefaultOptions()).isSameAs(own);
    }

    @Test
    void withoutAFallbackFailuresGoThrough() {
        gemini.failAfter = 0;
        FallbackChatModel alone = new FallbackChatModel(gemini, null, Duration.ofMinutes(1), clock);

        assertThatThrownBy(() -> alone.call(prompt)).hasMessageContaining("quota");
        assertThatThrownBy(() -> text(alone.stream(prompt))).hasMessageContaining("quota");
    }

    @Test
    void whenBothFailTheFallbacksErrorIsReported() {
        gemini.failAfter = 0;
        groq.failAfter = 0;

        assertThatThrownBy(() -> model.call(prompt)).hasMessageContaining("quota");
        assertThat(groq.prompts).hasSize(1);
    }

    private static String text(Flux<ChatResponse> responses) {
        return String.join("", responses.map(r -> r.getResult().getOutput().getText()).collectList().block());
    }

    static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
