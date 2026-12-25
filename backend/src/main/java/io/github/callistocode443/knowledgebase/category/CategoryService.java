package io.github.callistocode443.knowledgebase.category;

import io.github.callistocode443.knowledgebase.common.CatalogName;
import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class CategoryService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public record CategoryView(long id, String name) {
    }

    public record Removing(long ownerId, long id) {
    }

    public List<CategoryView> list(long owner) {
        return jdbc.query("SELECT id, name FROM categories WHERE owner_id = ? ORDER BY normalized_name",
                (rs, row) -> new CategoryView(rs.getLong(1), rs.getString(2)), owner);
    }

    public CategoryView require(long owner, long id) {
        return jdbc.query("SELECT name FROM categories WHERE owner_id = ? AND id = ? FOR SHARE",
                (rs, row) -> new CategoryView(id, rs.getString(1)), owner, id)
                .stream().findFirst().orElseThrow(CategoryService::missing);
    }

    public CategoryView resolve(long owner, String input) {
        var name = CatalogName.parse(input, 100);
        var now = Timestamp.from(clock.instant());
        return jdbc.queryForObject("""
                INSERT INTO categories (owner_id, name, normalized_name, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (owner_id, normalized_name) DO UPDATE SET name = categories.name
                RETURNING id, name
                """, (rs, row) -> new CategoryView(rs.getLong(1), rs.getString(2)),
                owner, name.value(), name.normalized(), now, now);
    }

    public CategoryView create(long owner, String input) {
        var name = CatalogName.parse(input, 100);
        var now = Timestamp.from(clock.instant());
        try {
            long id = jdbc.queryForObject("""
                    INSERT INTO categories (owner_id, name, normalized_name, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, owner, name.value(), name.normalized(), now, now);
            return new CategoryView(id, name.value());
        } catch (DuplicateKeyException duplicate) {
            throw taken();
        }
    }

    public CategoryView rename(long owner, long id, String input) {
        var name = CatalogName.parse(input, 100);
        try {
            if (jdbc.update("""
                    UPDATE categories SET name = ?, normalized_name = ?, updated_at = ?
                    WHERE owner_id = ? AND id = ?
                    """, name.value(), name.normalized(), Timestamp.from(clock.instant()), owner, id) == 0) {
                throw missing();
            }
            return new CategoryView(id, name.value());
        } catch (DuplicateKeyException duplicate) {
            throw taken();
        }
    }

    public void delete(long owner, long id) {
        if (jdbc.queryForList("SELECT id FROM categories WHERE owner_id = ? AND id = ? FOR UPDATE",
                Long.class, owner, id).isEmpty()) {
            throw missing();
        }
        events.publishEvent(new Removing(owner, id));
        jdbc.update("DELETE FROM categories WHERE owner_id = ? AND id = ?", owner, id);
    }

    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "Категория не найдена.");
    }

    private static ApiException taken() {
        return new ApiException(HttpStatus.CONFLICT, "NAME_TAKEN", "Категория уже существует.");
    }
}
