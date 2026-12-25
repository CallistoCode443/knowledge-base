package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;

public record Page<T>(List<T> items, int page, int size, boolean hasNext) {
    public static long offset(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Проверьте номер и размер страницы.");
        }
        return (long) page * size;
    }

    static <T> Page<T> of(List<T> rows, int page, int size) {
        return new Page<>(rows.stream().limit(size).toList(), page, size, rows.size() > size);
    }
}
