package io.github.callistocode443.knowledgebase.document;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface DocumentRepository extends JpaRepository<Document, Long> {
    Optional<Document> findByIdAndOwnerId(long id, long ownerId);
}
