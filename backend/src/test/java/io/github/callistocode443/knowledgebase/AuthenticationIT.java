package io.github.callistocode443.knowledgebase;

import io.github.callistocode443.knowledgebase.security.AuthCookies;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AuthenticationIT {
    private static final String AUTH = "/api/v1/auth/";
    private static final String ME = "/api/v1/users/me";
    private static final Instant START = Instant.parse("2026-01-10T12:00:00Z");
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @MockitoBean private Clock clock;

    @BeforeEach
    void prepare() {
        when(clock.instant()).thenReturn(START);
        jdbc.update("DELETE FROM users");
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(get(AUTH + "csrf")).andExpect(status().isOk()).andReturn().getResponse();
        var csrf = json.readTree(response.getContentAsByteArray());
        return mvc.perform(request.contentType("application/json").cookie(response.getCookie("KB-XSRF-TOKEN"))
                .header(csrf.get("headerName").asString(), csrf.get("token").asString()));
    }

    private ResultActions register(String name, String email, String password) throws Exception {
        return send(post(AUTH + "register").content("""
                {"username":"%s","email":"%s","password":"%s"}
                """.formatted(name, email, password)));
    }

    private void createAccount() throws Exception {
        register("Alice", "Alice@Example.com", "x").andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(cookie().doesNotExist(AuthCookies.ACCESS));
    }

    private ResultActions login(String login, String password) throws Exception {
        return send(post(AUTH + "login").content("""
                {"login":"%s","password":"%s"}
                """.formatted(login, password)));
    }

    private record Session(Cookie access, Cookie refresh) {
        Session(MockHttpServletResponse response) {
            this(response.getCookie(AuthCookies.ACCESS), response.getCookie(AuthCookies.REFRESH));
        }
    }

    private Session signIn(String login) throws Exception {
        return new Session(login(login, "x").andExpect(status().isOk())
                .andExpect(cookie().httpOnly(AuthCookies.ACCESS, true))
                .andExpect(cookie().secure(AuthCookies.ACCESS, true))
                .andExpect(cookie().httpOnly(AuthCookies.REFRESH, true))
                .andExpect(cookie().path(AuthCookies.REFRESH, "/api/v1/auth"))
                .andExpect(cookie().maxAge(AuthCookies.ACCESS, 900))
                .andExpect(cookie().maxAge(AuthCookies.REFRESH, 604800))
                .andReturn().getResponse());
    }

    private ResultActions refresh(Session session) throws Exception {
        return send(post(AUTH + "refresh").cookie(session.refresh()));
    }

    private void revoked(Session session) throws Exception {
        mvc.perform(get(ME).cookie(session.access())).andExpect(status().isUnauthorized());
        refresh(session).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsMissingCsrfAndInvalidCredentials() throws Exception {
        mvc.perform(post(AUTH + "register")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        send(post(AUTH + "logout-all")).andExpect(status().isUnauthorized());
        register("ab", "a@example.com", "x").andExpect(status().isBadRequest());
        register("Alice", "a@example.com", "я".repeat(37)).andExpect(status().isBadRequest());
        createAccount();
        login("alice", "wrong").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void enforcesUniqueNamesAndSessionConstraints(@Autowired PasswordEncoder encoder) throws Exception {
        createAccount();
        register("ALICE", "b@example.com", "x").andExpect(status().isConflict());
        register("other", "ALICE@example.com", "x").andExpect(status().isConflict());
        assertThat(encoder.matches("x", jdbc.queryForObject("SELECT password_hash FROM users", String.class))).isTrue();
        var session = signIn("alice");
        assertThat(jdbc.queryForObject("SELECT token_hash FROM refresh_sessions", String.class))
                .matches("[a-f0-9]{64}").isNotEqualTo(session.refresh().getValue());
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO refresh_sessions (id, user_id, token_hash, created_at, expires_at)
                SELECT gen_random_uuid(), user_id, token_hash, created_at, expires_at FROM refresh_sessions
                """)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE refresh_sessions SET user_id = -1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rotatesAndExtendsSevenDaySession() throws Exception {
        createAccount();
        var session = signIn("ALICE");
        mvc.perform(get(ME).cookie(new Cookie(AuthCookies.ACCESS, session.refresh().getValue())))
                .andExpect(status().isUnauthorized());
        when(clock.instant()).thenReturn(START.plus(Duration.ofMinutes(15)));
        mvc.perform(get(ME).cookie(session.access())).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCESS_TOKEN_EXPIRED"));
        when(clock.instant()).thenReturn(START.plus(Duration.ofDays(6)));
        var next = new Session(refresh(session).andExpect(status().isNoContent()).andReturn().getResponse());
        refresh(session).andExpect(status().isUnauthorized());
        when(clock.instant()).thenReturn(START.plus(Duration.ofDays(8)));
        var latest = new Session(refresh(next).andExpect(status().isNoContent()).andReturn().getResponse());
        when(clock.instant()).thenReturn(START.plus(Duration.ofDays(15)));
        refresh(latest).andExpect(status().isUnauthorized());
    }

    @Test
    void simultaneousRefreshHasOneWinner() throws Exception {
        createAccount();
        var session = signIn("Alice");
        var gate = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> attempt = () -> {
                gate.countDown();
                assertThat(gate.await(5, TimeUnit.SECONDS)).isTrue();
                return refresh(session).andReturn().getResponse().getStatus();
            };
            var first = pool.submit(attempt);
            var second = pool.submit(attempt);
            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder(204, 401);
        }
    }

    @Test
    void renameKeepsSessionsAndLogoutOnlyRevokesCurrentDevice() throws Exception {
        createAccount();
        var first = signIn("alice@example.com");
        var second = signIn("Alice");
        send(patch(ME).cookie(first.access()).content("{\"username\":\"New_Name\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(ME).cookie(second.access())).andExpect(jsonPath("$.username").value("New_Name"));
        send(post(AUTH + "logout").cookie(first.refresh())).andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(AuthCookies.ACCESS, 0)).andExpect(cookie().maxAge(AuthCookies.REFRESH, 0));
        revoked(first);
        mvc.perform(get(ME).cookie(second.access())).andExpect(status().isOk());
        var third = signIn("new_name");
        send(post(AUTH + "logout-all").cookie(second.access())).andExpect(status().isNoContent());
        revoked(second);
        revoked(third);
    }

    @Test
    void passwordChangeRevokesBothDevices() throws Exception {
        createAccount();
        var first = signIn("alice");
        var second = signIn("alice");
        send(put(ME + "/password").cookie(first.access())
                .content("{\"currentPassword\":\"wrong\",\"newPassword\":\"new\"}"))
                .andExpect(status().isBadRequest());
        send(put(ME + "/password").cookie(first.access())
                .content("{\"currentPassword\":\"x\",\"newPassword\":\"new\"}"))
                .andExpect(status().isNoContent());
        revoked(first);
        revoked(second);
        login("alice", "x").andExpect(status().isUnauthorized());
        login("alice", "new").andExpect(status().isOk());
    }
}
