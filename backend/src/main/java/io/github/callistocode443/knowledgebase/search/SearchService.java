package io.github.callistocode443.knowledgebase.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.HighlightField;
import co.elastic.clients.util.NamedValue;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.document.DocumentQueries;
import io.github.callistocode443.knowledgebase.document.DocumentQueries.Summary;
import io.github.callistocode443.knowledgebase.document.Page;
import io.github.callistocode443.knowledgebase.indexing.IndexWorker;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class SearchService {
    private static final int WINDOW = 10_000;
    private final ElasticsearchClient client;
    private final IndexWorker worker;
    private final DocumentQueries documents;

    record Segment(String text, boolean matched) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SearchHitView(Summary document, Double score, List<Segment> titleHighlight, List<List<Segment>> fragments) {}

    Page<SearchHitView> search(long actor, String input, SearchFilter filter, int page, int size) {
        long offset = Page.offset(page, size);
        if (offset >= WINDOW) {
            throw SearchQuery.invalid("Достигнут предел выдачи. Уточните запрос.");
        }
        var request = SearchQuery.build(actor, input, filter);
        String generation = worker.readyIndex();
        if (generation == null) {
            throw unavailable();
        }
        String marker = UUID.randomUUID().toString();
        var items = new ArrayList<SearchHitView>();
        int end = (int) offset + size;
        int cursor = (int) offset;
        boolean next = false;
        while (cursor < WINDOW) {
            int limit = Math.min(WINDOW - cursor, cursor < end ? size + 1 : 100);
            var hits = fetch(request, cursor, limit, marker);
            if (hits.isEmpty()) {
                break;
            }
            var ids = hits.stream().map(h -> Long.valueOf(h.id())).toArray(Long[]::new);
            var current = documents.accessible(actor, filter.scope(), ids).stream()
                    .collect(Collectors.toMap(Summary::id, Function.identity()));
            for (var hit : hits) {
                int position = cursor++;
                var doc = current.get(Long.valueOf(hit.id()));
                if (doc == null || hit.version() == null || hit.version() != doc.revision() + 1
                        || !within(doc.createdAt(), filter.createdFrom(), filter.createdTo())
                        || !within(doc.updatedAt(), filter.updatedFrom(), filter.updatedTo())) {
                    continue;
                }
                if (position >= end) {
                    next = true;
                    break;
                }
                var title = hit.highlight().getOrDefault("title", List.of());
                var fragments = hit.highlight().getOrDefault("content", List.of()).stream()
                        .limit(3).map(text -> segments(text, marker)).toList();
                items.add(new SearchHitView(doc, hit.score(), title.isEmpty()
                        ? List.of(new Segment(doc.title(), false)) : segments(title.getFirst(), marker), fragments));
            }
            if (next || hits.size() < limit) {
                break;
            }
        }
        if (!generation.equals(worker.readyIndex())) {
            throw unavailable();
        }
        return new Page<>(items, page, size, next);
    }

    // PostgreSQL retains sub-millisecond precision that the Elasticsearch date mapping discards.
    private static boolean within(Instant value, Instant from, Instant to) {
        return (from == null || !value.isBefore(from)) && (to == null || value.isBefore(to));
    }

    private List<Hit<Void>> fetch(SearchQuery request, int from, int size, String marker) {
        try {
            var response = client.search(s -> s.index("knowledge_documents").query(request.query())
                    .sort(request.order()).from(from).size(size).version(true).allowPartialSearchResults(false)
                    .source(src -> src.fetch(false)).trackTotalHits(t -> t.enabled(false))
                    .highlight(h -> h.preTags(marker).postTags(marker).maxAnalyzedOffset(999999)
                            .fields(NamedValue.of("title", HighlightField.of(f -> f.numberOfFragments(0)
                                    .matchedFields("title.ru", "title.en"))))
                            .fields(NamedValue.of("content", HighlightField.of(f -> f.fragmentSize(150).numberOfFragments(3)
                                    .matchedFields("content.ru", "content.en"))))), Void.class);
            if (response.timedOut()) {
                throw unavailable();
            }
            return response.hits().hits();
        } catch (IOException | ElasticsearchException e) {
            throw unavailable();
        }
    }

    private static List<Segment> segments(String text, String marker) {
        var result = new ArrayList<Segment>();
        String[] parts = text.split(marker, -1);
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty()) {
                result.add(new Segment(parts[i], i % 2 == 1));
            }
        }
        return result;
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_UNAVAILABLE", "Поиск временно недоступен.");
    }
}
