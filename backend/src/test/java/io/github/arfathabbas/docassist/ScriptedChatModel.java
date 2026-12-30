package io.github.arfathabbas.docassist;

import java.util.List;
import java.util.function.Function;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * A stand-in for Gemini in tests: replies with whatever the test scripts, and remembers the
 * last prompt so tests can check what the model was given. No network, no quota.
 */
public class ScriptedChatModel implements ChatModel {

    private volatile Function<Prompt, String> responder = prompt -> "NOT_FOUND";
    private volatile Prompt lastPrompt;

    public void reply(Function<Prompt, String> responder) {
        this.responder = responder;
    }

    public void fail(RuntimeException error) {
        this.responder = prompt -> {
            throw error;
        };
    }

    public Prompt lastPrompt() {
        return lastPrompt;
    }

    public void reset() {
        responder = prompt -> "NOT_FOUND";
        lastPrompt = null;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        lastPrompt = prompt;
        String text = responder.apply(prompt);
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
