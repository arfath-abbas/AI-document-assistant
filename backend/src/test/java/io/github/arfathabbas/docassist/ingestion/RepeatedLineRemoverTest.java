package io.github.arfathabbas.docassist.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import org.junit.jupiter.api.Test;

class RepeatedLineRemoverTest {

    private static final String[] TOPICS = {"wages", "deposits", "penalties", "tips", "forms", "records", "credits",
        "refunds"};

    private static List<PageText> pages(int count) {
        List<PageText> pages = new ArrayList<>();
        for (int n = 1; n <= count; n++) {
            String topic = TOPICS[n - 1];
            pages.add(new PageText(n, """
                    Page %d of %d  Fileid: publication-15/source
                    Body text about %s.
                    More about %s, line two.
                    Publication 15 (2027) %d
                    """.formatted(n, count, topic, topic, n)));
        }
        return pages;
    }

    @Test
    void removesHeadersAndFootersThatRecurWithDifferentPageNumbers() {
        List<PageText> cleaned = RepeatedLineRemover.clean(pages(6));

        assertThat(cleaned).hasSize(6).allSatisfy(page -> assertThat(page.text())
                .doesNotContain("Fileid")
                .doesNotContain("Publication 15")
                .contains("Body text about " + TOPICS[page.number() - 1]));
    }

    @Test
    void keepsLinesThatOnlyRecurOnAFewPages() {
        List<PageText> pages = new ArrayList<>(pages(6).subList(0, 2));
        for (int n = 3; n <= 10; n++) {
            pages.add(new PageText(n, "Different text " + n + "\nAnother line\n"));
        }

        List<PageText> cleaned = RepeatedLineRemover.clean(pages);

        assertThat(cleaned.getFirst().text()).contains("Fileid");
    }

    @Test
    void neverTouchesTheMiddleOfAPage() {
        List<PageText> pages = new ArrayList<>();
        for (int n = 1; n <= 4; n++) {
            pages.add(new PageText(n, "a\nb\nc\nd\nThe repeated sentence.\ne\nf\ng\nh\n"));
        }

        assertThat(RepeatedLineRemover.clean(pages)).allSatisfy(page ->
                assertThat(page.text()).contains("The repeated sentence."));
    }

    @Test
    void leavesShortDocumentsAlone() {
        List<PageText> two = pages(2);

        assertThat(RepeatedLineRemover.clean(two)).isEqualTo(two);
    }

    @Test
    void comparesLinesIgnoringNumbersAndSpacing() {
        assertThat(RepeatedLineRemover.key("  Page 3   of 60 ")).isEqualTo(RepeatedLineRemover.key("Page 41 of 60"));
    }
}
