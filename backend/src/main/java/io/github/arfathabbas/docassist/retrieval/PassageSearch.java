package io.github.arfathabbas.docassist.retrieval;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import io.github.arfathabbas.docassist.embedding.TextEmbedder;
import io.github.arfathabbas.docassist.retrieval.RetrievalProperties.SearchMode;
import io.github.arfathabbas.docassist.storage.Vectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds the passages that best match a question, among one user's ready documents.
 *
 * <ul>
 * <li>{@code VECTOR}: closest in meaning, by pgvector's cosine distance ({@code <=>}) on the
 * HNSW index.</li>
 * <li>{@code HYBRID}: that search plus a Postgres full-text search on the question's words
 * (any of them; passages with more, rarer and closer-together matches rank higher). Each
 * proposes its top candidates and the two rankings are merged with Reciprocal Rank Fusion,
 * which needs no tuning of how the two scores compare. Keywords catch exact terms the
 * meaning-based search can miss, like "PR.DS-11" or "Form I-9".</li>
 * </ul>
 */
@Component
public class PassageSearch {

    // The same filter in every search: only this user's ready documents (and maybe only some)
    private static final String SCOPE = """
            p.owner_id = :ownerId AND d.status = 'READY'
            AND (CAST(:filtered AS boolean) = false OR p.document_id = ANY(CAST(:documentIds AS uuid[])))""";

    private static final String VECTOR_SQL = """
            SELECT p.id, p.document_id, d.filename, p.page, p.content,
                   1 - (p.embedding <=> CAST(:query AS vector)) AS score
            FROM passages p JOIN documents d ON d.id = p.document_id
            WHERE %s
            ORDER BY p.embedding <=> CAST(:query AS vector)
            LIMIT :limit
            """.formatted(SCOPE);

    private static final String HYBRID_SQL = """
            WITH semantic AS (
                SELECT p.id, row_number() OVER (ORDER BY p.embedding <=> CAST(:query AS vector)) AS rank
                FROM passages p JOIN documents d ON d.id = p.document_id
                WHERE %1$s
                ORDER BY p.embedding <=> CAST(:query AS vector)
                LIMIT :candidates
            ),
            words AS (
                SELECT plainto_tsquery('english', :text) AS query
            ),
            keyword AS (
                SELECT p.id, row_number() OVER (ORDER BY ts_rank_cd(p.content_tsv, w.query) DESC, p.id) AS rank
                FROM passages p JOIN documents d ON d.id = p.document_id, words w
                WHERE %1$s AND p.content_tsv @@ w.query
                ORDER BY ts_rank_cd(p.content_tsv, w.query) DESC, p.id
                LIMIT :candidates
            ),
            fused AS (
                SELECT id, sum(1.0 / (:rrfK + rank)) AS score
                FROM (SELECT id, rank FROM semantic UNION ALL SELECT id, rank FROM keyword) ranked
                GROUP BY id
            )
            SELECT p.id, p.document_id, d.filename, p.page, p.content, f.score
            FROM fused f
            JOIN passages p ON p.id = f.id
            JOIN documents d ON d.id = p.document_id
            ORDER BY f.score DESC, p.id
            LIMIT :limit
            """.formatted(SCOPE);

    private final JdbcClient jdbc;
    private final TextEmbedder embedder;
    private final RetrievalProperties properties;

    public PassageSearch(JdbcClient jdbc, TextEmbedder embedder, RetrievalProperties properties) {
        this.jdbc = jdbc;
        this.embedder = embedder;
        this.properties = properties;
    }

    /**
     * @param ownerId     only this user's documents
     * @param documentIds only search these documents; empty means all of the user's
     * @param limit       at most this many passages, best first
     */
    public List<RetrievedPassage> search(String ownerId, String question, Collection<UUID> documentIds, int limit) {
        return search(ownerId, question, documentIds, limit, properties.mode());
    }

    /** As {@link #search(String, String, Collection, int)}, in the given mode (used to compare them). */
    public List<RetrievedPassage> search(String ownerId, String question, Collection<UUID> documentIds, int limit,
            SearchMode mode) {
        String query = Vectors.toLiteral(embedder.embedQuery(question));
        JdbcClient.StatementSpec statement = jdbc.sql(mode == SearchMode.HYBRID ? HYBRID_SQL : VECTOR_SQL)
                .param("query", query)
                .param("ownerId", ownerId)
                .param("filtered", !documentIds.isEmpty())
                .param("documentIds", documentIds.toArray(UUID[]::new))
                .param("limit", limit);
        if (mode == SearchMode.HYBRID) {
            statement = statement
                    .param("text", question)
                    .param("candidates", Math.max(limit, properties.candidates()))
                    .param("rrfK", properties.rrfK());
        }
        return statement.query(PassageSearch::map).list();
    }

    private static RetrievedPassage map(ResultSet rs, int row) throws SQLException {
        return new RetrievedPassage(
                rs.getLong("id"),
                rs.getObject("document_id", UUID.class),
                rs.getString("filename"),
                rs.getInt("page"),
                rs.getString("content"),
                rs.getDouble("score"));
    }
}
