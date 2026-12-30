package io.github.arfathabbas.docassist.ingestion;

import java.util.List;

import io.github.arfathabbas.docassist.documents.DocumentStore;
import io.github.arfathabbas.docassist.documents.DocumentSummary;
import io.github.arfathabbas.docassist.embedding.TextEmbedder;
import io.github.arfathabbas.docassist.ingestion.PassageSplitter.Passage;
import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Turns an uploaded PDF into searchable passages: read the text, split it, embed each
 * passage, save. Runs during the upload request for now; milestone 3 moves it to a queue.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final PdfTextExtractor extractor;
    private final PassageSplitter splitter;
    private final TextEmbedder embedder;
    private final DocumentStore store;

    public IngestionService(PdfTextExtractor extractor, PassageSplitter splitter, TextEmbedder embedder,
            DocumentStore store) {
        this.extractor = extractor;
        this.splitter = splitter;
        this.embedder = embedder;
        this.store = store;
    }

    public DocumentSummary ingest(String filename, byte[] pdf) {
        long start = System.nanoTime();
        List<PageText> pages = extractor.extract(pdf);
        List<Passage> passages = splitter.split(pages);
        long extracted = System.nanoTime();
        // Slow part, done before the transaction so no database connection is held meanwhile.
        List<float[]> embeddings = embedder.embedPassages(passages.stream().map(Passage::text).toList());
        long embedded = System.nanoTime();
        DocumentSummary document = store.save(filename, pdf.length, pages.size(), passages, embeddings);
        log.info("Ingested '{}': {} pages, {} passages; read+split {} ms, embed {} ms, save {} ms",
                filename, pages.size(), passages.size(), (extracted - start) / 1_000_000,
                (embedded - extracted) / 1_000_000, (System.nanoTime() - embedded) / 1_000_000);
        return document;
    }
}
