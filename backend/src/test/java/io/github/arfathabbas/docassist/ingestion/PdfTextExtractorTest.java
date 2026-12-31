package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import org.junit.jupiter.api.Test;

class PdfTextExtractorTest {

    private final PdfTextExtractor extractor = new PdfTextExtractor(new IngestionProperties(3, 250, 40, 0, Duration.ofSeconds(1), Duration.ofMinutes(1), 3, Duration.ZERO, false));

    @Test
    void readsTextPageByPage() {
        List<PageText> pages = extractor.extract(TestPdfs.withPages("Alpha page.", null, "Gamma page."));

        assertThat(pages).extracting(PageText::number).containsExactly(1, 2, 3);
        assertThat(pages.get(0).text()).contains("Alpha page.");
        assertThat(pages.get(1).text()).isBlank();
        assertThat(pages.get(2).text()).contains("Gamma page.");
    }

    @Test
    void inspectCountsPagesWithoutNeedingText() {
        assertThat(extractor.inspect(TestPdfs.withPages(null, null))).isEqualTo(2);
        assertThatThrownBy(() -> extractor.inspect(TestPdfs.withPages("1", "2", "3", "4")))
                .isInstanceOf(RejectedPdfException.class).hasMessageContaining("limit is 3");
        assertThatThrownBy(() -> extractor.inspect(TestPdfs.passwordProtected("x")))
                .isInstanceOf(RejectedPdfException.class).hasMessage("The PDF is password-protected.");
    }

    @Test
    void rejectsFilesThatAreNotPdfs() {
        assertThatThrownBy(() -> extractor.extract("hello".getBytes()))
                .isInstanceOf(RejectedPdfException.class).hasMessage("The file is not a PDF.");
        assertThatThrownBy(() -> extractor.extract(new byte[0]))
                .isInstanceOf(RejectedPdfException.class).hasMessage("The file is not a PDF.");
    }

    @Test
    void rejectsDamagedPdfs() {
        byte[] pdf = TestPdfs.withPages("Some text.");
        byte[] truncated = Arrays.copyOf(pdf, 40);

        assertThatThrownBy(() -> extractor.extract(truncated))
                .isInstanceOf(RejectedPdfException.class).hasMessageContaining("could not be read");
    }

    @Test
    void rejectsPasswordProtectedPdfs() {
        assertThatThrownBy(() -> extractor.extract(TestPdfs.passwordProtected("Secret text.")))
                .isInstanceOf(RejectedPdfException.class).hasMessage("The PDF is password-protected.");
    }

    @Test
    void rejectsPdfsWithTooManyPages() {
        assertThatThrownBy(() -> extractor.extract(TestPdfs.withPages("1", "2", "3", "4")))
                .isInstanceOf(RejectedPdfException.class).hasMessage("The PDF has 4 pages; the limit is 3.");
    }

    @Test
    void rejectsPdfsWithoutSelectableText() {
        assertThatThrownBy(() -> extractor.extract(TestPdfs.withPages(null, null)))
                .isInstanceOf(RejectedPdfException.class).hasMessageContaining("no selectable text");
    }
}
