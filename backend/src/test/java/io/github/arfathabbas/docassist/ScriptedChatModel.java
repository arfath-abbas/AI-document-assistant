package io.github.arfathabbas.docassist;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * A stand-in for Gemini in tests: replies with whatever the test scripts, and remembers the
 * last prompt so tests can check what the model was given. No network, no quota.
 *
 * <p>When streaming, the reply is sent in small pieces ({@link #pieceLength} characters) so
 * markers like {@code [12]} get split across pieces, as they can with a real model.
 */
public class ScriptedChatModel implements ChatModel {

    private volatile Function<Prompt, String> responder;
    private volatile RuntimeException streamErrorAfterReply;
    private volatile int pieceLength;
    private volatile Prompt lastPrompt;

    public ScriptedChatModel() {
        reset();
    }

    public void reply(Function<Prompt, String> responder) {
        this.responder = responder;
    }

    public void fail(RuntimeException error) {
        this.responder = prompt -> {
            throw error;
        };
    }

    /** When streaming, send the scripted reply and then fail with {@code error}. */
    public void failStreamAfterReply(RuntimeException error) {
        this.streamErrorAfterReply = error;
    }

    public void pieceLength(int length) {
        this.pieceLength = length;
    }

    public Prompt lastPrompt() {
        return lastPrompt;
    }

    public void reset() {
        responder = prompt -> "NOT_FOUND";
        streamErrorAfterReply = null;
        pieceLength = 3;
        lastPrompt = null;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        lastPrompt = prompt;
        return response(responder.apply(prompt));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.defer(() -> {
            lastPrompt = prompt;
            String text = responder.apply(prompt);
            List<ChatResponse> pieces = new ArrayList<>();
            for (int i = 0; i < text.length(); i += pieceLength) {
                pieces.add(response(text.substring(i, Math.min(i + pieceLength, text.length()))));
            }
            Flux<ChatResponse> flux = Flux.fromIterable(pieces);
            RuntimeException error = streamErrorAfterReply;
            return error == null ? flux : flux.concatWith(Flux.error(error));
        });
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
