package io.github.callistocode443.knowledgebase.search;

import io.github.callistocode443.knowledgebase.common.CatalogName;
import io.github.callistocode443.knowledgebase.document.DocumentQueries.Scope;
import io.github.callistocode443.knowledgebase.indexing.IndexWorker;
import io.github.callistocode443.knowledgebase.search.SearchService.Segment;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
class SearchCache {
    private static final String GENERATION = "kb:generation:";
    private static final String GLOBAL = GENERATION + "global";
    private static final String RANKING = "bm25-v1";
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private volatile boolean resetRequired = true;

    @Value("${search.cache.ttl:5m}")
    private Duration ttl;
    @Value("${search.cache.empty-ttl:30s}")
    private Duration emptyTtl;

    record Candidate(long id, long revision, Double score, List<Segment> title, List<List<Segment>> fragments) {}
    record Batch(List<Candidate> hits, long total) {}

    Batch load(long actor, SearchQuery query, SearchFilter filter, int page, int size, Supplier<Batch> fetch) {
        if (page >= 5) {
            return fetch.get();
        }
        String key;
        try {
            String scope = filter.scope() == Scope.PUBLIC ? "public" : "my:" + actor;
            String global = globalGeneration();
            key = "kb:search:" + global + ":" + scope + ":" + generation(GENERATION + scope)
                    + ":" + hash(query, filter, page, size);
            String value = redis.opsForValue().get(key);
            if (value != null) {
                var batch = json.readValue(value, Batch.class);
                metrics.counter("kb.search.cache.hits").increment();
                return batch;
            }
            metrics.counter("kb.search.cache.misses").increment();
        } catch (RuntimeException failure) {
            failed();
            return fetch.get();
        }
        // Keep the original key even if a concurrent indexing batch changes the generation.
        var batch = fetch.get();
        try {
            redis.opsForValue().set(key, json.writeValueAsString(batch), batch.hits().isEmpty() ? emptyTtl : ttl);
        } catch (RuntimeException failure) {
            failed();
        }
        return batch;
    }

    private String hash(SearchQuery query, SearchFilter f, int page, int size) {
        var tags = f.tags() == null ? List.of() : f.tags().stream()
                .map(tag -> CatalogName.parse(tag, 50).normalized()).distinct().sorted().toList();
        var key = new Object[]{RANKING, query.words(), tags, f.categoryId(), f.visibility(), f.createdFrom(),
                f.createdTo(), f.updatedFrom(), f.updatedTo(), f.sort() == null ? SearchFilter.Sort.RELEVANCE : f.sort(),
                page, size};
        try {
            var bytes = json.writeValueAsString(key).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String generation(String key) {
        var values = redis.opsForValue();
        String value = values.get(key);
        if (value == null) {
            values.setIfAbsent(key, token());
            value = values.get(key);
        }
        return java.util.Objects.requireNonNull(value);
    }

    private String globalGeneration() {
        if (resetRequired) {
            resetIfNeeded();
        }
        return generation(GLOBAL);
    }

    private synchronized void resetIfNeeded() {
        if (resetRequired) {
            redis.opsForValue().set(GLOBAL, token());
            resetRequired = false;
        }
    }

    @EventListener
    synchronized void switched(IndexWorker.AliasChanged event) {
        resetRequired = true;
        try {
            resetIfNeeded();
        } catch (RuntimeException failure) {
            failed();
        }
    }

    @EventListener
    synchronized void invalidate(IndexWorker.BatchVisible event) {
        var changes = new LinkedHashMap<String, String>();
        event.owners().forEach(owner -> changes.put(GENERATION + "my:" + owner, token()));
        if (event.publicChanged()) {
            changes.put(GENERATION + "public", token());
        }
        try {
            redis.opsForValue().multiSet(changes);
        } catch (RuntimeException failure) {
            failed();
        }
    }

    private synchronized void failed() {
        resetRequired = true;
        metrics.counter("kb.search.cache.errors").increment();
    }

    private static String token() {
        return UUID.randomUUID().toString();
    }
}
