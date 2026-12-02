package dev.atui.session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Synchronized multiplayer UI session allowing multiple players to interact with one
 * shared screen, shared state variables, and turn-based controls simultaneously.
 */
public final class SharedSession {

    private static final String[] SYMBOLS = { "X", "O", "▲", "★", "♦", "♣", "♠", "♥" };

    private final UUID sessionId;
    private final String pageId;
    private final int maxPlayers;

    private final List<UUID> participants = Collections.synchronizedList(new ArrayList<>());
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final Map<String, String> sharedVars = new ConcurrentHashMap<>();

    private volatile UUID hostId;
    private volatile int turnIndex;

    public SharedSession(UUID hostId, String hostName, String pageId, int maxPlayers) {
        this.sessionId = UUID.randomUUID();
        this.hostId = hostId;
        this.pageId = pageId;
        this.maxPlayers = Math.max(2, maxPlayers);
        addParticipant(hostId, hostName);
    }

    public UUID sessionId() {
        return sessionId;
    }

    public String pageId() {
        return pageId;
    }

    public int maxPlayers() {
        return maxPlayers;
    }

    public UUID hostId() {
        return hostId;
    }

    public String hostName() {
        return names.getOrDefault(hostId, "Host");
    }

    public synchronized boolean addParticipant(UUID playerId, String playerName) {
        if (participants.contains(playerId)) {
            names.put(playerId, playerName);
            return true;
        }
        if (participants.size() >= maxPlayers) {
            return false;
        }
        participants.add(playerId);
        names.put(playerId, playerName);
        return true;
    }

    public synchronized void removeParticipant(UUID playerId) {
        int idx = participants.indexOf(playerId);
        if (idx < 0) return;
        participants.remove(idx);
        names.remove(playerId);
        if (participants.isEmpty()) {
            turnIndex = 0;
            return;
        }
        if (playerId.equals(hostId)) {
            hostId = participants.get(0);
        }
        if (turnIndex >= participants.size()) {
            turnIndex = 0;
        }
    }

    public synchronized List<UUID> participantIds() {
        return List.copyOf(participants);
    }

    public synchronized int size() {
        return participants.size();
    }

    public synchronized boolean isEmpty() {
        return participants.isEmpty();
    }

    public synchronized boolean contains(UUID playerId) {
        return participants.contains(playerId);
    }

    public synchronized UUID currentTurnPlayerId() {
        if (participants.isEmpty()) return null;
        return participants.get(Math.floorMod(turnIndex, participants.size()));
    }

    public synchronized String currentTurnName() {
        UUID cur = currentTurnPlayerId();
        return cur == null ? "" : names.getOrDefault(cur, "");
    }

    public synchronized boolean isPlayersTurn(UUID playerId) {
        UUID cur = currentTurnPlayerId();
        return cur != null && cur.equals(playerId);
    }

    public synchronized String symbolFor(UUID playerId) {
        int idx = participants.indexOf(playerId);
        if (idx < 0) return "?";
        return SYMBOLS[idx % SYMBOLS.length];
    }

    public synchronized void advanceTurn() {
        if (!participants.isEmpty()) {
            turnIndex = (turnIndex + 1) % participants.size();
        }
    }

    public Map<String, String> sharedVars() {
        return sharedVars;
    }

    public void setVar(String key, String value) {
        sharedVars.put(key, value);
    }

    public int incrementVar(String key, int delta) {
        String raw = sharedVars.getOrDefault(key, "0");
        int cur = 0;
        try {
            cur = Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            cur = 0;
        }
        int next = cur + delta;
        sharedVars.put(key, String.valueOf(next));
        return next;
    }

    public synchronized void resetState() {
        sharedVars.clear();
        turnIndex = 0;
    }

    /**
     * Merges a player's personal session variables with this shared session's state
     * and built-in multiplayer placeholders.
     */
    public synchronized Map<String, String> buildEffectiveVars(UUID viewerId, Map<String, String> personalVars) {
        Map<String, String> merged = new HashMap<>();
        if (personalVars != null) {
            merged.putAll(personalVars);
        }
        merged.putAll(sharedVars);

        List<String> playerNames = participants.stream()
                .map(id -> names.getOrDefault(id, "?"))
                .toList();
        merged.put("_shared_host", hostName());
        merged.put("_shared_players", String.join(", ", playerNames));
        merged.put("_shared_count", String.valueOf(participants.size()));
        merged.put("_shared_turn", currentTurnName());
        merged.put("_shared_is_turn", String.valueOf(isPlayersTurn(viewerId)));
        merged.put("_shared_symbol", symbolFor(viewerId));
        return merged;
    }
}
