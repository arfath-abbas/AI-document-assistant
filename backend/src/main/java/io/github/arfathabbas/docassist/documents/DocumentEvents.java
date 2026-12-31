package io.github.arfathabbas.docassist.documents;

import org.springframework.stereotype.Component;
import reactor.core.publisher.BufferOverflowStrategy;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Tells connected browsers when a document changes (queued, reading, embedding progress,
 * ready, failed). In-memory, so it covers this one app instance; that's all we run. Running
 * several instances would need a shared channel, e.g. Postgres LISTEN/NOTIFY.
 */
@Component
public class DocumentEvents {

    private final Sinks.Many<DocumentSummary> sink = Sinks.many().multicast().directBestEffort();

    /** Safe to call from any thread (calls are serialised, as the sink requires). Nobody listening is fine. */
    public synchronized void publish(DocumentSummary document) {
        sink.tryEmitNext(document);
    }

    /**
     * Changes from now on. Each subscriber gets its own buffer, so one slow browser neither
     * loses updates (up to 1,000 queued) nor slows the others down.
     */
    public Flux<DocumentSummary> updates() {
        return sink.asFlux().onBackpressureBuffer(1000, BufferOverflowStrategy.DROP_OLDEST);
    }
}
