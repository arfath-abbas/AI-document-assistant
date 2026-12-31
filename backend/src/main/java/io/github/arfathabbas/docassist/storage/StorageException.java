package io.github.arfathabbas.docassist.storage;

/** File storage failed; usually temporary (network, storage service down). */
public class StorageException extends RuntimeException {

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
