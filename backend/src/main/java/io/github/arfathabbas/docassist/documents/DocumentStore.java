package io.github.arfathabbas.docassist.documents;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import io.github.arfathabbas.docassist.ingestion.PassageSplitter.Passage;
import io.github.arfathabbas.docassist.storage.Vectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes documents and their passages (plain SQL, so the schema stays ours).
 *
 * <p>Methods taking an {@code ownerId} serve a user's request and only ever touch that
 * user's rows (and row-level security enforces the same in the database). Methods without
 * one are for the background worker, which processes documents of all users by id.
 */
@Repository
public class DocumentStore {

    private static final String COLUMNS = """
            id, owner_id, filename, size_bytes, page_count, passage_count, status, progress_done,
            progress_total, error, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public DocumentStore(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    // ---- for a user's requests --------------------------------------------------------

    /** A new upload, waiting to be processed. Call inside the transaction that queues its job. */
    public DocumentSummary createQueued(String ownerId, UUID id, String filename, long sizeBytes, int pageCount,
            String storageKey) {
        return jdbc.sql("""
                INSERT INTO documents (id, owner_id, filename, size_bytes, page_count, passage_count, status,
                                       storage_key)
                VALUES (:id, :ownerId, :filename, :sizeBytes, :pageCount, 0, 'QUEUED', :storageKey)
                RETURNING %s""".formatted(COLUMNS))
                .param("id", id)
                .param("ownerId", ownerId)
                .param("filename", filename)
                .param("sizeBytes", sizeBytes)
                .param("pageCount", pageCount)
                .param("storageKey", storageKey)
                .query(DocumentStore::map)
                .single();
    }

    public List<DocumentSummary> list(String ownerId) {
        return jdbc.sql("SELECT %s FROM documents WHERE owner_id = :ownerId ORDER BY created_at DESC"
                        .formatted(COLUMNS))
                .param("ownerId", ownerId)
                .query(DocumentStore::map)
                .list();
    }

    public Optional<DocumentSummary> find(String ownerId, UUID id) {
        return jdbc.sql("SELECT %s FROM documents WHERE id = :id AND owner_id = :ownerId".formatted(COLUMNS))
                .param("id", id)
                .param("ownerId", ownerId)
                .query(DocumentStore::map)
                .optional();
    }

    public int count(String ownerId) {
        return jdbc.sql("SELECT count(*) FROM documents WHERE owner_id = :ownerId")
                .param("ownerId", ownerId)
                .query(Integer.class)
                .single();
    }

    /**
     * Holds a lock on the user's documents until the current transaction ends, so two uploads
     * at once can't both take the last free place.
     */
    public void lockOwner(String ownerId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:ownerId, 7))")
                .param("ownerId", ownerId)
                .query((rs, row) -> 1)
                .single();
    }

    /** Where the user's document's original file is kept; empty if there's no such document or file. */
    public Optional<String> storageKey(String ownerId, UUID id) {
        return jdbc.sql("SELECT storage_key FROM documents WHERE id = :id AND owner_id = :ownerId"
                        + " AND storage_key IS NOT NULL")
                .param("id", id)
                .param("ownerId", ownerId)
                .query(String.class)
                .optional();
    }

    /**
     * Deletes the user's document with its passages and job (foreign keys cascade).
     *
     * @return the storage key of its original file, if it had one; empty if the user has no such document
     */
    public Optional<Optional<String>> delete(String ownerId, UUID id) {
        return jdbc.sql("DELETE FROM documents WHERE id = :id AND owner_id = :ownerId RETURNING storage_key")
                .param("id", id)
                .param("ownerId", ownerId)
                .query((rs, row) -> Optional.ofNullable(rs.getString("storage_key")))
                .optional();
    }

    // ---- for the background worker ----------------------------------------------------

    public Optional<DocumentSummary> find(UUID id) {
        return jdbc.sql("SELECT %s FROM documents WHERE id = :id".formatted(COLUMNS))
                .param("id", id)
                .query(DocumentStore::map)
                .optional();
    }

    public Optional<String> storageKey(UUID id) {
        return jdbc.sql("SELECT storage_key FROM documents WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .optional();
    }

    /** Records progress; empty if the document was deleted meanwhile. */
    public Optional<DocumentSummary> updateStatus(UUID id, DocumentStatus status, int done, int total, String error) {
        return jdbc.sql("""
                UPDATE documents
                SET status = :status, progress_done = :done, progress_total = :total, error = :error,
                    updated_at = clock_timestamp()
                WHERE id = :id
                RETURNING %s""".formatted(COLUMNS))
                .param("id", id)
                .param("status", status.name())
                .param("done", done)
                .param("total", total)
                .param("error", error)
                .query(DocumentStore::map)
                .optional();
    }

    /**
     * Saves the passages and marks the document READY. Call inside a transaction, so the
     * document is either fully searchable or not at all. Empty if the document was deleted.
     */
    public Optional<DocumentSummary> saveReady(UUID id, List<Passage> passages, List<float[]> embeddings) {
        if (passages.size() != embeddings.size()) {
            throw new IllegalArgumentException("One embedding per passage is required");
        }
        Optional<DocumentSummary> document = jdbc.sql("""
                UPDATE documents
                SET status = 'READY', passage_count = :count, progress_done = :count, progress_total = :count,
                    error = NULL, updated_at = clock_timestamp()
                WHERE id = :id
                RETURNING %s""".formatted(COLUMNS))
                .param("id", id)
                .param("count", passages.size())
                .query(DocumentStore::map)
                .optional();
        if (document.isEmpty()) {
            return document;
        }
        String ownerId = document.get().ownerId();
        jdbc.sql("DELETE FROM passages WHERE document_id = :id").param("id", id).update();
        List<Integer> ordinals = IntStream.range(0, passages.size()).boxed().toList();
        jdbcTemplate.batchUpdate("""
                INSERT INTO passages (document_id, owner_id, ordinal, page, content, embedding)
                VALUES (?, ?, ?, ?, ?, ?::vector)
                """, ordinals, 500, (statement, ordinal) -> {
            Passage passage = passages.get(ordinal);
            statement.setObject(1, id);
            statement.setString(2, ownerId);
            statement.setInt(3, ordinal);
            statement.setInt(4, passage.page());
            statement.setString(5, passage.text());
            statement.setString(6, Vectors.toLiteral(embeddings.get(ordinal)));
        });
        return document;
    }

    private static DocumentSummary map(ResultSet rs, int row) throws SQLException {
        return new DocumentSummary(
                rs.getObject("id", UUID.class),
                rs.getString("owner_id"),
                rs.getString("filename"),
                rs.getLong("size_bytes"),
                rs.getInt("page_count"),
                rs.getInt("passage_count"),
                DocumentStatus.valueOf(rs.getString("status")),
                rs.getInt("progress_done"),
                rs.getInt("progress_total"),
                rs.getString("error"),
                rs.getObject("created_at", Timestamp.class).toInstant(),
                rs.getObject("updated_at", Timestamp.class).toInstant());
    }
}
