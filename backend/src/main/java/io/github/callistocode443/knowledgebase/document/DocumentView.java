package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.category.CategoryService.CategoryView;
import io.github.callistocode443.knowledgebase.user.UserSummary;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DocumentView(long id, UserSummary owner, String title, String content, String html,
                           CategoryView category,
                           List<String> tags, String visibility, Integer versionNumber, long revision,
                           Instant createdAt, Instant updatedAt) {
}
