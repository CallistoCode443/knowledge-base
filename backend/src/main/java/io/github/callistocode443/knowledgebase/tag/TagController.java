package io.github.callistocode443.knowledgebase.tag;

import io.github.callistocode443.knowledgebase.tag.TagService.TagView;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tags")
@RequiredArgsConstructor
@SecurityRequirement(name = "access")
class TagController {
    private final TagService service;

    record TagInput(String name) {
    }

    @GetMapping
    List<TagView> list(@AuthenticationPrincipal UserProfile actor) {
        return service.list(actor.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @SecurityRequirement(name = "csrf")
    TagView create(@AuthenticationPrincipal UserProfile actor, @RequestBody TagInput input) {
        return service.create(actor.id(), input.name());
    }

    @PatchMapping("/{id}")
    @SecurityRequirement(name = "csrf")
    TagView rename(@AuthenticationPrincipal UserProfile actor, @PathVariable long id,
                        @RequestBody TagInput input) {
        return service.rename(actor.id(), id, input.name());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "csrf")
    void delete(@AuthenticationPrincipal UserProfile actor, @PathVariable long id) {
        service.delete(actor.id(), id);
    }
}
