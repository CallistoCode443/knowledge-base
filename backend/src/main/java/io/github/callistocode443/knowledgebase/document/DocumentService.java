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
import io.github.callistocode443.knowledgebase.markdown.MarkdownParser;
import io.github.callistocode443.knowledgebase.user.UserService;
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
    private final MarkdownParser markdown;
    private final UserService users;
    private final DocumentQueries queries;

    public DocumentView create(UserProfile actor, DocumentInput input) {
        return create(actor, input, null);
    }

    DocumentView create(UserProfile actor, DocumentInput input, String filename) {
        var parsed = markdown.read(input.content(), input.title(), filename);
        var labels = input.tags() == null ? parsed.tags() : input.tags();
        if (labels.size() > 20) {
            throw invalid();
        }
        var category = category(actor.id(), input.categoryId());
        if (category == null && parsed.category() != null) {
            category = categories.resolve(actor.id(), parsed.category());
        }
        var resolved = tags.resolve(actor.id(), labels);
        var doc = documents.saveAndFlush(new Document(actor.id(), category == null ? null : category.id(),
                validateTitle(parsed.title()), parsed.body(), clock.instant()));
        relations.snapshot(doc);
        relations.replace(doc, resolved);
        enqueue(doc);
        return view(actor, doc, category, names(resolved));
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public DocumentView get(UserProfile actor, long id) {
        var doc = accessible(actor.id(), id);
        if (doc.getOwnerId() != actor.id()) {
            return view(users.summary(doc.getOwnerId()), doc, null, relations.names(id), false);
        }
        return view(actor, doc, category(actor.id(), doc.getCategoryId()), relations.names(id));
    }

    public DocumentView replace(UserProfile actor, long id, DocumentInput input, long revision) {
        var doc = owned(actor.id(), id);
        checkRevision(doc, revision);
        MarkdownParser.validate(input.content());
        String title = validateTitle(input.title());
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

    DocumentView visibility(UserProfile actor, long id, Visibility value, long revision) {
        var doc = owned(actor.id(), id);
        checkRevision(doc, revision);
        if (!doc.getVisibility().equals(value.name())) {
            doc.publish(value, clock.instant());
            documents.flush();
            tasks.upsert(List.of(new Target(id, actor.id(), doc.getRevision(), true)));
        }
        return view(actor, doc, category(actor.id(), doc.getCategoryId()), relations.names(id));
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    Page<DocumentQueries.Version> history(long owner, long id, int page, int size) {
        owned(owner, id);
        return queries.history(id, page, size);
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    DocumentQueries.Version version(long owner, long id, int number) {
        owned(owner, id);
        return queries.version(id, number);
    }

    DocumentView restore(UserProfile actor, long id, int number, long revision) {
        var doc = owned(actor.id(), id);
        checkRevision(doc, revision);
        var snapshot = queries.version(id, number);
        doc.restore(snapshot.title(), snapshot.content(), clock.instant());
        documents.flush();
        relations.snapshot(doc);
        enqueue(doc);
        return view(actor, doc, category(actor.id(), doc.getCategoryId()), relations.names(id));
    }

    private Document owned(long owner, long id) {
        var doc = accessible(owner, id);
        if (doc.getOwnerId() != owner) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Доступно только владельцу.");
        }
        return doc;
    }

    private Document accessible(long owner, long id) {
        return documents.findById(id)
                .filter(doc -> doc.getOwnerId() == owner || "PUBLIC".equals(doc.getVisibility()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "Документ не найден."));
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

    private DocumentView view(UserProfile actor, Document doc, CategoryView category, List<String> tags) {
        return view(new UserSummary(actor.id(), actor.username()), doc, category, tags, true);
    }

    private DocumentView view(UserSummary owner, Document doc, CategoryView category, List<String> tags,
                              boolean includeVersion) {
        return new DocumentView(doc.getId(), owner, doc.getTitle(),
                doc.getContent(), markdown.render(doc.getContent()), category, tags, doc.getVisibility(),
                includeVersion ? doc.getVersionNumber() : null, doc.getRevision(),
                doc.getCreatedAt(), doc.getUpdatedAt());
    }

    private static void checkRevision(Document doc, long expected) {
        if (expected != doc.getRevision()) {
            throw new ApiException(HttpStatus.CONFLICT, "REVISION_CONFLICT", "Документ уже изменён.");
        }
    }

    private static String validateTitle(String value) {
        String title = value.strip();
        if (title.isBlank() || title.codePointCount(0, title.length()) > 255 || title.contains("\0")) {
            throw invalid();
        }
        return title;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Проверьте поля документа.");
    }
}
