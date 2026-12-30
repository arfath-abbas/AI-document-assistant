package io.github.arfathabbas.docassist.web;

import io.github.arfathabbas.docassist.chat.AnswerService;
import io.github.arfathabbas.docassist.chat.ChatUnavailableException;
import io.github.arfathabbas.docassist.ingestion.RejectedPdfException;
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

    @ExceptionHandler(RejectedPdfException.class)
    ProblemDetail rejectedPdf(RejectedPdfException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problem.setTitle("PDF not accepted");
        return problem;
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
