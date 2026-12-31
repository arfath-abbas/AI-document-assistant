package io.github.arfathabbas.docassist.retrieval;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import io.github.arfathabbas.docassist.embedding.TextEmbedder;
import io.github.arfathabbas.docassist.storage.Vectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds the passages closest in meaning to a question, using pgvector's cosine distance
 * ({@code <=>}) and its HNSW index. Hybrid (vector + keyword) search comes in milestone 5.
 */
@Component
public class PassageSearch {

    private final JdbcClient jdbc;
    private final TextEmbedder embedder;

    public PassageSearch(JdbcClient jdbc, TextEmbedder embedder) {
        this.jdbc = jdbc;
        this.embedder = embedder;
    }

    /**
     * @param ownerId     only this user's documents
     * @param documentIds only search these documents; empty means all of the user's
     * @param limit       at most this many passages, best first
     */
    public List<RetrievedPassage> search(String ownerId, String question, Collection<UUID> documentIds, int limit) {
        String query = Vectors.toLiteral(embedder.embedQuery(question));
        boolean filter = !documentIds.isEmpty();
        String sql = """
                SELECT p.id, p.document_id, d.filename, p.page, p.content,
                       1 - (p.embedding <=> CAST(:query AS vector)) AS similarity
                FROM passages p JOIN documents d ON d.id = p.document_id
                WHERE p.owner_id = :ownerId AND d.status = 'READY'
                """ + (filter ? "AND p.document_id IN (:documentIds)\n" : "") + """
                ORDER BY p.embedding <=> CAST(:query AS vector)
                LIMIT :limit
                """;
        JdbcClient.StatementSpec statement = jdbc.sql(sql)
                .param("query", query)
                .param("ownerId", ownerId)
                .param("limit", limit);
        if (filter) {
            statement = statement.param("documentIds", List.copyOf(documentIds));
        }
        return statement.query((rs, row) -> new RetrievedPassage(
                        rs.getLong("id"),
                        rs.getObject("document_id", UUID.class),
                        rs.getString("filename"),
                        rs.getInt("page"),
                        rs.getString("content"),
                        rs.getDouble("similarity")))
                .list();
    }
}
