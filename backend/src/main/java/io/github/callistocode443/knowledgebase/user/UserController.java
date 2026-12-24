package io.github.callistocode443.knowledgebase.user;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users/me")
@SecurityRequirement(name = "access")
class UserController {
    private final UserService users;

    record NameChange(@NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{3,50}", message = "Недопустимое имя.")
                      String username) {
    }

    @GetMapping
    UserProfile profile(@AuthenticationPrincipal UserProfile actor) {
        return actor;
    }

    @SecurityRequirement(name = "csrf")
    @PatchMapping
    UserProfile rename(@AuthenticationPrincipal UserProfile actor, @RequestBody @Valid NameChange input) {
        return users.rename(actor.id(), input.username());
    }
}
