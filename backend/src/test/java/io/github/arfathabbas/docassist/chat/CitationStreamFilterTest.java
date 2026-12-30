package io.github.arfathabbas.docassist.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class CitationStreamFilterTest {

    @Test
    void passesPlainTextStraightThrough() {
        CitationStreamFilter filter = new CitationStreamFilter(3);

        assertThat(filter.push("Hello ")).isEqualTo("Hello ");
        assertThat(filter.push("world.")).isEqualTo("world.");
        assertThat(filter.flush()).isEmpty();
    }

    @Test
    void holdsBackAMarkerUntilItIsComplete() {
        CitationStreamFilter filter = new CitationStreamFilter(3);

        assertThat(filter.push("Due in 45 days [")).isEqualTo("Due in 45 days ");
        assertThat(filter.push("2")).isEmpty();
        assertThat(filter.push("]. Next")).isEqualTo("[2]. Next");
    }

    @Test
    void neverShowsMadeUpNumbersEvenWhenSplit() {
        assertThat(feed(new CitationStreamFilter(3), "Fact [", "1", "2", "]", " and [", "2, 9", "] end."))
                .isEqualTo("Fact  and [2] end.");
    }

    @Test
    void releasesBracketsThatAreNotMarkers() {
        CitationStreamFilter filter = new CitationStreamFilter(3);

        assertThat(filter.push("See [no")).isEqualTo("See [no");
        assertThat(feed(new CitationStreamFilter(3), "x [", "  ", "a]")).isEqualTo("x [  a]");
    }

    @Test
    void flushesAnUnfinishedBracketAtTheEnd() {
        CitationStreamFilter filter = new CitationStreamFilter(3);

        assertThat(filter.push("Trailing [1")).isEqualTo("Trailing ");
        assertThat(filter.flush()).isEqualTo("[1");
    }

    @Test
    void doesNotHoldBackForeverOnALongBracket() {
        CitationStreamFilter filter = new CitationStreamFilter(3);

        String out = filter.push("[" + "1 ".repeat(20));

        assertThat(out).startsWith("[");
    }

    private static String feed(CitationStreamFilter filter, String... pieces) {
        List<String> out = new ArrayList<>();
        for (String piece : pieces) {
            out.add(filter.push(piece));
        }
        out.add(filter.flush());
        return String.join("", out);
    }
}
