package io.github.arfathabbas.docassist.chat;

/**
 * What a streamed answer sends, in order: any number of {@link Token}s, then exactly one
 * {@link Done} or {@link Failed}.
 */
public sealed interface AnswerEvent {

    /** SSE event name. */
    String name();

    /** The next piece of answer text, to append to what's shown. */
    record Token(String text) implements AnswerEvent {
        @Override
        public String name() {
            return "token";
        }
    }

    /**
     * The answer is complete. {@code answer} is the final, cleaned text: show it in place of
     * the streamed pieces (they can differ slightly, e.g. spacing around a removed citation).
     */
    record Done(Answer answer) implements AnswerEvent {
        @Override
        public String name() {
            return "done";
        }
    }

    /** The answer couldn't be completed; {@code message} is safe to show to the user. */
    record Failed(String message) implements AnswerEvent {
        @Override
        public String name() {
            return "error";
        }
    }
}
