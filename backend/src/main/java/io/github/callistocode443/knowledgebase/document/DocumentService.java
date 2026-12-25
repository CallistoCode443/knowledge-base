package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.category.CategoryService;
import io.github.callistocode443.knowledgebase.category.CategoryService.CategoryView;
import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.indexing.IndexingTasks;
import io.github.callistocode443.knowledgebase.indexing.IndexingTasks.Target;
import io.github.callistocode443.knowledgebase.tag.TagService;
import io.github.callistocode443.knowledgebase.tag.TagService.TagView;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.github.callistocode443.knowledgebase.user.UserSummary;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class DocumentService {
    private final DocumentRepository documents;
    private final DocumentRelations relations;
    private final CategoryService categories;
    private final TagService tags;
    private final IndexingTasks tasks;
    private final Clock clock;

    public DocumentView create(UserProfile actor, DocumentInput input) {
        String title = validate(input);
        var category = category(actor.id(), input.categoryId());
        var resolved = tags.resolve(actor.id(), input.tags() == null ? List.of() : input.tags());
        var doc = documents.saveAndFlush(new Document(actor.id(), input.categoryId(), title, input.content(),
                clock.instant()));
        relations.snapshot(doc);
        relations.replace(doc, resolved);
        enqueue(doc);
        return view(actor, doc, category, names(resolved));
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public DocumentView get(UserProfile actor, long id) {
        var doc = owned(actor.id(), id);
        return view(actor, doc, category(actor.id(), doc.getCategoryId()), relations.names(id));
    }

    public DocumentView replace(UserProfile actor, long id, DocumentInput input, long revision) {
        var doc = owned(actor.id(), id);
        checkRevision(doc, revision);
        String title = validate(input);
        var category = category(actor.id(), input.categoryId());
        var resolved = tags.resolve(actor.id(), input.tags());
        var names = names(resolved);
        if (!doc.getTitle().equals(title) || !doc.getContent().equals(input.content())
                || !Objects.equals(doc.getCategoryId(), input.categoryId())
                || !names.equals(relations.names(id).stream().sorted().toList())) {
            boolean snapshot = doc.edit(title, input.content(), input.categoryId(), clock.instant());
            documents.flush();
            if (snapshot) {
                relations.snapshot(doc);
            }
            relations.replace(doc, resolved);
            enqueue(doc);
        }
        return view(actor, doc, category, names);
    }

    public void delete(long owner, long id, long revision) {
        var doc = owned(owner, id);
        checkRevision(doc, revision);
        documents.delete(doc);
        documents.flush();
        tasks.delete(new Target(id, owner, revision + 1, "PUBLIC".equals(doc.getVisibility())));
    }

    private Document owned(long owner, long id) {
        return documents.findByIdAndOwnerId(id, owner).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "Документ не найден."));
    }

    private CategoryView category(long owner, Long id) {
        return id == null ? null : categories.require(owner, id);
    }

    private void enqueue(Document doc) {
        tasks.upsert(List.of(new Target(doc.getId(), doc.getOwnerId(), doc.getRevision(),
                "PUBLIC".equals(doc.getVisibility()))));
    }

    private static List<String> names(List<TagView> tags) {
        return tags.stream().map(TagView::name).toList();
    }

    private static DocumentView view(UserProfile actor, Document doc, CategoryView category, List<String> tags) {
        return new DocumentView(doc.getId(), new UserSummary(actor.id(), actor.username()), doc.getTitle(),
                doc.getContent(), category, tags, doc.getVisibility(), doc.getVersionNumber(), doc.getRevision(),
                doc.getCreatedAt(), doc.getUpdatedAt());
    }

    private static void checkRevision(Document doc, long expected) {
        if (expected != doc.getRevision()) {
            throw new ApiException(HttpStatus.CONFLICT, "REVISION_CONFLICT", "Документ уже изменён.");
        }
    }

    private static String validate(DocumentInput input) {
        String title = input.title() == null ? "Без названия" : input.title().strip();
        if (title.isBlank() || title.codePointCount(0, title.length()) > 255 || title.contains("\0")
                || input.content().contains("\0")) {
            throw invalid();
        }
        if (input.content().getBytes(StandardCharsets.UTF_8).length > 5 * 1024 * 1024) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "DOCUMENT_TOO_LARGE", "Максимум 5 МБ.");
        }
        return title;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Проверьте поля документа.");
    }
}
