package io.github.arfathabbas.docassist.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CitationParserTest {

    @Test
    void keepsValidCitationsInOrderOfFirstUse() {
        CitationParser.Parsed parsed = CitationParser.parse("Due in 45 days [3]. Late fee 2% [1][3].", 4);

        assertThat(parsed.cited()).containsExactly(3, 1);
        assertThat(parsed.text()).isEqualTo("Due in 45 days [3]. Late fee 2% [1][3].");
    }

    @Test
    void splitsCommaListsIntoSeparateMarkers() {
        CitationParser.Parsed parsed = CitationParser.parse("Both say so [1, 2].", 2);

        assertThat(parsed.text()).isEqualTo("Both say so [1][2].");
        assertThat(parsed.cited()).containsExactly(1, 2);
    }

    @Test
    void removesNumbersThatWereNotGivenToTheModel() {
        CitationParser.Parsed parsed = CitationParser.parse("Made up [7]. Partly real [0, 2] here [12].", 3);

        assertThat(parsed.text()).isEqualTo("Made up. Partly real [2] here.");
        assertThat(parsed.cited()).containsExactly(2);
    }

    @Test
    void leavesOtherBracketsAlone() {
        CitationParser.Parsed parsed = CitationParser.parse("See [note] and [a1] [1].", 1);

        assertThat(parsed.text()).isEqualTo("See [note] and [a1] [1].");
        assertThat(parsed.cited()).containsExactly(1);
    }
}
