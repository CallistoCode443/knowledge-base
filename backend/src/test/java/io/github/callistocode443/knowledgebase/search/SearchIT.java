package io.github.callistocode443.knowledgebase.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import io.github.callistocode443.knowledgebase.PostgresTestConfig;
import io.github.callistocode443.knowledgebase.indexing.ElasticTestConfig;
import io.github.callistocode443.knowledgebase.indexing.IndexWorker;
import io.github.callistocode443.knowledgebase.security.AuthCookies;
import io.github.callistocode443.knowledgebase.security.TokenService;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"indexing.scheduled=true", "indexing.interval-ms=3600000"})
@AutoConfigureMockMvc
@Import({PostgresTestConfig.class, ElasticTestConfig.class})
@Sql("/search-corpus.sql")
class SearchIT {
    private static final String SEARCH = "/api/v1/search";
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IndexWorker worker;
    @Autowired private TokenService tokens;
    @Autowired private MockMvc mvc;
    @Autowired private ElasticsearchClient client;
    @Autowired private StringRedisTemplate redis;
    @Autowired private SearchCache cache;
    @Autowired private MeterRegistry metrics;
    @Autowired @Qualifier("redisServer") private GenericContainer<?> server;
    private Cookie alice;
    private Cookie bob;

    @BeforeEach
    void prepare() throws Exception {
        alice = session(1);
        bob = session(2);
        worker.rebuild();
    }

    private Cookie session(long id) {
        UUID sid = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO refresh_sessions (id, user_id, token_hash, created_at, expires_at)
                VALUES (?, ?, ?, now(), now() + interval '1 day')
                """, sid, id, ("%064d").formatted(id));
        return new Cookie(AuthCookies.ACCESS, tokens.issue(id, sid).access());
    }

    private ResultActions search(Cookie actor, String q, String options) throws Exception {
        return mvc.perform(get(SEARCH + options).param("q", q).cookie(actor));
    }

    @Test
    void ranksByFieldAndCountsDistinctTerms() throws Exception {
        search(alice, "SPRING", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].document.id", containsInAnyOrder(101, 102, 107)))
                .andExpect(jsonPath("$.items[2].document.id").value(102))
                .andExpect(jsonPath("$.items[0].score").isNumber())
                .andExpect(jsonPath("$.items[0].titleHighlight[0].matched").value(true))
                .andExpect(jsonPath("$.total").doesNotExist());
        search(alice, "spring spring машины absent", "").andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].document.id").value(101));
        search(alice, "машина run missing", "").andExpect(jsonPath("$.items[0].document.id").value(101));
        for (String code : new String[]{"C++", "C#", "Node.js"}) {
            search(alice, code, "").andExpect(jsonPath("$.items[0].document.id").value(105));
        }
        var filter = new SearchFilter(null, null, null, null, null, null, null, null, null);
        var query = SearchQuery.build(1, "spring", filter).query();
        var explanation = client.explain(r -> r.index(worker.readyIndex()).id("107").query(query), Void.class);
        assertThat(explanation.matched()).isTrue();
        assertThat(explanation.explanation().toString()).contains("title:spring", "boost * idf * tf", "k1", "avgdl");
    }

    @Test
    void filtersDatesTagsAndScopes() throws Exception {
        search(alice, "spring", "?tags=JAVA&tags=jwt&categoryId=1&visibility=PUBLIC")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].document.category.name").value("Secret"));
        search(bob, "spring", "?scope=PUBLIC&sort=CREATED_ASC")
                .andExpect(jsonPath("$.items[*].document.id", containsInAnyOrder(101, 103)))
                .andExpect(jsonPath("$.items[0].document.category").doesNotExist())
                .andExpect(jsonPath("$.items[0].score").doesNotExist());
        search(bob, "spring", "").andExpect(jsonPath("$.items[*].document.id", containsInAnyOrder(103, 104)));
        search(alice, "spring", "?sort=CREATED_ASC&createdFrom=2025-01-01T00:00:00Z&createdTo=2025-01-02T00:00:00Z")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].document.id").value(101));
        search(alice, "spring", "?sort=UPDATED_DESC&size=1").andExpect(jsonPath("$.items[0].document.id").value(107))
                .andExpect(jsonPath("$.hasNext").value(true));
        search(alice, "needle", "").andExpect(jsonPath("$.items[0].fragments.length()").value(3));
        search(alice, "spring", "?scope=PUBLIC&visibility=PUBLIC").andExpect(status().isBadRequest());
        search(alice, " ", "").andExpect(status().isBadRequest());
        search(alice, "x", "?page=100&size=100").andExpect(status().isBadRequest());
        mvc.perform(get(SEARCH).param("q", "spring")).andExpect(status().isUnauthorized());
    }

    @Test
    void staleHitsNeverExposeFragmentsOrShiftWindows() throws Exception {
        jdbc.update("UPDATE documents SET visibility = 'PRIVATE', revision = 1 WHERE id = 101");
        search(bob, "spring", "?scope=PUBLIC&sort=CREATED_ASC&size=1")
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.hasNext").value(true));
        jdbc.update("UPDATE documents SET content = 'changed', revision = 1 WHERE id = 102");
        jdbc.update("DELETE FROM documents WHERE id = 107");
        search(alice, "spring", "?sort=CREATED_ASC&size=1")
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.hasNext").value(false));
        search(bob, "spring", "?scope=PUBLIC&sort=CREATED_ASC&size=1&page=1")
                .andExpect(jsonPath("$.items[0].document.id").value(103));
    }

    @Test
    void preservesLiteralMarkupAndRejectsUnavailableSearch() throws Exception {
        jdbc.update("""
                UPDATE documents SET title = '<em>needle</em>', updated_at = '2025-03-01T00:00:00.000123Z'
                WHERE id = 106
                """);
        worker.rebuild();
        search(alice, "needle", "?updatedTo=2025-03-01T00:00:00.000124Z")
                .andExpect(jsonPath("$.items[0].titleHighlight[0].text").value("<em>"))
                .andExpect(jsonPath("$.items[0].titleHighlight[0].matched").value(false))
                .andExpect(jsonPath("$.items[0].titleHighlight[1].matched").value(true));
        search(alice, "needle", "?updatedTo=2025-03-01T00:00:00.000123Z")
                .andExpect(jsonPath("$.items").isEmpty());
        client.indices().deleteAlias(r -> r.index(worker.readyIndex()).name("knowledge_documents"));
        search(alice, "needle", "").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SEARCH_UNAVAILABLE"));
        mvc.perform(get("/api/v1/documents").cookie(alice)).andExpect(status().isOk());
    }

    private long calls() {
        return metrics.timer("kb.search.elasticsearch.duration").count();
    }

    private String generation(String scope) {
        return redis.opsForValue().get("kb:generation:" + scope);
    }

    private void updateTitle(String title, boolean publish) {
        jdbc.update("UPDATE documents SET title = ?, revision = revision + 1 WHERE id = 102", title);
        jdbc.update("""
                INSERT INTO indexing_tasks (document_id, owner_id, invalidate_public, operation, target_revision,
                                            created_at, updated_at, next_attempt_at)
                SELECT id, owner_id, ?, 'UPSERT', revision, now(), now(), now() FROM documents WHERE id = 102
                """, publish);
    }

    @Test
    void canonicalKeysIsolationTtlAndPageLimit() throws Exception {
        long before = calls();
        double hits = metrics.counter("kb.search.cache.hits").count();
        search(alice, "Spring", "?tags=jwt&tags=java").andExpect(status().isOk());
        search(alice, "SPRING", "?tags=Java&tags=jwt&tags=java&sort=RELEVANCE&scope=MY&page=0&size=20")
                .andExpect(jsonPath("$.items[0].document.id").value(101));
        assertThat(calls()).isEqualTo(before + 1);
        assertThat(metrics.counter("kb.search.cache.hits").count()).isEqualTo(hits + 1);
        String prefix = "kb:search:" + generation("global") + ":my:1:*";
        var keys = redis.keys(prefix);
        assertThat(keys).hasSize(1);
        String key = keys.iterator().next();
        assertThat(redis.getExpire(key)).isBetween(290L, 300L);
        assertThat(redis.opsForValue().get(key)).contains("revision", "total").doesNotContain("Secret", "Alice");
        search(bob, "spring", "?tags=jwt&tags=java").andExpect(jsonPath("$.items").isEmpty());
        assertThat(calls()).isEqualTo(before + 2);
        for (int i = 0; i < 2; i++) {
            search(alice, "spring", "?page=4").andExpect(jsonPath("$.items").isEmpty());
            search(alice, "spring", "?page=5").andExpect(status().isOk());
        }
        assertThat(calls()).isEqualTo(before + 5);
        var pages = redis.keys(prefix);
        assertThat(pages).hasSize(2);
        String empty = pages.stream().filter(k -> !key.equals(k)).findFirst().orElseThrow();
        assertThat(redis.getExpire(empty)).isBetween(20L, 30L);
    }

    @Test
    void publicHitRechecksAccessAndNewBatchInvalidatesOnlyAffectedScopes() throws Exception {
        search(alice, "spring", "?scope=PUBLIC").andExpect(jsonPath("$.items.length()").value(2));
        search(alice, "newterm", "").andExpect(jsonPath("$.items").isEmpty());
        search(bob, "newterm", "").andExpect(jsonPath("$.items").isEmpty());
        String other = generation("my:2");
        String shared = generation("public");
        long count = calls();
        jdbc.update("UPDATE documents SET visibility = 'PRIVATE', revision = 1 WHERE id = 101");
        search(bob, "spring", "?scope=PUBLIC").andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].document.id").value(103));
        assertThat(calls()).isEqualTo(count);
        updateTitle("newterm", false);
        worker.tick();
        search(alice, "newterm", "").andExpect(jsonPath("$.items[0].document.id").value(102));
        assertThat(generation("my:2")).isEqualTo(other);
        assertThat(generation("public")).isEqualTo(shared);
        jdbc.update("""
                INSERT INTO indexing_tasks (document_id, owner_id, invalidate_public, operation, target_revision,
                                            created_at, updated_at, next_attempt_at)
                VALUES (101, 1, true, 'UPSERT', 1, now(), now(), now())
                """);
        worker.tick();
        assertThat(generation("public")).isNotEqualTo(shared);
        String before = generation("global");
        worker.rebuild();
        assertThat(generation("global")).isNotEqualTo(before);
    }

    @Test
    void completionAfterInvalidationCannotSeedNewGeneration() {
        var filter = new SearchFilter(null, null, null, null, null, null, null, null, null);
        var query = SearchQuery.build(1, "late", filter);
        cache.load(1, query, filter, 0, 20, () -> {
            cache.invalidate(new IndexWorker.BatchVisible(Set.of(1L), false));
            return new SearchCache.Batch(List.of(), 0);
        });
        var result = cache.load(1, query, filter, 0, 20, () -> new SearchCache.Batch(List.of(), 9));
        assertThat(result.total()).isEqualTo(9);
    }

    @Test
    void redisTimeoutDoesNotBlockIndexingAndRecoveryRotatesGlobal() throws Exception {
        search(alice, "recovered", "").andExpect(jsonPath("$.items").isEmpty());
        String before = generation("global");
        double errors = metrics.counter("kb.search.cache.errors").count();
        updateTitle("recovered", false);
        server.execInContainer("redis-cli", "CLIENT", "PAUSE", "15000", "ALL");
        try {
            worker.tick();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM indexing_tasks", Integer.class)).isZero();
            search(alice, "recovered", "").andExpect(jsonPath("$.items[0].document.id").value(102));
            assertThat(metrics.counter("kb.search.cache.errors").count()).isGreaterThan(errors);
        } finally {
            server.execInContainer("redis-cli", "CLIENT", "UNPAUSE");
        }
        search(alice, "recovered", "").andExpect(jsonPath("$.items[0].document.id").value(102));
        assertThat(generation("global")).isNotEqualTo(before);
        long after = calls();
        search(alice, "recovered", "").andExpect(jsonPath("$.items[0].document.id").value(102));
        assertThat(calls()).isEqualTo(after);
    }

    @Test
    void exposesSearchMetricsOnlyAfterAuthentication() throws Exception {
        long before = calls();
        long searches = metrics.timer("kb.search.duration").count();
        String path = "/api/v1/metrics/kb.search.cache.hits";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        search(alice, "spring", "").andExpect(status().isOk());
        search(alice, "spring", "").andExpect(status().isOk());
        mvc.perform(get(path).cookie(alice)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("kb.search.cache.hits"));
        assertThat(metrics.counter("kb.search.cache.misses").count()).isPositive();
        assertThat(metrics.timer("kb.search.duration").count() - searches).isEqualTo(2);
        assertThat(calls() - before).isEqualTo(1);
    }
}
