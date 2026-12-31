package io.github.arfathabbas.docassist.ingestion;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

/** Reads PDFs with Apache PDFBox. */
@Component
public class PdfTextExtractor {

    private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F', '-'};

    private final IngestionProperties properties;

    public PdfTextExtractor(IngestionProperties properties) {
        this.properties = properties;
    }

    /** Text of one page; {@code number} starts at 1. */
    public record PageText(int number, String text) {
    }

    @FunctionalInterface
    private interface PdfWork<T> {
        T apply(PDDocument document) throws IOException;
    }

    /**
     * Quick check during upload, so obviously unusable files are refused straight away
     * instead of failing later in the background: is it a PDF, not password-protected,
     * not too long? Doesn't read the text.
     *
     * @return the number of pages
     * @throws RejectedPdfException if not
     */
    public int inspect(byte[] pdf) {
        return open(pdf, PDDocument::getNumberOfPages);
    }

    /**
     * Returns the text of every page, in order.
     *
     * @throws RejectedPdfException if the file isn't a readable PDF, is password-protected,
     *                              has too many pages or contains no selectable text
     */
    public List<PageText> extract(byte[] pdf) {
        return open(pdf, document -> {
            PDFTextStripper stripper = new VisibleTextStripper();
            // One newline per line and a blank line after each paragraph PDFBox detects,
            // so the splitter can keep paragraphs apart.
            stripper.setLineSeparator("\n");
            stripper.setParagraphEnd("\n");
            int pages = document.getNumberOfPages();
            List<PageText> result = new ArrayList<>(pages);
            boolean anyText = false;
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                anyText |= !text.isBlank();
                result.add(new PageText(page, text));
            }
            if (!anyText) {
                throw new RejectedPdfException(
                        "The PDF has no selectable text (it may be a scan). Scanned PDFs aren't supported yet.");
            }
            return result;
        });
    }

    private <T> T open(byte[] pdf, PdfWork<T> work) {
        if (!startsWithMagic(pdf)) {
            throw new RejectedPdfException("The file is not a PDF.");
        }
        // Temp-file stream cache: large embedded images or fonts go to disk, not the heap.
        try (PDDocument document = Loader.loadPDF(pdf, "", null, null, IOUtils.createTempFileOnlyStreamCache())) {
            int pages = document.getNumberOfPages();
            if (pages == 0) {
                throw new RejectedPdfException("The PDF has no pages.");
            }
            if (pages > properties.maxPages()) {
                throw new RejectedPdfException(
                        "The PDF has " + pages + " pages; the limit is " + properties.maxPages() + ".");
            }
            return work.apply(document);
        } catch (InvalidPasswordException e) {
            throw new RejectedPdfException("The PDF is password-protected.", e);
        } catch (IOException e) {
            throw new RejectedPdfException("The PDF could not be read; it may be damaged.", e);
        }
    }

    /**
     * Reads only text that's on the page. Layouts made as two-page spreads can place the
     * neighbouring page's text beside the visible area; viewers don't show it, but PDFBox
     * would read it, so it ended up cited as being on the wrong page.
     */
    static final class VisibleTextStripper extends PDFTextStripper {

        private static final float TOLERANCE = 1f;

        @Override
        protected void processTextPosition(TextPosition text) {
            if (onPage(text)) {
                super.processTextPosition(text);
            }
        }

        private static boolean onPage(TextPosition text) {
            float x = text.getX();
            float y = text.getY(); // baseline, measured down from the top of the page
            return x + text.getWidth() >= -TOLERANCE && x <= text.getPageWidth() + TOLERANCE
                    && y >= -TOLERANCE && y - text.getHeight() <= text.getPageHeight() + TOLERANCE;
        }
    }

    private static boolean startsWithMagic(byte[] bytes) {
        if (bytes == null || bytes.length < PDF_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (bytes[i] != PDF_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }
}
