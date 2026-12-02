package dev.atui.user;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerPrefsStoreTest {

    @Test
    void persistsAndReloadsPerPlayerPreferences(@TempDir Path tempDir) {
        Logger logger = Logger.getLogger("PlayerPrefsStoreTest");
        UUID uuid = UUID.randomUUID();

        PlayerPrefsStore store1 = new PlayerPrefsStore(logger, tempDir);
        PlayerPrefs prefs = store1.loadOrCreate(uuid, 1.0);
        prefs.setSensitivity(1.75);
        prefs.setHudDisabled("status_bar", true);
        prefs.setOffset("scoreboard", -24, 16);
        prefs.setTheme("scoreboard", "neon");
        store1.unload(uuid);

        PlayerPrefsStore store2 = new PlayerPrefsStore(logger, tempDir);
        PlayerPrefs reloaded = store2.loadOrCreate(uuid, 1.0);

        assertEquals(1.75, reloaded.sensitivity(), 0.001);
        assertTrue(reloaded.isHudDisabled("status_bar"));
        assertFalse(reloaded.isHudDisabled("scoreboard"));

        PlayerPrefs.HudLayout layout = reloaded.layoutFor("scoreboard");
        assertEquals(-24, layout.offsetX());
        assertEquals(16, layout.offsetY());
        assertEquals("neon", layout.theme());

        reloaded.resetLayout("scoreboard");
        assertEquals(PlayerPrefs.HudLayout.DEFAULT, reloaded.layoutFor("scoreboard"));
    }
}
