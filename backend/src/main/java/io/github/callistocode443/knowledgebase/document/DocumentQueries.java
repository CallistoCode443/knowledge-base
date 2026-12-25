package io.github.callistocode443.knowledgebase.document;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.callistocode443.knowledgebase.category.CategoryService.CategoryView;
import io.github.callistocode443.knowledgebase.common.CatalogName;
import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.user.UserSummary;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class DocumentQueries {
    private final JdbcTemplate jdbc;

    public enum Scope { MY, PUBLIC }
    enum Sort {
        CREATED_ASC("created_at ASC"), CREATED_DESC("created_at DESC"),
        UPDATED_ASC("updated_at ASC"), UPDATED_DESC("updated_at DESC");

        final String order;

        Sort(String order) {
            this.order = order;
        }
    }

    record Filter(Scope scope, List<String> tags, Long categoryId, Visibility visibility,
                  Instant createdFrom, Instant createdTo, Instant updatedFrom, Instant updatedTo, Sort sort) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Summary(long id, String title, UserSummary owner, List<String> tags, CategoryView category,
                   String visibility, Instant createdAt, Instant updatedAt, long revision) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Version(int versionNumber, String title, String content, Instant createdAt) {}

    Page<Summary> list(long actor, Filter filter, int page, int size) {
        boolean mine = filter.scope() != Scope.PUBLIC;
        if (!mine && (filter.categoryId() != null || filter.visibility() != null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Личные фильтры доступны только в MY.");
        }
        var sql = new StringBuilder(SUMMARY_SQL);
        var args = new ArrayList<Object>();
        if (mine) {
            sql.append("d.owner_id = ?");
            args.add(actor);
            if (filter.categoryId() != null) {
                sql.append(" AND d.category_id = ?");
                args.add(filter.categoryId());
            }
            if (filter.visibility() != null) {
                sql.append(" AND d.visibility = ?");
                args.add(filter.visibility().name());
            }
        } else {
            sql.append("d.visibility = 'PUBLIC'");
        }
        if (filter.tags() != null) {
            var labels = filter.tags().stream().map(t -> CatalogName.parse(t, 50).normalized()).distinct().toList();
            sql.append("""
                     AND ARRAY(SELECT t.name::text FROM document_tags dt JOIN tags t ON t.id = dt.tag_id
                               WHERE dt.document_id = d.id) @> ?::text[]
                    """);
            args.add(labels.toArray(String[]::new));
        }
        date(sql, args, "created_at >= ?", filter.createdFrom());
        date(sql, args, "created_at < ?", filter.createdTo());
        date(sql, args, "updated_at >= ?", filter.updatedFrom());
        date(sql, args, "updated_at < ?", filter.updatedTo());
        Sort sort = filter.sort() == null ? Sort.UPDATED_DESC : filter.sort();
        sql.append(" ORDER BY d.").append(sort.order).append(", d.id DESC LIMIT ? OFFSET ?");
        args.add(size + 1);
        args.add(Page.offset(page, size));
        return Page.of(jdbc.query(sql.toString(), summary(mine), args.toArray()), page, size);
    }

    private static final String SUMMARY_SQL = """
                SELECT d.id, d.title, d.owner_id, u.username, d.visibility, d.created_at, d.updated_at,
                       d.revision, c.id category_id, c.name category_name,
                       ARRAY(SELECT t.name FROM document_tags dt JOIN tags t ON t.id = dt.tag_id
                             WHERE dt.document_id = d.id ORDER BY t.name) labels
                FROM documents d JOIN users u ON u.id = d.owner_id
                LEFT JOIN categories c ON c.id = d.category_id
                WHERE
                """;

    public List<Summary> accessible(long actor, Scope scope, Long[] ids) {
        if (scope == Scope.PUBLIC) {
            return jdbc.query(SUMMARY_SQL + " d.visibility = 'PUBLIC' AND d.id = ANY (?)",
                    summary(false), (Object) ids);
        }
        return jdbc.query(SUMMARY_SQL + " d.owner_id = ? AND d.id = ANY (?)", summary(true), actor, ids);
    }

    private static RowMapper<Summary> summary(boolean mine) {
        return (rs, row) -> new Summary(rs.getLong("id"), rs.getString("title"),
                new UserSummary(rs.getLong("owner_id"), rs.getString("username")),
                List.of((String[]) rs.getArray("labels").getArray()),
                mine && rs.getObject("category_id") != null
                        ? new CategoryView(rs.getLong("category_id"), rs.getString("category_name")) : null,
                rs.getString("visibility"), rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(), rs.getLong("revision"));
    }

    private static void date(StringBuilder sql, List<Object> args, String condition, Instant date) {
        if (date != null) {
            sql.append(" AND d.").append(condition);
            args.add(Timestamp.from(date));
        }
    }

    Page<Version> history(long id, int page, int size) {
        var rows = jdbc.query("""
                SELECT version_number, title, created_at FROM document_versions
                WHERE document_id = ? ORDER BY version_number DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new Version(rs.getInt(1), rs.getString(2), null, rs.getTimestamp(3).toInstant()),
                id, size + 1, Page.offset(page, size));
        return Page.of(rows, page, size);
    }

    Version version(long id, int number) {
        return jdbc.query("""
                SELECT title, content, created_at FROM document_versions
                WHERE document_id = ? AND version_number = ?
                """, (rs, row) -> new Version(number, rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()),
                id, number).stream().findFirst().orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "Версия не найдена."));
    }
}
