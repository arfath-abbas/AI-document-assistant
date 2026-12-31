package io.github.arfathabbas.docassist.chat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.arfathabbas.docassist.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Questions", description = "Answers from the user's documents, with citations")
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
    @Operation(summary = "Ask a question (one reply)", description = "For scripts. 429 when a question limit is reached, 503 when the answer service is unavailable.")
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
    @Operation(summary = "Ask a question (streamed)", description = "Server-Sent Events: 'token' events {text}, then one 'done' event (same JSON as the one-reply answer) or one 'error' event {message}. Limits are checked before streaming starts (429 problem details).")
    @ApiResponse(responseCode = "200", description = "The event stream",
            content = @Content(mediaType = "text/event-stream", schema = @Schema(type = "string")))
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
