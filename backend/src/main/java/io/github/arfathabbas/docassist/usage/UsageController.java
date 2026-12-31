package io.github.arfathabbas.docassist.usage;

import java.time.Instant;

import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the user has used of the free demo's limits, so the UI can show what's left. */
@RestController
@RequestMapping("/api/usage")
@Tag(name = "Usage", description = "What the user has used of the free demo's limits")
class UsageController {

    /**
     * @param questionsAsked     questions the user asked today (UTC)
     * @param questionsPerDay    the most they may ask per day
     * @param demoQuotaUsedUp    everyone together has used up today's questions
     * @param documents          documents the user has
     * @param documentsMax       the most they may have
     * @param resetsAt           when the daily counts start again
     */
    record Usage(int questionsAsked, int questionsPerDay, boolean demoQuotaUsedUp, int documents, int documentsMax,
            Instant resetsAt) {
    }

    private final QuestionAllowance questions;
    private final DocumentStore documents;
    private final LimitProperties limits;

    UsageController(QuestionAllowance questions, DocumentStore documents, LimitProperties limits) {
        this.questions = questions;
        this.documents = documents;
        this.limits = limits;
    }

    @Operation(summary = "Today's usage and the limits")
    @GetMapping
    Usage usage() {
        String user = CurrentUser.require();
        return new Usage(questions.askedToday(user), limits.questionsPerUserPerDay(), questions.usedUpForEveryone(),
                documents.count(user), limits.documentsPerUser(), questions.nextReset());
    }
}
