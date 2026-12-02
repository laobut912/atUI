package dev.atui.session;

import dev.atui.model.PageMode;
import dev.atui.model.UiPage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SharedSessionTest {

    private static UiPage sharedTicTacToe() {
        return new UiPage(
                "tictactoe",
                "Cờ Ca-rô 3x3",
                PageMode.SCREEN,
                false,
                null,
                1,
                480,
                270,
                true,
                true,
                List.of(),
                false,
                Map.of(),
                Map.of(),
                0,
                true,
                2
        );
    }

    @Test
    void inviteAcceptTurnCycleAndMaxPlayers() {
        SharedSessionManager mgr = new SharedSessionManager();
        UiPage page = sharedTicTacToe();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        UUID charlie = UUID.randomUUID();

        SharedSessionManager.PendingInvite invite = mgr.createInvite(alice, "Alice", bob, page);
        assertEquals("tictactoe", invite.pageId());
        assertEquals("Alice", invite.hostName());

        Optional<SharedSession> joined = mgr.acceptInvite(bob, "Bob");
        assertTrue(joined.isPresent());
        SharedSession session = joined.get();
        assertEquals(2, session.size());
        assertEquals("X", session.symbolFor(alice));
        assertEquals("O", session.symbolFor(bob));

        // Max players is 2, so a 3rd player cannot join
        mgr.createInvite(alice, "Alice", charlie, page);
        assertTrue(mgr.acceptInvite(charlie, "Charlie").isEmpty());

        // Turn cycling
        assertTrue(session.isPlayersTurn(alice));
        assertFalse(session.isPlayersTurn(bob));
        assertEquals("Alice", session.currentTurnName());

        session.advanceTurn();
        assertFalse(session.isPlayersTurn(alice));
        assertTrue(session.isPlayersTurn(bob));
        assertEquals("Bob", session.currentTurnName());

        // Shared vars & increment
        session.setVar("c1", "X");
        assertEquals(1, session.incrementVar("moves", 1));
        assertEquals(2, session.incrementVar("moves", 1));

        Map<String, String> bobVars = session.buildEffectiveVars(bob, Map.of("personal", "ok"));
        assertEquals("ok", bobVars.get("personal"));
        assertEquals("X", bobVars.get("c1"));
        assertEquals("2", bobVars.get("moves"));
        assertEquals("Alice", bobVars.get("_shared_host"));
        assertEquals("Alice, Bob", bobVars.get("_shared_players"));
        assertEquals("2", bobVars.get("_shared_count"));
        assertEquals("Bob", bobVars.get("_shared_turn"));
        assertEquals("true", bobVars.get("_shared_is_turn"));
        assertEquals("O", bobVars.get("_shared_symbol"));

        // Reset clears board and returns turn to index 0 (Alice)
        session.resetState();
        assertTrue(session.sharedVars().isEmpty());
        assertTrue(session.isPlayersTurn(alice));
    }

    @Test
    void hostLeavePromotesNextParticipantAndDeclineRemovesInvite() {
        SharedSessionManager mgr = new SharedSessionManager();
        UiPage page = sharedTicTacToe();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        UUID dave = UUID.randomUUID();

        mgr.createInvite(alice, "Alice", dave, page);
        Optional<SharedSessionManager.PendingInvite> declined = mgr.declineInvite(dave);
        assertTrue(declined.isPresent());
        assertTrue(mgr.acceptInvite(dave, "Dave").isEmpty());

        mgr.createInvite(alice, "Alice", bob, page);
        SharedSession session = mgr.acceptInvite(bob, "Bob").orElseThrow();
        assertEquals(alice, session.hostId());

        Optional<SharedSession> remaining = mgr.leave(alice);
        assertTrue(remaining.isPresent());
        assertEquals(bob, remaining.get().hostId());
        assertEquals("Bob", remaining.get().hostName());
        assertEquals(1, remaining.get().size());

        // Last player leaves -> session cleaned up
        assertTrue(mgr.leave(bob).isEmpty());
        assertTrue(mgr.getForPlayer(bob).isEmpty());
    }
}
