package dev.atui.session;

import dev.atui.model.UiPage;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages active multiplayer {@link SharedSession}s and expiring player invitations.
 */
public final class SharedSessionManager {

    private static final Duration INVITE_TTL = Duration.ofSeconds(60);

    public record PendingInvite(
            UUID sessionId,
            UUID hostId,
            String hostName,
            String pageId,
            Instant expiresAt
    ) {
        public boolean isExpired(Instant now) {
            return now.isAfter(expiresAt);
        }
    }

    private final Map<UUID, SharedSession> byId = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerToSession = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInvite> pendingInvites = new ConcurrentHashMap<>();

    public SharedSession getOrCreateForHost(UUID hostId, String hostName, UiPage page) {
        Optional<SharedSession> existing = getForPlayer(hostId);
        if (existing.isPresent() && existing.get().pageId().equalsIgnoreCase(page.id())) {
            return existing.get();
        }
        leave(hostId);
        SharedSession created = new SharedSession(hostId, hostName, page.id(), page.maxPlayers());
        byId.put(created.sessionId(), created);
        playerToSession.put(hostId, created.sessionId());
        return created;
    }

    public PendingInvite createInvite(UUID hostId, String hostName, UUID inviteeId, UiPage page) {
        SharedSession session = getOrCreateForHost(hostId, hostName, page);
        PendingInvite invite = new PendingInvite(
                session.sessionId(),
                hostId,
                hostName,
                page.id(),
                Instant.now().plus(INVITE_TTL)
        );
        pendingInvites.put(inviteeId, invite);
        return invite;
    }

    public Optional<SharedSession> acceptInvite(UUID inviteeId, String inviteeName) {
        PendingInvite invite = pendingInvites.remove(inviteeId);
        if (invite == null || invite.isExpired(Instant.now())) {
            return Optional.empty();
        }
        SharedSession session = byId.get(invite.sessionId());
        if (session == null) {
            return Optional.empty();
        }
        leave(inviteeId);
        if (!session.addParticipant(inviteeId, inviteeName)) {
            return Optional.empty();
        }
        playerToSession.put(inviteeId, session.sessionId());
        return Optional.of(session);
    }

    public Optional<PendingInvite> declineInvite(UUID inviteeId) {
        PendingInvite invite = pendingInvites.remove(inviteeId);
        if (invite == null || invite.isExpired(Instant.now())) {
            return Optional.empty();
        }
        return Optional.of(invite);
    }

    public Optional<SharedSession> getForPlayer(UUID playerId) {
        UUID sid = playerToSession.get(playerId);
        return sid == null ? Optional.empty() : Optional.ofNullable(byId.get(sid));
    }

    public Optional<SharedSession> leave(UUID playerId) {
        UUID sid = playerToSession.remove(playerId);
        if (sid == null) {
            return Optional.empty();
        }
        SharedSession session = byId.get(sid);
        if (session == null) {
            return Optional.empty();
        }
        session.removeParticipant(playerId);
        if (session.isEmpty()) {
            byId.remove(sid);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    public void clearAll() {
        byId.clear();
        playerToSession.clear();
        pendingInvites.clear();
    }
}
