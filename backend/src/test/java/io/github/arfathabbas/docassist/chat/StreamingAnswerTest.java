package io.github.arfathabbas.docassist.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class StreamingAnswerTest {

    private static StreamingAnswer answer() {
        return new StreamingAnswer(2, reply -> new Answer(true, CitationParser.parse(reply, 2).text(), List.of()));
    }

    @Test
    void streamsTokensThenTheCleanedFinalAnswer() {
        List<AnswerEvent> events = run(answer(), "The fee", " is 2% [", "1] [7].");

        assertThat(tokens(events)).isEqualTo("The fee is 2% [1] .");
        assertThat(events.getLast()).isEqualTo(new AnswerEvent.Done(new Answer(true, "The fee is 2% [1].", List.of())));
    }

    @Test
    void neverShowsTheNotFoundCodeWord() {
        List<AnswerEvent> events = run(answer(), "NOT", "_FOU", "ND");

        assertThat(events).containsExactly(new AnswerEvent.Done(Answer.notFound()));
    }

    @Test
    void treatsAnEmptyReplyAsNotFound() {
        assertThat(run(answer(), "  ", "\n")).containsExactly(new AnswerEvent.Done(Answer.notFound()));
    }

    @Test
    void startsStreamingOnceTheReplyCannotBeNotFound() {
        StreamingAnswer answer = answer();

        assertThat(answer.accept("N")).isEmpty();
        assertThat(answer.accept("o, the")).containsExactly(new AnswerEvent.Token("No, the"));
        assertThat(answer.accept(" fee")).containsExactly(new AnswerEvent.Token(" fee"));
    }

    @Test
    void shortRepliesAreStillDeliveredAtTheEnd() {
        List<AnswerEvent> events = run(answer(), "N");

        assertThat(tokens(events)).isEqualTo("N");
        assertThat(events.getLast()).isInstanceOf(AnswerEvent.Done.class);
    }

    private static List<AnswerEvent> run(StreamingAnswer answer, String... pieces) {
        List<AnswerEvent> events = new ArrayList<>();
        for (String piece : pieces) {
            events.addAll(answer.accept(piece));
        }
        events.addAll(answer.finish());
        return events;
    }

    private static String tokens(List<AnswerEvent> events) {
        StringBuilder text = new StringBuilder();
        events.stream().filter(e -> e instanceof AnswerEvent.Token)
                .forEach(e -> text.append(((AnswerEvent.Token) e).text()));
        return text.toString();
    }
}
