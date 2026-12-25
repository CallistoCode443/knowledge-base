package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.category.CategoryService.CategoryView;
import io.github.callistocode443.knowledgebase.user.UserSummary;
import java.time.Instant;
import java.util.List;

public record DocumentView(long id, UserSummary owner, String title, String content, CategoryView category,
                           List<String> tags, String visibility, int versionNumber, long revision,
                           Instant createdAt, Instant updatedAt) {
}
