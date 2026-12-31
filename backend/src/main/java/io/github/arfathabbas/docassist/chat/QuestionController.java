package io.github.arfathabbas.docassist.chat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.arfathabbas.docassist.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/questions")
class QuestionController {

    private final AnswerService answers;

    QuestionController(AnswerService answers) {
        this.answers = answers;
    }

    /**
     * @param question    what the user asked
     * @param documentIds optional: only search these documents
     */
    record QuestionRequest(
            @NotBlank @Size(max = 1000) String question,
            @Size(max = 50) List<UUID> documentIds) {

        List<UUID> documentIdsOrAll() {
            return documentIds == null ? List.of() : documentIds;
        }
    }

    /** Answers a question in one reply. Used by scripts and quality measurements. */
    @PostMapping
    Answer ask(@Valid @RequestBody QuestionRequest request) {
        return answers.answer(CurrentUser.require(), request.question().strip(), request.documentIdsOrAll());
    }

    /**
     * Streams the answer as Server-Sent Events: {@code token} events with {@code {"text"}}
     * pieces, then one {@code done} event with the final answer and citations (same shape as
     * {@link #ask}), or one {@code error} event with {@code {"message"}}.
     *
     * <p>A POST, so the browser reads it with {@code fetch} (the built-in {@code EventSource}
     * only does GET and can't send an Authorization header, needed from milestone 4).
     */
    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    Flux<ServerSentEvent<Object>> stream(@Valid @RequestBody QuestionRequest request) {
        return answers.stream(CurrentUser.require(), request.question().strip(), request.documentIdsOrAll())
                .map(event -> ServerSentEvent.builder(data(event)).event(event.name()).build());
    }

    private static Object data(AnswerEvent event) {
        return switch (event) {
            case AnswerEvent.Token token -> Map.of("text", token.text());
            case AnswerEvent.Done done -> done.answer();
            case AnswerEvent.Failed failed -> Map.of("message", failed.message());
        };
    }
}
