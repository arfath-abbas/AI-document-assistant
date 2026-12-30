package io.github.arfathabbas.docassist.documents;

import java.io.IOException;
import java.util.List;

import io.github.arfathabbas.docassist.ingestion.IngestionService;
import io.github.arfathabbas.docassist.ingestion.RejectedPdfException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documents")
class DocumentController {

    private static final int MAX_FILENAME_LENGTH = 200;

    private final IngestionService ingestion;
    private final DocumentStore store;

    DocumentController(IngestionService ingestion, DocumentStore store) {
        this.ingestion = ingestion;
        this.store = store;
    }

    /** Uploads one PDF (form field {@code file}) and makes it searchable. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    DocumentSummary upload(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new RejectedPdfException("The file is empty.");
        }
        return ingestion.ingest(displayName(file.getOriginalFilename()), file.getBytes());
    }

    @GetMapping
    List<DocumentSummary> list() {
        return store.list();
    }

    /** Keeps only the file's own name (browsers may send a path) and trims it to a sane length. */
    static String displayName(String original) {
        if (original == null || original.isBlank()) {
            return "document.pdf";
        }
        String name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        name = name.replaceAll("\\p{Cntrl}", "");
        if (name.isEmpty()) {
            return "document.pdf";
        }
        return name.length() > MAX_FILENAME_LENGTH ? name.substring(0, MAX_FILENAME_LENGTH) : name;
    }
}
