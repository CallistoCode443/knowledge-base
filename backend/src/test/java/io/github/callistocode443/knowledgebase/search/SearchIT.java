package io.github.callistocode443.knowledgebase.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import io.github.callistocode443.knowledgebase.PostgresTestConfig;
import io.github.callistocode443.knowledgebase.indexing.ElasticTestConfig;
import io.github.callistocode443.knowledgebase.indexing.IndexWorker;
import io.github.callistocode443.knowledgebase.security.AuthCookies;
import io.github.callistocode443.knowledgebase.security.TokenService;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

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
}
