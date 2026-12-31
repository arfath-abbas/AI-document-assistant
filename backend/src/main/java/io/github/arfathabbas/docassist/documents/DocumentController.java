package io.github.arfathabbas.docassist.documents;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.arfathabbas.docassist.ingestion.IngestionService;
import io.github.arfathabbas.docassist.ingestion.RejectedPdfException;
import io.github.arfathabbas.docassist.ingestion.SampleDocument;
import io.github.arfathabbas.docassist.security.CurrentUser;
import io.github.arfathabbas.docassist.storage.FileStorage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

/** The logged-in user's documents. Another user's document is treated as if it didn't exist (404). */
@RestController
@RequestMapping("/api/documents")
@Tag(name = "Documents", description = "The signed-in user's PDFs: upload, processing progress, original files")
class DocumentController {

    private static final int MAX_FILENAME_LENGTH = 200;
    // Browsers reconnect after this; long enough to be cheap, short enough that dead
    // connections don't pile up
    private static final Duration EVENTS_TIMEOUT = Duration.ofMinutes(30);
    // A comment line now and then stops proxies from closing a quiet connection
    private static final Duration KEEP_ALIVE = Duration.ofSeconds(25);

    private final IngestionService ingestion;
    private final DocumentStore store;
    private final DocumentService documents;
    private final DocumentEvents events;
    private final SampleDocument sample;
    private final FileStorage storage;

    DocumentController(IngestionService ingestion, DocumentStore store, DocumentService documents,
            DocumentEvents events, SampleDocument sample, FileStorage storage) {
        this.ingestion = ingestion;
        this.store = store;
        this.documents = documents;
        this.events = events;
        this.sample = sample;
        this.storage = storage;
    }

    /**
     * Uploads one PDF (form field {@code file}). Obviously unusable files are refused at once
     * (422); otherwise the file is stored and queued, and the reply (202) is the document with
     * status {@code QUEUED}. Follow its progress with {@link #events()}.
     */
    @Operation(summary = "Upload a PDF", description = "Form field 'file', at most 20 MB and 300 pages. 202 with the queued document; processing continues in the background. 422 for unusable files, 409 when the user has the most documents allowed.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    DocumentSummary upload(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new RejectedPdfException("The file is empty.");
        }
        return ingestion.submit(CurrentUser.require(), displayName(file.getOriginalFilename()), file.getBytes());
    }

    /**
     * Adds the sample PDF to the user's documents: 202 with the queued document, or 200 with
     * the one they already have.
     */
    @Operation(summary = "Add the sample PDF", description = "202 when added, 200 with the existing one if the user already has it.")
    @PostMapping("/sample")
    ResponseEntity<DocumentSummary> addSample() {
        SampleDocument.Added added = sample.addFor(CurrentUser.require());
        return ResponseEntity.status(added.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(added.document());
    }

    /**
     * The original PDF, for the viewer. Streamed from storage, not held in memory. Not cached
     * by the browser: the URL is the same for everyone signed in on that browser, and the
     * viewer keeps its own copy while the page is open.
     */
    @Operation(summary = "Download the original PDF", description = "Streamed inline, not cached by the browser.")
    @ApiResponse(responseCode = "200", description = "The PDF",
            content = @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "No such document for this user")
    @GetMapping("/{id}/file")
    ResponseEntity<InputStreamResource> file(@PathVariable UUID id) {
        String user = CurrentUser.require();
        Optional<DocumentSummary> document = store.find(user, id);
        Optional<String> key = store.storageKey(user, id);
        if (document.isEmpty() || key.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(document.get().sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(document.get().filename(), StandardCharsets.UTF_8)
                                .build().toString())
                .cacheControl(CacheControl.noStore())
                .body(new InputStreamResource(storage.open(key.get())));
    }

    @Operation(summary = "List the user's documents", description = "Newest first.")
    @GetMapping
    List<DocumentSummary> list() {
        return store.list(CurrentUser.require());
    }

    @Operation(summary = "Get one document")
    @GetMapping("/{id}")
    ResponseEntity<DocumentSummary> get(@PathVariable UUID id) {
        return ResponseEntity.of(store.find(CurrentUser.require(), id));
    }

    @Operation(summary = "Delete a document", description = "With its passages and original file, in any status.")
    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        return documents.delete(CurrentUser.require(), id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /**
     * Server-Sent Events: a {@code ready} event once the stream is live, then a
     * {@code document} event (same JSON as the list) whenever one of the user's documents
     * changes. Clients should load the list after {@code ready} (so no change is missed) and
     * keep the newest {@code updatedAt} per document. The stream ends after 30 minutes;
     * reconnect then.
     */
    @Operation(summary = "Follow document changes live", description = "Server-Sent Events: 'ready' once live, then a 'document' event (same JSON as the list) for every change. Ends after 30 minutes; reconnect then.")
    @ApiResponse(responseCode = "200", description = "The event stream",
            content = @Content(mediaType = "text/event-stream", schema = @Schema(type = "string")))
    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events() {
        // Read now, on the request thread: the events arrive later on other threads
        String user = CurrentUser.require();
        SseEmitter emitter = new SseEmitter(EVENTS_TIMEOUT.toMillis());
        // One merged stream, so sends never overlap (an emitter must not be written to concurrently)
        Disposable subscription = Flux.merge(
                        events.updates()
                                .filter(d -> user.equals(d.ownerId()))
                                .map(d -> SseEmitter.event().name("document").data(d)),
                        Flux.interval(KEEP_ALIVE).map(i -> SseEmitter.event().comment("keep-alive")),
                        Flux.just(SseEmitter.event().name("ready").data("{}")))
                .subscribe(event -> {
                    try {
                        emitter.send(event);
                    } catch (IOException | IllegalStateException e) {
                        emitter.completeWithError(e); // the browser went away
                    }
                });
        emitter.onCompletion(subscription::dispose);
        emitter.onTimeout(() -> {
            subscription.dispose();
            emitter.complete();
        });
        emitter.onError(error -> subscription.dispose());
        return emitter;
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
