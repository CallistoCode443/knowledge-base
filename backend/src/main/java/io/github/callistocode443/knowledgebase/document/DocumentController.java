package io.github.callistocode443.knowledgebase.document;

import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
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
