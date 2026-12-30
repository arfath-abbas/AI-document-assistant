package io.github.arfathabbas.docassist.chat;

/** The chat model couldn't be reached or refused the request (e.g. free quota used up). */
public class ChatUnavailableException extends RuntimeException {

    public ChatUnavailableException(Throwable cause) {
        super("Chat model unavailable", cause);
    }
}
