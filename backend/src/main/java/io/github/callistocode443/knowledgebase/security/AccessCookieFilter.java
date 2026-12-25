package io.github.callistocode443.knowledgebase.security;

import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.user.UserProfile;
import io.github.callistocode443.knowledgebase.user.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

@RequiredArgsConstructor
class AccessCookieFilter extends OncePerRequestFilter {
    static final String FAILURE = AccessCookieFilter.class.getName() + ".failure";
    private final TokenService tokens;
    private final UserService users;
    private final HandlerExceptionResolver errors;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return (path.startsWith("/api/v1/auth/") && !path.equals("/api/v1/auth/logout-all")) || path.startsWith("/api/v1/health")
                || !path.startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        var cookie = WebUtils.getCookie(request, AuthCookies.ACCESS);
        if (cookie != null) {
            try {
                var identity = tokens.accessIdentity(cookie.getValue());
                users.accessProfile(identity.userId(), identity.sessionId()).ifPresent(this::authenticate);
            } catch (ApiException invalid) {
                request.setAttribute(FAILURE, invalid);
            } catch (DataAccessException | TransactionException unavailable) {
                // A broken connection can also fail during rollback of the session lookup.
                errors.resolveException(request, response, null, new ApiException(
                        HttpStatus.SERVICE_UNAVAILABLE, "DATABASE_UNAVAILABLE", "База данных временно недоступна."));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private void authenticate(UserProfile profile) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(profile, null, List.of()));
        SecurityContextHolder.setContext(context);
    }
}
