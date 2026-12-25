package io.github.callistocode443.knowledgebase.search;

import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import io.github.callistocode443.knowledgebase.common.CatalogName;
import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.document.DocumentQueries.Scope;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

record SearchQuery(Query query, List<SortOptions> order, List<String> words) {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+(?:\\.[\\p{L}\\p{N}_]+)*(?:\\+\\+|#)?");
    private static final List<String> FIELDS = List.of(
            "title^4", "title.en^4", "title.ru^4", "headings^3", "headings.en^3", "headings.ru^3",
            "tags.text^2.5", "content", "content.ru", "content.en", "code^0.5");

    static SearchQuery build(long actor, String input, SearchFilter filter) {
        var words = WORD.matcher(input.toLowerCase(Locale.ROOT)).results()
                .map(m -> m.group()).distinct().limit(65).toList();
        if (words.isEmpty() || words.size() > 64) {
            throw invalid("Введите от 1 до 64 разных слов.");
        }
        var filters = new ArrayList<Query>();
        if (filter.scope() == Scope.PUBLIC) {
            if (filter.categoryId() != null || filter.visibility() != null) {
                throw invalid("Категория и видимость доступны только для личной библиотеки.");
            }
            filters.add(Query.of(q -> q.term(t -> t.field("visibility").value("PUBLIC"))));
        } else {
            filters.add(Query.of(q -> q.term(t -> t.field("ownerId").value(actor))));
            if (filter.categoryId() != null) {
                filters.add(Query.of(q -> q.term(t -> t.field("categoryId").value(filter.categoryId()))));
            }
            if (filter.visibility() != null) {
                filters.add(Query.of(q -> q.term(t -> t.field("visibility").value(filter.visibility().name()))));
            }
        }
        if (filter.tags() != null) {
            filter.tags().stream().map(t -> CatalogName.parse(t, 50).normalized()).distinct().forEach(tag ->
                    filters.add(Query.of(q -> q.term(t -> t.field("tags").value(tag)))));
        }
        dates(filters, "createdAt", filter.createdFrom(), filter.createdTo());
        dates(filters, "updatedAt", filter.updatedFrom(), filter.updatedTo());
        // One should clause per distinct word. Matches in different subfields share a single vote.
        var clauses = words.stream().map(word -> Query.of(q -> q.multiMatch(m -> m.fields(FIELDS).query(word))))
                .toList();
        var query = Query.of(q -> q.bool(b -> b.filter(filters).should(clauses)
                .minimumShouldMatch(Integer.toString((words.size() + 1) / 2))));
        var sort = filter.sort() == null ? SearchFilter.Sort.RELEVANCE : filter.sort();
        var primary = switch (sort) {
            case RELEVANCE -> SortOptions.of(s -> s.score(v -> v.order(SortOrder.Desc)));
            case CREATED_ASC -> field("createdAt", SortOrder.Asc);
            case CREATED_DESC -> field("createdAt", SortOrder.Desc);
            case UPDATED_ASC -> field("updatedAt", SortOrder.Asc);
            case UPDATED_DESC -> field("updatedAt", SortOrder.Desc);
        };
        return new SearchQuery(query, List.of(primary, field("id", SortOrder.Desc)), words);
    }

    private static SortOptions field(String name, SortOrder order) {
        return SortOptions.of(s -> s.field(f -> f.field(name).order(order)));
    }

    private static void dates(List<Query> filters, String name, Instant from, Instant to) {
        if (from != null) {
            filters.add(Query.of(q -> q.range(r -> r.date(d -> d.field(name).gte(from.toString())))));
        }
        if (to != null) {
            Instant millis = to.truncatedTo(ChronoUnit.MILLIS);
            Instant upper = millis.equals(to) ? millis : millis.plusMillis(1);
            filters.add(Query.of(q -> q.range(r -> r.date(d -> d.field(name).lt(upper.toString())))));
        }
    }

    static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }
}
