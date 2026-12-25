package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.markdown.MarkdownParser;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/documents")
@RequiredArgsConstructor
@SecurityRequirement(name = "access")
class DocumentController {
    private final DocumentService documents;
    private final DocumentQueries queries;
    private final MarkdownParser markdown;

    record PreviewInput(@NotNull String content) {}
    record Preview(String html) {}
    record Publication(@NotNull Visibility visibility, @NotNull Long revision) {}
    record Restore(@NotNull Long revision) {}

    @GetMapping
    Page<DocumentQueries.Summary> list(@AuthenticationPrincipal UserProfile actor,
                                       @ParameterObject DocumentQueries.Filter filter,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return queries.list(actor.id(), filter, page, size);
    }

    @PostMapping("/preview")
    @SecurityRequirement(name = "csrf")
    Preview preview(@Valid @RequestBody PreviewInput input) {
        return new Preview(markdown.render(input.content()));
    }

    @PostMapping(value = "/import", consumes = "multipart/form-data")
    @SecurityRequirement(name = "csrf")
    ResponseEntity<DocumentView> upload(@AuthenticationPrincipal UserProfile actor,
                                        @RequestPart("file") MultipartFile file,
                                        MultipartHttpServletRequest request) throws IOException {
        var files = request.getFiles("file");
        if (files.size() != 1 || request.getMultiFileMap().size() != 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Ожидается один файл.");
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".md")) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Ожидается .md.");
        }
        if (file.getSize() > MarkdownParser.LIMIT) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "DOCUMENT_TOO_LARGE", "Максимум 5 МБ.");
        }
        String stem = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1, name.length() - 3);
        try {
            String content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString();
            var result = documents.create(actor, new DocumentInput(null, content, null, null), stem);
            return ResponseEntity.created(URI.create("/api/v1/documents/" + result.id())).body(result);
        } catch (CharacterCodingException e) {
            throw MarkdownParser.invalid();
        }
    }

    @PatchMapping("/{id}/visibility")
    @SecurityRequirement(name = "csrf")
    DocumentView publish(@AuthenticationPrincipal UserProfile actor, @PathVariable long id,
                         @Valid @RequestBody Publication input) {
        return documents.visibility(actor, id, input.visibility(), input.revision());
    }

    @GetMapping("/{id}/versions")
    Page<DocumentQueries.Version> history(@AuthenticationPrincipal UserProfile actor, @PathVariable long id,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        return documents.history(actor.id(), id, page, size);
    }

    @GetMapping("/{id}/versions/{number}")
    DocumentQueries.Version version(@AuthenticationPrincipal UserProfile actor, @PathVariable long id,
                                    @PathVariable int number) {
        return documents.version(actor.id(), id, number);
    }

    @PostMapping("/{id}/versions/{number}/restore")
    @SecurityRequirement(name = "csrf")
    DocumentView restore(@AuthenticationPrincipal UserProfile actor, @PathVariable long id, @PathVariable int number,
                         @Valid @RequestBody Restore input) {
        return documents.restore(actor, id, number, input.revision());
    }

    record Replacement(@NotBlank String title, @NotNull String content,
                       @JsonProperty(required = true) Long categoryId,
                       @NotNull @Size(max = 20) List<String> tags, @NotNull Long revision) {
    }

    @PostMapping
    @SecurityRequirement(name = "csrf")
    ResponseEntity<DocumentView> create(@AuthenticationPrincipal UserProfile actor,
                                        @Valid @RequestBody DocumentInput input) {
        var result = documents.create(actor, input);
        return ResponseEntity.created(URI.create("/api/v1/documents/" + result.id())).body(result);
    }

    @GetMapping("/{id}")
    DocumentView get(@AuthenticationPrincipal UserProfile actor, @PathVariable long id) {
        return documents.get(actor, id);
    }

    @PutMapping("/{id}")
    @SecurityRequirement(name = "csrf")
    DocumentView replace(@AuthenticationPrincipal UserProfile actor, @PathVariable long id,
                         @Valid @RequestBody Replacement input) {
        return documents.replace(actor, id, new DocumentInput(input.title(), input.content(),
                input.categoryId(), input.tags()), input.revision());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "csrf")
    void delete(@AuthenticationPrincipal UserProfile actor, @PathVariable long id, @RequestParam long revision) {
        documents.delete(actor.id(), id, revision);
    }
}
