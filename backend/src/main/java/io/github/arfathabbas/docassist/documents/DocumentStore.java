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

/** Reads and writes documents and their passages (plain SQL, so the schema stays ours). */
@Repository
public class DocumentStore {

    private static final String COLUMNS = """
            id, filename, size_bytes, page_count, passage_count, status, progress_done, progress_total,
            error, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public DocumentStore(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** A new upload, waiting to be processed. Call inside the transaction that queues its job. */
    public DocumentSummary createQueued(UUID id, String filename, long sizeBytes, int pageCount, String storageKey) {
        return jdbc.sql("""
                INSERT INTO documents (id, filename, size_bytes, page_count, passage_count, status, storage_key)
                VALUES (:id, :filename, :sizeBytes, :pageCount, 0, 'QUEUED', :storageKey)
                RETURNING %s""".formatted(COLUMNS))
                .param("id", id)
                .param("filename", filename)
                .param("sizeBytes", sizeBytes)
                .param("pageCount", pageCount)
                .param("storageKey", storageKey)
                .query(DocumentStore::map)
                .single();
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
        jdbc.sql("DELETE FROM passages WHERE document_id = :id").param("id", id).update();
        List<Integer> ordinals = IntStream.range(0, passages.size()).boxed().toList();
        jdbcTemplate.batchUpdate("""
                INSERT INTO passages (document_id, ordinal, page, content, embedding)
                VALUES (?, ?, ?, ?, ?::vector)
                """, ordinals, 500, (statement, ordinal) -> {
            Passage passage = passages.get(ordinal);
            statement.setObject(1, id);
            statement.setInt(2, ordinal);
            statement.setInt(3, passage.page());
            statement.setString(4, passage.text());
            statement.setString(5, Vectors.toLiteral(embeddings.get(ordinal)));
        });
        return document;
    }

    public List<DocumentSummary> list() {
        return jdbc.sql("SELECT %s FROM documents ORDER BY created_at DESC".formatted(COLUMNS))
                .query(DocumentStore::map)
                .list();
    }

    public List<DocumentSummary> listUnfinished() {
        return jdbc.sql("""
                SELECT %s FROM documents WHERE status NOT IN ('READY', 'FAILED') ORDER BY created_at
                """.formatted(COLUMNS))
                .query(DocumentStore::map)
                .list();
    }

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

    /**
     * Deletes the document with its passages and job (foreign keys cascade).
     *
     * @return the storage key of its original file, if it had one; empty if there was no such document
     */
    public Optional<Optional<String>> delete(UUID id) {
        return jdbc.sql("DELETE FROM documents WHERE id = :id RETURNING storage_key")
                .param("id", id)
                .query((rs, row) -> Optional.ofNullable(rs.getString("storage_key")))
                .optional();
    }

    private static DocumentSummary map(ResultSet rs, int row) throws SQLException {
        return new DocumentSummary(
                rs.getObject("id", UUID.class),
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
