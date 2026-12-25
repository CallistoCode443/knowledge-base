package io.github.callistocode443.knowledgebase.search;

import io.github.callistocode443.knowledgebase.document.DocumentQueries.Scope;
import io.github.callistocode443.knowledgebase.document.Visibility;
import java.time.Instant;
import java.util.List;

public record SearchFilter(Scope scope, List<String> tags, Long categoryId, Visibility visibility,
                           Instant createdFrom, Instant createdTo, Instant updatedFrom, Instant updatedTo, Sort sort) {
    public enum Sort { RELEVANCE, CREATED_ASC, CREATED_DESC, UPDATED_ASC, UPDATED_DESC }
}
