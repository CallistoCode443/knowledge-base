package io.github.callistocode443.knowledgebase.indexing;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import io.github.callistocode443.knowledgebase.PostgresTestConfig;
import io.github.callistocode443.knowledgebase.document.DocumentInput;
import io.github.callistocode443.knowledgebase.document.DocumentService;
import io.github.callistocode443.knowledgebase.indexing.IndexQueue.Job;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import static io.github.callistocode443.knowledgebase.indexing.DocumentIndex.ALIAS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"indexing.scheduled=true", "indexing.interval-ms=3600000"})
@Import({PostgresTestConfig.class, IndexingIT.Config.class})
class IndexingIT {
    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        GenericContainer<?> elastic() {
            return new GenericContainer<>("docker.elastic.co/elasticsearch/elasticsearch:9.4.2")
                    .withEnv("discovery.type", "single-node")
                    .withEnv("xpack.security.enabled", "false")
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
                    .withExposedPorts(9200).waitingFor(Wait.forHttp("/").forPort(9200));
        }

        @Bean
        DynamicPropertyRegistrar address(GenericContainer<?> elastic) {
            return registry -> registry.add("spring.elasticsearch.uris",
                    () -> "http://" + elastic.getHost() + ":" + elastic.getMappedPort(9200));
        }
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ElasticsearchClient client;
    @Autowired private DocumentIndex index;
    @Autowired private IndexSchedule schedule;
    @Autowired private IndexQueue queue;
    @Autowired private DocumentService documents;
    private final UserProfile user = new UserProfile(1, "Alice", "alice@example.com", Instant.EPOCH);

    @BeforeEach
    void prepare() throws IOException {
        jdbc.execute("TRUNCATE users, indexing_tasks CASCADE");
        jdbc.update("""
                INSERT INTO users (id, username, email, password_hash, created_at, updated_at)
                VALUES (1, 'Alice', 'alice@example.com', 'unused', now(), now())
                """);
        new IndexWorker(index, queue).rebuild();
    }

    private long create(String title) {
        return documents.create(user, new DocumentInput(title, "## Hello\n\n**текст**\n\n~~~\nC++\n~~~",
                null, List.of("JAVA"))).id();
    }

    private Map<?, ?> source(long id) throws IOException {
        return client.get(r -> r.index(ALIAS).id(Long.toString(id)), Map.class).source();
    }

    @Test
    void analyzesFieldsAndRejectsLateWrites() throws IOException {
        assertThat(index.current()).startsWith(ALIAS + "_v");
        var tokens = client.indices().analyze(r -> r.index(ALIAS).field("code").text("C++ C# Node.js")).tokens();
        assertThat(tokens.stream().map(t -> t.token())).containsExactly("c++", "c#", "node.js");
        for (String field : List.of("title.ru", "content.en")) {
            String text = field.endsWith("ru") ? "машины машина" : "running runs";
            var terms = client.indices().analyze(r -> r.index(ALIAS).field(field).text(text)).tokens();
            assertThat(terms).hasSize(2);
            assertThat(terms.getFirst().token()).isEqualTo(terms.getLast().token());
        }
        long id = create("Old");
        var stale = queue.pending();
        documents.replace(user, id, new DocumentInput("New", "## Hello\n\n**текст**\n\n~~~\nC++\n~~~",
                null, List.of("JAVA")), 0);
        var worker = new IndexWorker(index, queue);
        worker.process(stale);
        assertThat(queue.outstanding()).isTrue();
        worker.tick();
        index.write(ALIAS, stale);
        var data = source(id);
        assertThat(data.get("title")).isEqualTo("New");
        assertThat(data.get("headings")).isEqualTo(List.of("Hello"));
        assertThat(data.get("content")).isEqualTo("текст");
        assertThat(data.get("code")).isEqualTo("C++");
        assertThat(data.get("tags")).isEqualTo(List.of("java"));
        documents.delete(1, id, 1);
        var deletion = queue.pending();
        worker.process(deletion);
        worker.process(deletion);
        index.write(ALIAS, stale);
        assertThat(source(id)).isNull();
        assertThat(queue.outstanding()).isFalse();
    }

    @Test
    void rebuildKeepsOldAliasOnFailureAndReplaysConcurrentChanges() throws IOException {
        long a = create("A");
        long b = create("B");
        new IndexWorker(index, queue).tick();
        String old = index.current();
        var broken = new DocumentIndex(client) {
            @Override
            long count(String name) {
                return -1;
            }
        };
        assertThatThrownBy(() -> new IndexWorker(broken, queue).rebuild()).isInstanceOf(IOException.class);
        assertThat(index.current()).isEqualTo(old);
        var concurrent = new DocumentIndex(client) {
            @Override
            void activate(String previous, String next) throws IOException {
                documents.delete(1, b, 0);
                documents.replace(user, a, new DocumentInput("Edited", "x", null, List.of()), 0);
                super.activate(previous, next);
            }
        };
        var worker = new IndexWorker(concurrent, queue);
        worker.rebuild();
        assertThat(worker.readyIndex()).isEqualTo(index.current()).isNotEqualTo(old);
        assertThat(index.count(old)).isEqualTo(2);
        assertThat(source(a).get("title")).isEqualTo("Edited");
        assertThat(source(b)).isNull();
        assertThat(queue.outstanding()).isFalse();
    }

    @Test
    void partialFailureTimeoutAndRecoveryAfterRestart() throws IOException {
        create("A");
        long b = create("B");
        long c = create("C");
        var partial = new DocumentIndex(client) {
            @Override
            List<Result> write(String target, List<Job> jobs) {
                return List.of(new Result(true, 200, ""), new Result(false, 400, "mapping"),
                        new Result(false, 429, "busy"));
            }
        };
        new IndexWorker(partial, queue).tick();
        assertThat(jdbc.queryForList("SELECT status FROM indexing_tasks ORDER BY id", String.class))
                .containsExactly("FAILED", "PENDING");
        assertThat(queue.pending()).isEmpty();
        documents.replace(user, b, new DocumentInput("Edited", "x", null, List.of()), 0);
        jdbc.update("UPDATE indexing_tasks SET next_attempt_at = now(), attempts = 10");
        var timeout = new DocumentIndex(client) {
            @Override
            List<Result> write(String target, List<Job> jobs) throws IOException {
                throw new SocketTimeoutException();
            }
        };
        new IndexWorker(timeout, queue).tick();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM indexing_tasks WHERE next_attempt_at - updated_at = interval '5 minutes'
                AND last_error = 'SocketTimeoutException'
                """, Integer.class)).isEqualTo(2);
        jdbc.update("UPDATE indexing_tasks SET next_attempt_at = now()");
        schedule.run();
        assertThat(queue.outstanding()).isFalse();
        assertThat(source(c).get("title")).isEqualTo("C");
    }

    @Test
    void boundsBatchesByDocumentCountAndInputBytes() {
        jdbc.update("""
                INSERT INTO documents (owner_id, title, content, created_at, updated_at)
                SELECT 1, 'Title', 'Body', now(), now() FROM generate_series(1, 101)
                """);
        jdbc.update("""
                INSERT INTO indexing_tasks (document_id, owner_id, invalidate_public, operation, target_revision,
                                            created_at, updated_at, next_attempt_at)
                SELECT id, 1, false, 'UPSERT', 0, now(), now(), now() FROM documents ORDER BY id
                """);
        assertThat(queue.pending()).hasSize(100);
        jdbc.update("""
                UPDATE documents SET content = repeat('a', 4500000)
                WHERE id IN (SELECT id FROM documents ORDER BY id LIMIT 2)
                """);
        assertThat(queue.pending()).hasSize(1);
        assertThat(queue.scan(0, queue.lastId())).hasSize(1);
    }
}
