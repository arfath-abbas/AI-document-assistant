package io.github.arfathabbas.docassist.storage;

import java.io.InputStream;

/** Keeps the original uploaded files. */
public interface FileStorage {

    void put(String key, byte[] content, String contentType);

    /** @throws StorageException if there is no such file or it can't be read */
    byte[] get(String key);

    /**
     * Opens a file for reading without loading it into memory; close the stream when done.
     *
     * @throws StorageException if there is no such file or it can't be read
     */
    InputStream open(String key);

    /** Deleting a file that doesn't exist is fine. */
    void delete(String key);
}
