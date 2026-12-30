package io.github.arfathabbas.docassist.ingestion;

/** The uploaded file can't be used; the message is safe to show to the user. */
public class RejectedPdfException extends RuntimeException {

    public RejectedPdfException(String message) {
        super(message);
    }

    public RejectedPdfException(String message, Throwable cause) {
        super(message, cause);
    }
}
