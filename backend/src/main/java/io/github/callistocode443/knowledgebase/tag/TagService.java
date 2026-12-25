package io.github.callistocode443.knowledgebase.tag;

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
public class TagService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public record TagView(long id, String name) {
    }

    public record Changed(long ownerId, long id, boolean deleted) {
    }

    public List<TagView> list(long owner) {
        return jdbc.query("SELECT id, name FROM tags WHERE owner_id = ? ORDER BY name",
                (rs, row) -> new TagView(rs.getLong(1), rs.getString(2)), owner);
    }

    public TagView create(long owner, String input) {
        String name = CatalogName.parse(input, 50).normalized();
        try {
            long id = jdbc.queryForObject("INSERT INTO tags (owner_id, name, created_at) VALUES (?, ?, ?) RETURNING id",
                    Long.class, owner, name, Timestamp.from(clock.instant()));
            return new TagView(id, name);
        } catch (DuplicateKeyException duplicate) {
            throw taken();
        }
    }

    public List<TagView> resolve(long owner, List<String> names) {
        return names.stream().map(name -> CatalogName.parse(name, 50).normalized()).distinct().sorted()
                .map(name -> {
                    long id = jdbc.queryForObject("""
                            INSERT INTO tags (owner_id, name, created_at) VALUES (?, ?, ?)
                            ON CONFLICT (owner_id, name) DO UPDATE SET name = EXCLUDED.name RETURNING id
                            """, Long.class, owner, name, Timestamp.from(clock.instant()));
                    return new TagView(id, name);
                }).toList();
    }

    public TagView rename(long owner, long id, String input) {
        String name = CatalogName.parse(input, 50).normalized();
        if (!lock(owner, id).equals(name)) {
            try {
                jdbc.update("UPDATE tags SET name = ? WHERE owner_id = ? AND id = ?", name, owner, id);
            } catch (DuplicateKeyException duplicate) {
                throw taken();
            }
            events.publishEvent(new Changed(owner, id, false));
        }
        return new TagView(id, name);
    }

    public void delete(long owner, long id) {
        lock(owner, id);
        events.publishEvent(new Changed(owner, id, true));
        jdbc.update("DELETE FROM tags WHERE owner_id = ? AND id = ?", owner, id);
    }

    private String lock(long owner, long id) {
        return jdbc.queryForList("SELECT name FROM tags WHERE owner_id = ? AND id = ? FOR UPDATE",
                String.class, owner, id).stream().findFirst().orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "TAG_NOT_FOUND", "Тег не найден."));
    }

    private static ApiException taken() {
        return new ApiException(HttpStatus.CONFLICT, "NAME_TAKEN", "Тег уже существует.");
    }
}
