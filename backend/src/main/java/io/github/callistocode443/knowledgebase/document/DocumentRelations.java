package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.category.CategoryService;
import io.github.callistocode443.knowledgebase.indexing.IndexingTasks;
import io.github.callistocode443.knowledgebase.indexing.IndexingTasks.Target;
import io.github.callistocode443.knowledgebase.tag.TagService;
import io.github.callistocode443.knowledgebase.tag.TagService.TagView;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
class DocumentRelations {
    private final JdbcTemplate jdbc;
    private final IndexingTasks tasks;
    private final Clock clock;

    List<String> names(long id) {
        return jdbc.queryForList("""
                SELECT t.name FROM document_tags dt JOIN tags t ON t.id = dt.tag_id
                WHERE dt.document_id = ? ORDER BY t.name
                """, String.class, id);
    }

    void replace(Document doc, List<TagView> tags) {
        jdbc.update("DELETE FROM document_tags WHERE document_id = ?", doc.getId());
        if (!tags.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO document_tags (document_id, tag_id, owner_id) VALUES (?, ?, ?)",
                    tags, 20, (ps, tag) -> {
                        ps.setLong(1, doc.getId());
                        ps.setLong(2, tag.id());
                        ps.setLong(3, doc.getOwnerId());
                    });
        }
    }

    void snapshot(Document doc) {
        jdbc.update("""
                INSERT INTO document_versions (document_id, version_number, title, content, created_at)
                VALUES (?, ?, ?, ?, ?)
                """, doc.getId(), doc.getVersionNumber(), doc.getTitle(), doc.getContent(),
                Timestamp.from(doc.getUpdatedAt()));
    }

    // Синхронно, до удаления строки справочника и в той же транзакции.
    @EventListener
    public void detach(CategoryService.Removing event) {
        reindex("""
                UPDATE documents SET category_id = NULL, revision = revision + 1, updated_at = ?
                WHERE owner_id = ? AND category_id = ?
                """, event.ownerId(), event.id());
    }

    @EventListener
    public void updateTag(TagService.Changed event) {
        reindex("""
                UPDATE documents SET revision = revision + 1, updated_at = ?
                WHERE owner_id = ? AND id IN (SELECT document_id FROM document_tags WHERE tag_id = ?)
                """, event.ownerId(), event.id());
        if (event.deleted()) {
            jdbc.update("DELETE FROM document_tags WHERE owner_id = ? AND tag_id = ?", event.ownerId(), event.id());
        }
    }

    private void reindex(String update, long owner, long id) {
        tasks.upsert(jdbc.query(update + " RETURNING id, revision, visibility",
                (rs, row) -> new Target(rs.getLong("id"), owner, rs.getLong("revision"),
                        "PUBLIC".equals(rs.getString("visibility"))), Timestamp.from(clock.instant()), owner, id));
    }
}
