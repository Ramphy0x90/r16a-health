package dev.r16a.pulse.auth;

import dev.r16a.pulse.common.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lists and revokes a user's sessions. The session id is the cookie value, so responses carry
 * only a SHA-256 handle of it. The handle is enough to revoke, and it cannot be used to sign in.
 */
@Service
public class SessionService {

    private final FindByIndexNameSessionRepository<?> sessions;

    public SessionService(FindByIndexNameSessionRepository<?> sessions) {
        this.sessions = sessions;
    }

    public record SessionView(String handle, Instant createdAt, Instant lastSeenAt, boolean current) {
    }

    public List<SessionView> list(UUID userId, String currentSessionId) {
        List<SessionView> out = new ArrayList<>();
        for (Session session : sessionsOf(userId)) {
            out.add(new SessionView(
                    handleOf(session.getId()),
                    session.getCreationTime(),
                    session.getLastAccessedTime(),
                    session.getId().equals(currentSessionId)));
        }
        out.sort((a, b) -> b.lastSeenAt().compareTo(a.lastSeenAt()));
        return out;
    }

    public void revoke(UUID userId, String handle, String currentSessionId) {
        for (Session session : sessionsOf(userId)) {
            if (handleOf(session.getId()).equals(handle)) {
                if (session.getId().equals(currentSessionId)) {
                    throw ApiException.badRequest("Use sign out to end the current session.");
                }
                sessions.deleteById(session.getId());
                return;
            }
        }
        throw ApiException.notFound();
    }

    /** Ends every session of the user except the one making the request. */
    public void revokeOthers(UUID userId, String currentSessionId) {
        for (Session session : sessionsOf(userId)) {
            if (!session.getId().equals(currentSessionId)) {
                sessions.deleteById(session.getId());
            }
        }
    }

    private Iterable<? extends Session> sessionsOf(UUID userId) {
        return sessions.findByPrincipalName(userId.toString()).values();
    }

    static String handleOf(String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable on this JVM");
        }
    }
}
