package io.github.callistocode443.knowledgebase;

import io.github.callistocode443.knowledgebase.category.CategoryService;
import io.github.callistocode443.knowledgebase.document.DocumentInput;
import io.github.callistocode443.knowledgebase.document.DocumentService;
import io.github.callistocode443.knowledgebase.indexing.IndexingTasks;
import io.github.callistocode443.knowledgebase.security.AuthCookies;
import io.github.callistocode443.knowledgebase.security.TokenService;
import io.github.callistocode443.knowledgebase.tag.TagService;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.mock.web.MockMultipartFile;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class LibraryIT {
    private static final String DOCS = "/api/v1/documents";
    private static final String TAGS = "/api/v1/tags";
    private static final String CATEGORIES = "/api/v1/categories";
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private TokenService tokens;
    @Autowired private TagService tags;
    @Autowired private CategoryService categories;
    @Autowired private DocumentService documents;
    @Autowired private IndexingTasks tasks;
    @Autowired private TransactionTemplate tx;
    private final UserProfile alice = new UserProfile(1, "Alice", "alice@example.com", Instant.EPOCH);
    private Cookie first;
    private Cookie other;

    @BeforeEach
    void prepare() {
        jdbc.execute("TRUNCATE users, indexing_tasks CASCADE");
        first = session(1, "Alice");
        other = session(2, "Bob");
    }

    private Cookie session(long id, String name) {
        UUID sid = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, username, email, password_hash, created_at, updated_at)
                VALUES (?, ?, ?, 'unused', now(), now())
                """, id, name, name.toLowerCase(java.util.Locale.ROOT) + "@example.com");
        jdbc.update("""
                INSERT INTO refresh_sessions (id, user_id, token_hash, created_at, expires_at)
                VALUES (?, ?, ?, now(), now() + interval '1 day')
                """, sid, id, ("%064d").formatted(id));
        return new Cookie(AuthCookies.ACCESS, tokens.issue(id, sid).access());
    }

    private ResultActions send(Cookie actor, AbstractMockHttpServletRequestBuilder<?> request, String body) throws Exception {
        var response = mvc.perform(get("/api/v1/auth/csrf")).andReturn().getResponse();
        var csrf = json.readTree(response.getContentAsByteArray());
        if (body != null) {
            request.contentType("application/json").content(body);
        }
        return mvc.perform(request.cookie(actor, response.getCookie("KB-XSRF-TOKEN"))
                .header(csrf.get("headerName").asString(), csrf.get("token").asString()));
    }

    @Test
    void fullReplacementRequiresExplicitCategoryAndUnlinksWithoutNewSnapshot() throws Exception {
        long id = categories.create(1, "Notes").id();
        var doc = documents.create(alice, new DocumentInput("Note", "body", id, List.of("JAVA")));
        String path = DOCS + "/" + doc.id();
        mvc.perform(get(path).cookie(first)).andExpect(jsonPath("$.category.name").value("Notes"));
        send(first, put(path), """
                {"title":"Note","content":"body","tags":[],"revision":0}
                """).andExpect(status().isBadRequest());
        send(first, put(path), """
                {"title":"Note","content":"body","tags":[],"revision":0,"categoryId":null}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.category").doesNotExist())
                .andExpect(jsonPath("$.versionNumber").value(1));
        assertThat(count("SELECT COUNT(*) FROM document_versions")).isOne();
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    @Test
    void namesAreNormalizedAndPrivate() throws Exception {
        send(first, post(CATEGORIES), "{\"name\":\"  Spring   Boot \"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Spring Boot"));
        send(first, post(CATEGORIES), "{\"name\":\"spring boot\"}").andExpect(status().isConflict());
        send(other, post(CATEGORIES), "{\"name\":\"spring boot\"}").andExpect(status().isCreated());
        mvc.perform(get(CATEGORIES).cookie(first)).andExpect(jsonPath("$.length()").value(1));
        for (String name : List.of("C++", "C#")) {
            send(first, post(TAGS), "{\"name\":\"" + name + "\"}").andExpect(status().isCreated());
        }
        send(first, post(TAGS), "{\"name\":\" c++ \"}").andExpect(status().isConflict());
        send(other, post(TAGS), "{\"name\":\"C++\"}").andExpect(status().isCreated());
        mvc.perform(get(TAGS).cookie(first)).andExpect(jsonPath("$.length()").value(2));
        long id = count("SELECT id FROM tags WHERE owner_id = 1 AND name = 'c#'");
        send(other, patch(TAGS + "/" + id), "{\"name\":\"java\"}").andExpect(status().isNotFound());
        send(other, delete(TAGS + "/" + id), "").andExpect(status().isNotFound());
    }

    @Test
    void databaseRejectsForeignLinks() throws Exception {
        long category = categories.create(2, "Foreign").id();
        long tag = tags.create(2, "Foreign").id();
        var doc = documents.create(alice, new DocumentInput("Mine", "body", null, null));
        assertThatThrownBy(() -> jdbc.update("UPDATE documents SET category_id = ?", category))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO document_tags VALUES (?, ?, 1)", doc.id(), tag))
                .isInstanceOf(DataIntegrityViolationException.class);
        send(first, post(DOCS), "{\"content\":\"x\",\"categoryId\":" + category + "}")
                .andExpect(status().isNotFound());
        mvc.perform(get(DOCS + "/" + doc.id()).cookie(other)).andExpect(status().isNotFound());
        send(other, delete(DOCS + "/" + doc.id() + "?revision=0"), "").andExpect(status().isNotFound());
    }

    @Test
    void staleWritesFailAndOnlyTitleOrBodyCreateSnapshots() throws Exception {
        var created = send(first, post(DOCS), """
                {"title":"First","content":"body","tags":["Java","java"]}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.tags.length()").value(1)).andReturn().getResponse();
        String path = created.getHeader("Location");
        mvc.perform(get(path).cookie(first)).andExpect(jsonPath("$.versionNumber").value(1));
        String edit = """
                {"title":"Second","content":"body2","tags":["java"],"categoryId":null,"revision":0}
                """;
        send(first, put(path), edit).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        send(first, put(path), edit).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
        send(first, delete(path + "?revision=0"), "").andExpect(status().isConflict());
        String metadata = """
                {"title":"Second","content":"body2","tags":["new"],"categoryId":null,"revision":1}
                """;
        send(first, put(path), metadata).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        send(first, put(path), metadata.replace(":1}", ":2}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2));
        assertThat(count("SELECT COUNT(*) FROM document_versions")).isEqualTo(2);
        send(first, delete(path + "?revision=2"), "").andExpect(status().isNoContent());
        assertThat(count("SELECT COUNT(*) FROM document_versions")).isZero();
        assertThat(count("SELECT COUNT(*) FROM document_tags")).isZero();
        assertThat(count("SELECT target_revision FROM indexing_tasks WHERE operation = 'DELETE'")).isEqualTo(3);
    }

    @Test
    void transactionRollsBackSnapshotTagsAndQueueTogether() {
        tx.executeWithoutResult(status -> {
            documents.create(alice, new DocumentInput("Test", "body", null, List.of("new")));
            assertThat(count("SELECT COUNT(*) FROM indexing_tasks")).isOne();
            status.setRollbackOnly();
        });
        for (String table : List.of("documents", "tags", "document_versions", "document_tags", "indexing_tasks")) {
            assertThat(count("SELECT COUNT(*) FROM " + table)).as(table).isZero();
        }
    }

    @Test
    void queueKeepsLatestRevisionAndPublicInvalidation() {
        tx.executeWithoutResult(status -> {
            for (int i = 1; i <= 5; i++) {
                tasks.upsert(List.of(new IndexingTasks.Target(10, 1, i, i == 2)));
            }
            assertThat(count("SELECT target_revision FROM indexing_tasks WHERE invalidate_public")).isEqualTo(5);
            tasks.delete(new IndexingTasks.Target(10, 1, 6, false));
            tasks.upsert(List.of(new IndexingTasks.Target(10, 1, 5, false)));
        });
        assertThat(count("""
                SELECT COUNT(*) FROM indexing_tasks WHERE operation = 'DELETE' AND target_revision = 6
                AND invalidate_public AND owner_id = 1
                """)).isOne();
    }

    @Test
    void thousandDocumentsKeepTheirOriginalSnapshots() {
        long tag = tags.create(1, "Java").id();
        long category = categories.create(1, "Backend").id();
        jdbc.update("""
                INSERT INTO documents (owner_id, category_id, title, content, created_at, updated_at)
                SELECT 1, ?, 'Title', 'Body', now(), now() FROM generate_series(1, 1000)
                """, category);
        jdbc.update("""
                INSERT INTO document_versions (document_id, version_number, title, content, created_at)
                SELECT id, 1, title, content, created_at FROM documents
                """);
        jdbc.update("INSERT INTO document_tags SELECT id, ?, owner_id FROM documents", tag);
        tags.rename(1, tag, "JVM");
        assertThat(count("SELECT COUNT(*) FROM indexing_tasks WHERE target_revision = 1")).isEqualTo(1000);
        tags.delete(1, tag);
        categories.delete(1, category);
        assertThat(count("SELECT COUNT(*) FROM document_tags")).isZero();
        assertThat(count("SELECT COUNT(*) FROM documents WHERE category_id IS NULL AND revision = 3")).isEqualTo(1000);
        assertThat(count("SELECT COUNT(*) FROM indexing_tasks WHERE target_revision = 3")).isEqualTo(1000);
        assertThat(count("SELECT COUNT(*) FROM document_versions")).isEqualTo(1000);
    }

    @Test
    void fileAndJsonShareImportAndPreviewDoesNotPersist() throws Exception {
        String body = "# Note\n\n**Hello**";
        String raw = "---\ncategory: Work\ntags: [Java, JAVA]\nowner: 2\nvisibility: PUBLIC\n---\n" + body;
        String preview = send(first, post(DOCS + "/preview"), json.writeValueAsString(Map.of("content", body)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(count("SELECT count(*) FROM documents")).isZero();
        var file = new MockMultipartFile("file", "test.md", "text/markdown", raw.getBytes(StandardCharsets.UTF_8));
        send(first, multipart(DOCS + "/import").file(file), null)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.title").value("Note"))
                .andExpect(jsonPath("$.content").value(body)).andExpect(jsonPath("$.owner.id").value(1))
                .andExpect(jsonPath("$.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.html").value(json.readTree(preview).get("html").asString()));
        send(first, post(DOCS), json.writeValueAsString(Map.of("content", raw)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.category.name").value("Work"))
                .andExpect(jsonPath("$.tags.length()").value(1));
        assertThat(count("SELECT count(*) FROM documents")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM categories")).isOne();
        assertThat(count("SELECT count(*) FROM tags")).isOne();
        send(first, multipart(DOCS + "/import").file(file).file(file), null).andExpect(status().isBadRequest());
    }

    @Test
    void invalidImportRollsBack() throws Exception {
        for (String tagsYaml : List.of("[ok, ' ']", "[" + "abc,".repeat(21) + "]")) {
            String raw = "---\ncategory: Work\ntags: " + tagsYaml + "\n---\nbody";
            send(first, post(DOCS), json.writeValueAsString(Map.of("content", raw))).andExpect(status().isBadRequest());
        }
        var tooBig = new MockMultipartFile("file", "test.md", null, new byte[5242881]);
        send(first, multipart(DOCS + "/import").file(tooBig), null).andExpect(status().is(413));
        var binary = new MockMultipartFile("file", "test.md", null, new byte[]{-1});
        send(first, multipart(DOCS + "/import").file(binary), null).andExpect(status().isBadRequest());
        var wrong = new MockMultipartFile("file", "test.txt", null, new byte[0]);
        send(first, multipart(DOCS + "/import").file(wrong), null).andExpect(status().is(415));
        assertThat(count("SELECT count(*) FROM categories")).isZero();
        assertThat(count("SELECT count(*) FROM documents")).isZero();
    }

    @Test
    void publishedHistoryIsPrivateAndRestoreKeepsCurrentMetadata() throws Exception {
        long id = documents.create(alice, new DocumentInput("Old", "Body", null, List.of("old"))).id();
        String path = DOCS + "/" + id;
        mvc.perform(get(path).cookie(other)).andExpect(status().isNotFound());
        send(first, patch(path + "/visibility"), "{\"visibility\":\"PUBLIC\",\"revision\":0}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.versionNumber").value(1));
        long category = categories.create(1, "Secret").id();
        String edit = """
                {"title":"New","content":"New body","categoryId":%d,"tags":["Alpha","Beta"],"revision":1}
                """.formatted(category);
        send(other, put(path), edit).andExpect(status().isForbidden());
        send(first, put(path), edit).andExpect(status().isOk());
        mvc.perform(get(path).cookie(other)).andExpect(jsonPath("$.title").value("New"))
                .andExpect(jsonPath("$.category").doesNotExist()).andExpect(jsonPath("$.owner.email").doesNotExist())
                .andExpect(jsonPath("$.versionNumber").doesNotExist());
        mvc.perform(get(path + "/versions").cookie(other)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/versions/1").cookie(first)).andExpect(jsonPath("$.content").value("Body"));
        mvc.perform(get(DOCS + "?scope=PUBLIC&tags=ALPHA&tags=beta").cookie(other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].title").value("New"))
                .andExpect(jsonPath("$.items[0].category").doesNotExist());
        mvc.perform(get(DOCS + "?scope=PUBLIC&tags=alpha&tags=missing").cookie(other))
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(DOCS + "?scope=PUBLIC&categoryId=1").cookie(first)).andExpect(status().isBadRequest());
        String restore = path + "/versions/1/restore";
        send(other, post(restore), "{\"revision\":2}").andExpect(status().isForbidden());
        send(first, post(restore), "{\"revision\":1}").andExpect(status().isConflict());
        send(first, post(restore), "{\"revision\":2}").andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[0]").value("alpha")).andExpect(jsonPath("$.category.id").value(category))
                .andExpect(jsonPath("$.versionNumber").value(3)).andExpect(jsonPath("$.visibility").value("PUBLIC"));
        mvc.perform(get(path).cookie(other)).andExpect(jsonPath("$.title").value("Old"))
                .andExpect(jsonPath("$.content").value("Body"));
        mvc.perform(get(path + "/versions?size=1").cookie(first)).andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.items[0].versionNumber").value(3));
        send(first, patch(path + "/visibility"), "{\"visibility\":\"PRIVATE\",\"revision\":3}")
                .andExpect(status().isOk());
        mvc.perform(get(path).cookie(other)).andExpect(status().isNotFound());
    }

    @Test
    void pagesUseStableOrderAndHalfOpenDates() throws Exception {
        for (String title : List.of("A", "B", "C")) {
            documents.create(alice, new DocumentInput(title, "x", null, null));
        }
        jdbc.update("UPDATE documents SET created_at = '2025-01-01T00:00:00Z'");
        String query = DOCS + "?sort=CREATED_ASC&size=2&visibility=PRIVATE&createdFrom=2025-01-01T00:00:00Z";
        mvc.perform(get(query).cookie(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].title").value("C")).andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get(query + "&page=1").cookie(first)).andExpect(jsonPath("$.items[0].title").value("A"))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get(DOCS + "?createdTo=2025-01-01T00:00:00Z").cookie(first)).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(DOCS).cookie(other)).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(DOCS + "?size=101").cookie(first)).andExpect(status().isBadRequest());
    }
}
