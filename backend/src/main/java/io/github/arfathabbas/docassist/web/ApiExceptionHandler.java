package io.github.arfathabbas.docassist.web;

import io.github.arfathabbas.docassist.chat.AnswerService;
import io.github.arfathabbas.docassist.chat.ChatUnavailableException;
import io.github.arfathabbas.docassist.ingestion.RejectedPdfException;
import io.github.arfathabbas.docassist.storage.StorageException;
import io.github.arfathabbas.docassist.usage.LimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns errors into RFC 9457 "problem detail" JSON. Messages are written for the user; no
 * internal details (stack traces, provider errors) are sent to the browser.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(RejectedPdfException.class)
    ProblemDetail rejectedPdf(RejectedPdfException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problem.setTitle("PDF not accepted");
        return problem;
    }

    /**
     * 429 for "not now" limits (questions; try again later), 409 for "not until you change
     * something" (too many documents). {@code limit} says which, for the client.
     */
    @ExceptionHandler(LimitExceededException.class)
    ResponseEntity<ProblemDetail> limitReached(LimitExceededException e) {
        HttpStatus status = e.limit() == LimitExceededException.Limit.DOCUMENTS
                ? HttpStatus.CONFLICT
                : HttpStatus.TOO_MANY_REQUESTS;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setTitle("Free demo limit reached");
        problem.setProperty("limit", e.limit().name());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
        e.retryAfter().ifPresent(wait -> response.header(HttpHeaders.RETRY_AFTER,
                String.valueOf(Math.max(1, wait.toSeconds()))));
        return response.body(problem);
    }

    @ExceptionHandler(StorageException.class)
    ResponseEntity<ProblemDetail> storageUnavailable(StorageException e) {
        log.warn("File storage failed: {}", e.toString());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The file can't be fetched right now. Please try again in a minute.");
        problem.setTitle("File storage unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "60")
                .body(problem);
    }

    @ExceptionHandler(ChatUnavailableException.class)
    ResponseEntity<ProblemDetail> chatUnavailable(ChatUnavailableException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                AnswerService.UNAVAILABLE_MESSAGE);
        problem.setTitle("Answer service unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "60")
                .body(problem);
    }
}
