package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.github.arfathabbas.docassist.ingestion.PassageSplitter.Passage;
import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import org.junit.jupiter.api.Test;

class PassageSplitterTest {

    // Small numbers so the rules are easy to see: close at ~10 words, carry ~4 words over
    private final PassageSplitter splitter = new PassageSplitter(new IngestionProperties(300, 10, 4, 0, Duration.ofSeconds(1), Duration.ofMinutes(1), 3, Duration.ZERO, false));

    @Test
    void keepsShortPagesWholeAndNeverCrossesAPageBreak() {
        List<Passage> passages = splitter.split(List.of(
                new PageText(1, "First page text."),
                new PageText(2, "Second page text.")));

        assertThat(passages).containsExactly(
                new Passage(1, "First page text."),
                new Passage(2, "Second page text."));
    }

    @Test
    void splitsAtSentencesAndOverlapsTheNextPassage() {
        String text = "One two three four five. Six seven eight. Nine ten eleven twelve. Thirteen fourteen.";

        List<Passage> passages = splitter.split(List.of(new PageText(1, text)));

        assertThat(passages).extracting(Passage::text).containsExactly(
                "One two three four five. Six seven eight.",
                "Six seven eight. Nine ten eleven twelve. Thirteen fourteen.");
        assertThat(passages).extracting(Passage::page).containsOnly(1);
    }

    @Test
    void doesNotEmitAPassageMadeOnlyOfOverlap() {
        String text = "One two three four five six seven eight. Nine ten.";

        assertThat(splitter.split(List.of(new PageText(1, text)))).extracting(Passage::text)
                .containsExactly("One two three four five six seven eight. Nine ten.");
    }

    @Test
    void cutsVeryLongSentencesIntoPieces() {
        String longSentence = IntStream.rangeClosed(1, 25).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));

        List<Passage> passages = splitter.split(List.of(new PageText(1, longSentence)));

        assertThat(passages).hasSize(3);
        assertThat(passages).allSatisfy(p -> assertThat(p.text().split(" ")).hasSizeLessThanOrEqualTo(10));
        assertThat(passages.getLast().text()).endsWith("w25");
    }

    @Test
    void joinsLinesAndHyphenatedWordsButKeepsParagraphs() {
        String text = "The invoice is pay-\nable in thirty\ndays.\n\nA new paragraph.";

        assertThat(splitter.split(List.of(new PageText(1, text)))).extracting(Passage::text)
                .containsExactly("The invoice is payable in thirty days.\n\nA new paragraph.");
    }

    @Test
    void joinsWordsSplitWithSoftOrUnicodeHyphens() {
        String text = "Taxes accu\u00AD\nmulated on Thurs\u2010 \nday. Semi\u00ADweekly.";

        assertThat(splitter.split(List.of(new PageText(1, text)))).extracting(Passage::text)
                .containsExactly("Taxes accumulated on Thursday. Semiweekly.");
    }

    @Test
    void skipsBlankPagesAndRemovesControlCharacters() {
        List<Passage> passages = splitter.split(List.of(
                new PageText(1, "  \n\n "),
                new PageText(2, "Null\u0000byte here.")));

        assertThat(passages).containsExactly(new Passage(2, "Null byte here."));
    }
}
