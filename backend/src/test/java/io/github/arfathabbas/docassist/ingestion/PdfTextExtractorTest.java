package io.github.arfathabbas.docassist.ingestion;

import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import io.github.arfathabbas.docassist.TestPdfs;
import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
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
    void ignoresTextPlacedOutsideThePage() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(); // 612 x 792
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                write(content, 50, 700, "Visible text.");
                write(content, -400, 700, "Text of the neighbouring page in a spread.");
                write(content, 700, 600, "Text off to the right.");
                write(content, 50, 900, "Text above the page.");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            pdf = out.toByteArray();
        }

        String text = extractor.extract(pdf).getFirst().text();

        assertThat(text).contains("Visible text.").doesNotContain("neighbouring", "right", "above");
    }

    private static void write(PDPageContentStream content, float x, float y, String text) throws Exception {
        content.beginText();
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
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
