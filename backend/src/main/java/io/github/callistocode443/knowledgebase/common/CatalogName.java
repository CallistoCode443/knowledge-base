package io.github.callistocode443.knowledgebase.common;

import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import java.util.Locale;
import org.springframework.http.HttpStatus;

public record CatalogName(String value, String normalized) {
    public static CatalogName parse(String input, int limit) {
        String name = input == null ? "" : input.replaceAll("(?U)\\s+", " ").strip();
        String key = name.toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.contains("\0") || name.codePointCount(0, name.length()) > limit
                || key.codePointCount(0, key.length()) > limit) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Название должно содержать от 1 до " + limit + " символов.");
        }
        return new CatalogName(name, key);
    }
}
