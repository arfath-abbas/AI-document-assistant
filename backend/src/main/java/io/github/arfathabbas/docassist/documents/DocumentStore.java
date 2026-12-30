package io.github.arfathabbas.docassist.documents;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import io.github.arfathabbas.docassist.ingestion.PassageSplitter.Passage;
import io.github.arfathabbas.docassist.storage.Vectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Saves and lists documents and their passages (plain SQL, so the schema stays ours). */
@Repository
public class DocumentStore {

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public DocumentStore(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Saves a document and all its passages in one transaction: all or nothing. */
    @Transactional
    public DocumentSummary save(String filename, long sizeBytes, int pageCount, List<Passage> passages,
            List<float[]> embeddings) {
        if (passages.size() != embeddings.size()) {
            throw new IllegalArgumentException("One embedding per passage is required");
        }
        DocumentSummary document = jdbc.sql("""
                INSERT INTO documents (filename, size_bytes, page_count, passage_count)
                VALUES (:filename, :sizeBytes, :pageCount, :passageCount)
                RETURNING id, filename, size_bytes, page_count, passage_count, created_at
                """)
                .param("filename", filename)
                .param("sizeBytes", sizeBytes)
                .param("pageCount", pageCount)
                .param("passageCount", passages.size())
                .query(DocumentStore::mapSummary)
                .single();
        List<Integer> ordinals = IntStream.range(0, passages.size()).boxed().toList();
        jdbcTemplate.batchUpdate("""
                INSERT INTO passages (document_id, ordinal, page, content, embedding)
                VALUES (?, ?, ?, ?, ?::vector)
                """, ordinals, 500, (statement, ordinal) -> {
            Passage passage = passages.get(ordinal);
            statement.setObject(1, document.id());
            statement.setInt(2, ordinal);
            statement.setInt(3, passage.page());
            statement.setString(4, passage.text());
            statement.setString(5, Vectors.toLiteral(embeddings.get(ordinal)));
        });
        return document;
    }

    public List<DocumentSummary> list() {
        return jdbc.sql("""
                SELECT id, filename, size_bytes, page_count, passage_count, created_at
                FROM documents ORDER BY created_at DESC
                """)
                .query(DocumentStore::mapSummary)
                .list();
    }

    private static DocumentSummary mapSummary(ResultSet rs, int row) throws SQLException {
        return new DocumentSummary(
                rs.getObject("id", UUID.class),
                rs.getString("filename"),
                rs.getLong("size_bytes"),
                rs.getInt("page_count"),
                rs.getInt("passage_count"),
                rs.getObject("created_at", Timestamp.class).toInstant());
    }
}
