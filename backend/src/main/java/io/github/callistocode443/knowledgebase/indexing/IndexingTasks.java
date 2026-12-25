package io.github.callistocode443.knowledgebase.indexing;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class IndexingTasks {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public record Target(long documentId, long ownerId, long revision, boolean invalidatePublic) {
    }

    public void upsert(Collection<Target> targets) {
        enqueue(targets, "UPSERT");
    }

    public void delete(Target target) {
        enqueue(List.of(target), "DELETE");
    }

    private void enqueue(Collection<Target> targets, String operation) {
        if (targets.isEmpty()) {
            return;
        }
        var now = Timestamp.from(clock.instant());
        jdbc.batchUpdate("""
                INSERT INTO indexing_tasks AS pending
                    (document_id, owner_id, target_revision, invalidate_public, operation,
                     created_at, updated_at, next_attempt_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (document_id) DO UPDATE SET
                    operation = EXCLUDED.operation, target_revision = EXCLUDED.target_revision,
                    invalidate_public = pending.invalidate_public OR EXCLUDED.invalidate_public,
                    status = 'PENDING', attempts = 0, last_error = NULL,
                    updated_at = EXCLUDED.updated_at, next_attempt_at = EXCLUDED.next_attempt_at
                WHERE pending.target_revision < EXCLUDED.target_revision
                """, targets, 200, (ps, target) -> {
            ps.setLong(1, target.documentId());
            ps.setLong(2, target.ownerId());
            ps.setLong(3, target.revision());
            ps.setBoolean(4, target.invalidatePublic());
            ps.setString(5, operation);
            ps.setTimestamp(6, now);
            ps.setTimestamp(7, now);
            ps.setTimestamp(8, now);
        });
    }
}
