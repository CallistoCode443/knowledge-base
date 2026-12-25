package io.github.callistocode443.knowledgebase.indexing;

import io.github.callistocode443.knowledgebase.markdown.MarkdownParser;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class IndexQueue {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final MarkdownParser markdown;

    @Value("${indexing.batch-size:100}")
    private int batchSize;
    @Value("${indexing.batch-bytes:8388608}")
    private int batchBytes;

    record IndexedDocument(long id, long ownerId, Long categoryId, String visibility, long revision,
                           String createdAt, String updatedAt, String title, List<String> tags,
                           List<String> headings, String content, String code) {}

    record Job(long taskId, long id, long revision, int attempts, long owner, boolean invalidatePublic,
               IndexedDocument source) {}

    // Select the queue and its current document in one PostgreSQL snapshot.
    private static final String BATCH = """
            WITH candidates AS MATERIALIZED (%s),
            sized AS (
                SELECT *, sum(bytes) OVER (ORDER BY position) AS total FROM candidates
            )
            SELECT s.*, d.owner_id, d.category_id, d.visibility, d.created_at, d.updated_at, d.title, d.content,
                   ARRAY(SELECT t.name FROM document_tags dt JOIN tags t ON t.id = dt.tag_id
                         WHERE dt.document_id = d.id ORDER BY t.name) AS labels
            FROM sized s LEFT JOIN documents d ON d.id = s.document_id
            WHERE s.total <= ? ORDER BY s.position
            """;

    List<Job> pending() {
        return read("""
                SELECT q.id AS task_id, q.document_id, q.target_revision, q.attempts,
                       q.owner_id AS task_owner, q.invalidate_public,
                       row_number() OVER (ORDER BY q.next_attempt_at, q.id) AS position,
                       coalesce(octet_length(d.content), 0) AS bytes
                FROM indexing_tasks q LEFT JOIN documents d ON d.id = q.document_id
                WHERE q.status = 'PENDING' AND q.next_attempt_at <= ?
                ORDER BY q.next_attempt_at, q.id LIMIT ?
                """, Timestamp.from(clock.instant()), Math.clamp(batchSize, 1, 100), Math.max(batchBytes, MarkdownParser.LIMIT));
    }

    List<Job> scan(long cursor, long end) {
        return read("""
                SELECT 0 AS task_id, id AS document_id, revision AS target_revision, 0 AS attempts,
                       owner_id AS task_owner, false AS invalidate_public,
                       id AS position, octet_length(content) AS bytes
                FROM documents WHERE id > ? AND id <= ? ORDER BY id LIMIT ?
                """, cursor, end, Math.clamp(batchSize, 1, 100), Math.max(batchBytes, MarkdownParser.LIMIT));
    }

    long lastId() {
        return jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM documents", Long.class);
    }

    private List<Job> read(String query, Object... args) {
        return jdbc.query(BATCH.formatted(query), (rs, row) -> {
            long id = rs.getLong("document_id");
            long revision = rs.getLong("target_revision");
            String body = rs.getString("content");
            IndexedDocument source = null;
            if (body != null) {
                var fields = markdown.extract(body);
                source = new IndexedDocument(id, rs.getLong("owner_id"), rs.getObject("category_id", Long.class),
                        rs.getString("visibility"), revision, rs.getTimestamp("created_at").toInstant().toString(),
                        rs.getTimestamp("updated_at").toInstant().toString(), rs.getString("title"),
                        List.of((String[]) rs.getArray("labels").getArray()), fields.headings(), fields.text(),
                        fields.code());
            }
            return new Job(rs.getLong("task_id"), id, revision, rs.getInt("attempts"),
                    rs.getLong("task_owner"), rs.getBoolean("invalidate_public"), source);
        }, args);
    }

    void finish(Job job) {
        jdbc.update("DELETE FROM indexing_tasks WHERE id = ? AND target_revision = ?", job.taskId(), job.revision());
    }

    void fail(Job job, boolean permanent, String reason) {
        var now = clock.instant();
        long delay = Math.min(300L, 1L << Math.min(job.attempts(), 9));
        jdbc.update("""
                UPDATE indexing_tasks SET status = ?, attempts = attempts + 1, last_error = ?,
                       updated_at = ?, next_attempt_at = ?
                WHERE id = ? AND target_revision = ?
                """, permanent ? "FAILED" : "PENDING", reason, Timestamp.from(now),
                Timestamp.from(now.plusSeconds(delay)), job.taskId(), job.revision());
    }

    boolean outstanding() {
        return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM indexing_tasks)", Boolean.class);
    }
}
