package io.github.callistocode443.knowledgebase.document;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "documents")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class Document {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long ownerId;
    private Long categoryId;
    private String title;
    private String content;
    private String visibility = "PRIVATE";
    private int versionNumber = 1;
    @Version
    private long revision;
    private Instant createdAt;
    private Instant updatedAt;

    Document(long ownerId, Long categoryId, String title, String content, Instant now) {
        this.ownerId = ownerId;
        this.categoryId = categoryId;
        this.title = title;
        this.content = content;
        createdAt = updatedAt = now;
    }

    void publish(Visibility value, Instant now) {
        visibility = value.name();
        updatedAt = now;
    }

    void restore(String title, String content, Instant now) {
        this.title = title;
        this.content = content;
        versionNumber++;
        updatedAt = now;
    }

    boolean edit(String title, String content, Long categoryId, Instant now) {
        boolean snapshot = !this.title.equals(title) || !this.content.equals(content);
        if (snapshot) {
            versionNumber++;
        }
        this.title = title;
        this.content = content;
        this.categoryId = categoryId;
        // Изменение одних только связей с тегами тоже должно увеличить @Version.
        updatedAt = now.isAfter(updatedAt) ? now : updatedAt.plusNanos(1000);
        return snapshot;
    }
}
