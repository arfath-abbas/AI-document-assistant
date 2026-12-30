package io.github.arfathabbas.docassist.chat;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
    }

    /** Answers a question from the uploaded documents (not streamed yet; milestone 2). */
    @PostMapping
    Answer ask(@Valid @RequestBody QuestionRequest request) {
        List<UUID> documentIds = request.documentIds() == null ? List.of() : request.documentIds();
        return answers.answer(request.question().strip(), documentIds);
    }
}
