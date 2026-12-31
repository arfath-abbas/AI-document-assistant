package io.github.arfathabbas.docassist.storage;

/** Keeps the original uploaded files. */
public interface FileStorage {

    void put(String key, byte[] content, String contentType);

    /** @throws StorageException if there is no such file or it can't be read */
    byte[] get(String key);

    /** Deleting a file that doesn't exist is fine. */
    void delete(String key);
}
