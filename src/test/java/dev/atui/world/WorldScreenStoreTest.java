package dev.atui.world;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WorldScreenStoreTest {

    @Test
    void persistsAndReloadsWorldScreens(@TempDir Path tempDir) {
        WorldScreenStore store = new WorldScreenStore(Logger.getLogger("WorldScreenStoreTest"), tempDir.resolve("screens.yml"));

        List<WorldScreen> input = List.of(
                new WorldScreen("main_menu_1", "main_menu", "lobby", 10.5, 65.0, -12.25, WallFacing.SOUTH, 1.5f, "default"),
                new WorldScreen("scoreboard_1", "scoreboard", "world", -4.0, 72.5, 8.0, WallFacing.EAST, 1.0f, "neon")
        );
        store.saveAll(input);

        List<WorldScreen> loaded = store.loadAll();
        assertEquals(2, loaded.size());
        assertEquals(input.get(0), loaded.get(0));
        assertEquals(input.get(1), loaded.get(1));
    }

    @Test
    void mapsPlayerLookYawToOppositeWallFacing() {
        assertEquals(WallFacing.NORTH, WallFacing.facingPlayer(0f));    // Looking SOUTH -> screen faces NORTH
        assertEquals(WallFacing.EAST, WallFacing.facingPlayer(90f));    // Looking WEST  -> screen faces EAST
        assertEquals(WallFacing.SOUTH, WallFacing.facingPlayer(180f));  // Looking NORTH -> screen faces SOUTH
        assertEquals(WallFacing.WEST, WallFacing.facingPlayer(-90f));   // Looking EAST  -> screen faces WEST
    }
}
