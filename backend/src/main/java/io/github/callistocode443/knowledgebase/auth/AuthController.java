package io.github.callistocode443.knowledgebase.auth;

import io.github.callistocode443.knowledgebase.security.AuthCookies;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.github.callistocode443.knowledgebase.user.UserService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
class AuthController {
    private final AuthService auth;
    private final UserService users;
    private final AuthCookies cookies;
    private final CsrfTokenRepository csrfTokens;

    @GetMapping("/csrf")
    CsrfResponse csrf(CsrfToken csrf) {
        return new CsrfResponse(csrf.getHeaderName(), csrf.getToken());
    }

    @SecurityRequirement(name = "csrf")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserProfile register(@RequestBody @Valid Registration form) {
        return users.register(form.username(), form.email(), form.password());
    }

    @SecurityRequirement(name = "csrf")
    @PostMapping("/login")
    UserProfile login(@RequestBody @Valid Credentials form, HttpServletRequest request, HttpServletResponse response) {
        var login = auth.login(form.login(), form.password());
        csrfTokens.saveToken(null, request, response);
        cookies.set(response, login.tokens());
        return login.profile();
    }

    @SecurityRequirement(name = "csrf")
    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void refresh(@Parameter(hidden = true) @CookieValue(name = AuthCookies.REFRESH, required = false) String token,
                 HttpServletResponse response) {
        cookies.set(response, auth.refresh(token));
    }

    @SecurityRequirement(name = "csrf")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Parameter(hidden = true) @CookieValue(name = AuthCookies.REFRESH, required = false) String token,
                HttpServletRequest request, HttpServletResponse response) {
        auth.logout(token);
        cookies.clear(response);
        csrfTokens.saveToken(null, request, response);
    }

    @SecurityRequirement(name = "access")
    @SecurityRequirement(name = "csrf")
    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logoutAll(@AuthenticationPrincipal UserProfile actor, HttpServletRequest request,
                   HttpServletResponse response) {
        auth.logoutAll(actor.id());
        cookies.clear(response);
        csrfTokens.saveToken(null, request, response);
    }

    record CsrfResponse(String headerName, String token) {
    }

    record Registration(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{3,50}", message = "Недопустимое имя.") String username,
            @NotBlank(message = "Укажите email.") @Email(message = "Некорректный email.")
            @Size(max = 254, message = "Максимум 254 символов.") String email,
            @NotBlank(message = "Укажите пароль.") String password) {
        @Override
        public String toString() {
            return "Registration[redacted]";
        }
    }

    record Credentials(
            @NotBlank(message = "Укажите логин.")
            @Size(max = 254, message = "Максимум 254 символов.") String login,
            @NotBlank(message = "Укажите пароль.") String password) {
        @Override
        public String toString() {
            return "Credentials[redacted]";
        }
    }
}
