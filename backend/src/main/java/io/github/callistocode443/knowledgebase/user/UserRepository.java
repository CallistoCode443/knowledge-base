package io.github.callistocode443.knowledgebase.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface UserRepository extends JpaRepository<User, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where lower(u.username) = :login or u.email = :login")
    Optional<User> forLogin(String login);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> forUpdate(long id);

    @Query(value = """
            SELECT u.* FROM users u JOIN refresh_sessions s ON s.user_id = u.id
            WHERE u.id = :id AND s.id = :sessionId AND s.revoked_at IS NULL AND s.expires_at > :now
            """, nativeQuery = true)
    Optional<User> withActiveSession(long id, UUID sessionId, Instant now);
}
