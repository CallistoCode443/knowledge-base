package io.github.callistocode443.knowledgebase.user;

import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository users;
    private final UserMapper mapper;
    private final PasswordEncoder passwords;
    private final Clock clock;

    public UserSummary summary(long id) {
        return mapper.summary(users.getReferenceById(id));
    }

    @Transactional
    public UserProfile register(String username, String email, String password) {
        checkLength(password);
        return save(new User(username, email.toLowerCase(Locale.ROOT), passwords.encode(password), clock.instant()));
    }

    @Transactional
    public Optional<UserProfile> authenticate(String login, String password) {
        checkLength(password);
        // Вход и смена пароля сериализуются до фиксации сессии.
        return users.forLogin(login.strip().toLowerCase(Locale.ROOT))
                .filter(user -> passwords.matches(password, user.getPasswordHash()))
                .map(mapper::profile);
    }

    @Transactional(readOnly = true)
    public Optional<UserProfile> accessProfile(long id, UUID sessionId) {
        return users.withActiveSession(id, sessionId, clock.instant()).map(mapper::profile);
    }

    @Transactional
    public UserProfile rename(long id, String name) {
        var user = users.forUpdate(id).orElseThrow();
        user.rename(name, clock.instant());
        return save(user);
    }

    @Transactional
    public void changePassword(long id, String currentPassword, String newPassword) {
        checkLength(currentPassword);
        checkLength(newPassword);
        var user = users.forUpdate(id).orElseThrow();
        if (!passwords.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "Неверный текущий пароль.");
        }
        user.changePassword(passwords.encode(newPassword), clock.instant());
    }

    private UserProfile save(User user) {
        try {
            return mapper.profile(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException conflict) {
            throw new ApiException(HttpStatus.CONFLICT, "NAME_TAKEN", "Имя или email уже заняты.");
        }
    }

    private static void checkLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Пароль превышает 72 байта UTF-8.");
        }
    }
}
