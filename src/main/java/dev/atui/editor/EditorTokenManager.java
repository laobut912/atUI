package dev.atui.editor;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages expiring, cryptographically random access tokens for the self-hosted Web Visual Editor.
 */
public final class EditorTokenManager {

    private static final SecureRandom RANDOM = new SecureRandom();

    public record EditorSession(
            String token,
            String actorName,
            Instant createdAt,
            Instant expiresAt
    ) {
        public boolean isExpired(Instant now) {
            return now.isAfter(expiresAt);
        }
    }

    private final Map<String, EditorSession> sessions = new ConcurrentHashMap<>();

    public EditorSession issueToken(String actorName, Duration ttl) {
        pruneExpired();
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();
        EditorSession session = new EditorSession(token, actorName, now, now.plus(ttl));
        sessions.put(token, session);
        return session;
    }

    public Optional<EditorSession> validate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        EditorSession session = sessions.get(token.trim());
        if (session == null) {
            return Optional.empty();
        }
        if (session.isExpired(Instant.now())) {
            sessions.remove(session.token());
            return Optional.empty();
        }
        return Optional.of(session);
    }

    public int revokeAll() {
        int count = sessions.size();
        sessions.clear();
        return count;
    }

    public int activeCount() {
        pruneExpired();
        return sessions.size();
    }

    private void pruneExpired() {
        Instant now = Instant.now();
        sessions.entrySet().removeIf(e -> e.getValue().isExpired(now));
    }
}
