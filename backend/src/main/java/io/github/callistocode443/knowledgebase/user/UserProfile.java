package io.github.callistocode443.knowledgebase.user;

import java.time.Instant;

public record UserProfile(long id, String username, String email, Instant createdAt) {
}
