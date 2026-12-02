package dev.atui.map;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageLoader;
import dev.atui.model.UiColor;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.ResourcePackBuilder;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinimapAndWaypointTest {

    @Test
    void persistsServerAndPersonalWaypoints(@TempDir Path tempDir) {
        Logger logger = Logger.getLogger("MinimapAndWaypointTest");
        UUID playerId = UUID.randomUUID();

        WaypointStore store1 = new WaypointStore(logger, tempDir);
        store1.addServerWaypoint(new Waypoint("spawn", "world", 0, 64, 0, new UiColor(0xFF38BDF8), true));
        store1.addPersonalWaypoint(playerId, new Waypoint("home", "world", 120, 70, -80, new UiColor(0xFF22C55E), false));
        store1.unloadPlayer(playerId);

        WaypointStore store2 = new WaypointStore(logger, tempDir);
        List<Waypoint> loaded = store2.listInWorld(playerId, "world");
        assertEquals(2, loaded.size());
        assertTrue(loaded.stream().anyMatch(w -> w.name().equals("spawn") && w.serverWide()));
        assertTrue(loaded.stream().anyMatch(w -> w.name().equals("home") && !w.serverWide() && w.x() == 120));

        assertTrue(store2.removePersonalWaypoint(playerId, "home"));
        assertFalse(store2.removePersonalWaypoint(playerId, "home"));
        assertEquals(1, store2.listInWorld(playerId, "world").size());
    }

    @Test
    void clampsDistantWaypointsToMinimapBorderAndBakesMinimapHud(@TempDir Path tempDir) throws Exception {
        // North-up basis: forward=(0,-1), right=(1,0)
        int[] edge = MinimapSampler.projectToCell(500.0, 0.0, 1.0, 0.0, 0.0, -1.0, 2, 20, true);
        assertNotNull(edge);
        assertEquals(19, edge[0]);
        assertEquals(10, edge[1]);

        Logger logger = Logger.getLogger("MinimapPackTest");
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 4, 8, 32),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        Path pagesDir = tempDir.resolve("pages/hud");
        Files.createDirectories(pagesDir);
        Path mmFile = pagesDir.resolve("minimap.yml");
        try (InputStream is = getClass().getResourceAsStream("/pages/hud/minimap.yml")) {
            assertNotNull(is);
            Files.copy(is, mmFile);
        }

        UiPage minimapPage = new PageLoader(logger, cfg).loadPage(tempDir.resolve("pages"), mmFile);
        BuiltPack pack = new ResourcePackBuilder(logger, tempDir).build(cfg, List.of(minimapPage));

        for (int row = 0; row < 20; row++) {
            assertNotNull(pack.minimapRowGlyph("minimap", "terrain", row, 0));
            assertNotNull(pack.minimapRowGlyph("minimap", "terrain", row, 16));
        }
    }
}
