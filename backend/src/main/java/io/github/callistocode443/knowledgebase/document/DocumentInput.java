package io.github.callistocode443.knowledgebase.document;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record DocumentInput(String title, @NotNull String content, Long categoryId,
                            @Size(max = 20) List<String> tags) {
}
