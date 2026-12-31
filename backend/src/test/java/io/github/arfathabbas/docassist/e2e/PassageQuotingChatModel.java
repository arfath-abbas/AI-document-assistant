package io.github.arfathabbas.docassist.e2e;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

/**
 * A predictable stand-in for Gemini in end-to-end tests: answers by quoting the first
 * sentence of the best passage, cited as {@code [1]}, streamed in small pieces. Questions
 * containing "pineapple" get {@code NOT_FOUND}, so the "not in your documents" path can be
 * tested too. Works on the real prompt, so search, citations and streaming are all real.
 */
class PassageQuotingChatModel implements ChatModel {

    // "[1] (file name, page 3)" then the quoted text; file names may contain brackets themselves
    private static final Pattern FIRST_PASSAGE = Pattern.compile("\\[1] \\(.*?, page \\d+\\)\\n<<<\\n(.*?)\\n>>>",
            Pattern.DOTALL);
    private static final Pattern FIRST_SENTENCE = Pattern.compile("^(.*?[.!?])(\\s|$)", Pattern.DOTALL);
    private static final int PIECE = 8;
    private static final Duration PAUSE = Duration.ofMillis(25);

    @Override
    public ChatResponse call(Prompt prompt) {
        return response(reply(prompt));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        String text = reply(prompt);
        List<String> pieces = new ArrayList<>();
        for (int i = 0; i < text.length(); i += PIECE) {
            pieces.add(text.substring(i, Math.min(text.length(), i + PIECE)));
        }
        return Flux.fromIterable(pieces).delayElements(PAUSE).map(PassageQuotingChatModel::response);
    }

    static String reply(Prompt prompt) {
        String message = prompt.getUserMessage().getText();
        String question = message.substring(message.lastIndexOf("Question:") + 1);
        Matcher passage = FIRST_PASSAGE.matcher(message);
        if (question.toLowerCase(Locale.ROOT).contains("pineapple") || !passage.find()) {
            return "NOT_FOUND";
        }
        String text = passage.group(1).replaceAll("\\s+", " ").strip();
        Matcher sentence = FIRST_SENTENCE.matcher(text);
        String quote = sentence.find() ? sentence.group(1) : text;
        return "According to your document: " + quote + " [1]";
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
