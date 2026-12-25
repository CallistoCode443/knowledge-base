package io.github.callistocode443.knowledgebase.search;

import io.github.callistocode443.knowledgebase.document.Page;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@SecurityRequirement(name = "access")
class SearchController {
    private final SearchService service;

    @GetMapping("/api/v1/search")
    Page<SearchService.SearchHitView> search(@AuthenticationPrincipal UserProfile actor, @RequestParam String q,
                                           @ParameterObject SearchFilter filter,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return service.search(actor.id(), q, filter, page, size);
    }
}
