package io.github.arfathabbas.docassist.documents;

import java.util.Optional;
import java.util.UUID;

import io.github.arfathabbas.docassist.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    private final DocumentStore store;
    private final FileStorage storage;

    public DocumentService(DocumentStore store, FileStorage storage) {
        this.store = store;
        this.storage = storage;
    }

    /**
     * Deletes the user's document, its passages, any queued job and the original file. Works
     * in any status: a worker processing it notices and stops.
     *
     * @return false if the user has no such document (another user's counts as none)
     */
    public boolean delete(String ownerId, UUID id) {
        Optional<Optional<String>> deleted = store.delete(ownerId, id);
        if (deleted.isEmpty()) {
            return false;
        }
        deleted.get().ifPresent(key -> {
            try {
                storage.delete(key);
            } catch (RuntimeException e) {
                // The database rows are gone, so the document is gone for the user. An orphaned
                // file only costs storage; log it so it can be cleaned up.
                log.warn("Document {} deleted but its file {} could not be removed: {}", id, key, e.toString());
            }
        });
        return true;
    }
}
