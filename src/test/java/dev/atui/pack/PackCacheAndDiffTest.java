package dev.atui.pack;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.session.PlayerUiSession;
import dev.atui.user.PlayerPrefs;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class PackCacheAndDiffTest {

    private static AtUiConfig defaultConfig() {
        return new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 0, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 0, "SansSerif", 8, 16, 32),
                new AtUiConfig.CursorConfig(1.0, 48.0, 28.0, "ui.button.click", 1.5f, "ui.button.click", 1.0f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );
    }

    private static UiPage samplePage(UiColor panelColor) {
        return new UiPage(
                "demo",
                "Demo",
                PageMode.HUD,
                true,
                null,
                10,
                480,
                270,
                true,
                false,
                List.of(
                        new UiElement.PanelElement("bg", 10, 10, 100, 40, 1, null,
                                panelColor, null, UiColor.ACCENT_BLUE, 1, 4, false),
                        new UiElement.TextElement("lbl", 16, 18, 88, 8, 2, null,
                                "Xin chào", "SansSerif", 8, TextAlign.LEFT, UiColor.WHITE, false, true)
                )
        );
    }

    @Test
    void incrementalPackCacheHitsOnUnchangedRebuildAndInvalidatesModifiedElements(@TempDir Path tempDir) throws Exception {
        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getAnonymousLogger(), tempDir);
        AtUiConfig cfg = defaultConfig();

        BuiltPack first = builder.build(cfg, List.of(samplePage(UiColor.DARK_CARD)));
        assertEquals(0, builder.lastCacheHits());
        assertTrue(builder.lastCacheMisses() >= 2); // panel + font atlas

        BuiltPack second = builder.build(cfg, List.of(samplePage(UiColor.DARK_CARD)));
        assertEquals(first.sha1Hex(), second.sha1Hex());
        assertTrue(builder.lastCacheHits() >= 2);
        assertEquals(0, builder.lastCacheMisses());

        // Modify only the panel color -> panel re-bakes (1 miss), font atlas stays cached (>=1 hit)
        BuiltPack third = builder.build(cfg, List.of(samplePage(new UiColor(0xFF1E3A8A))));
        assertNotEquals(first.sha1Hex(), third.sha1Hex());
        assertEquals(1, builder.lastCacheMisses());
        assertTrue(builder.lastCacheHits() >= 1);
    }

    @Test
    void bossBarFrameDiffingSkipsIdenticalFrames() {
        UUID id = UUID.randomUUID();
        PlayerUiSession session = new PlayerUiSession(id, new PlayerPrefs(id, 1.0), BossBar.Color.WHITE);

        Component frameA = Component.text("Frame A");
        Component frameA2 = Component.text("Frame A");
        Component frameB = Component.text("Frame B");

        assertTrue(session.updateBossBarIfChanged(frameA));
        session.setBossBarShown(true);
        assertEquals(1, session.renderedFrames());
        assertEquals(0, session.skippedFrames());

        // Equal component while shown -> skipped (zero BossBar packet)
        assertFalse(session.updateBossBarIfChanged(frameA2));
        assertEquals(1, session.renderedFrames());
        assertEquals(1, session.skippedFrames());

        // Different component -> updated
        assertTrue(session.updateBossBarIfChanged(frameB));
        assertEquals(2, session.renderedFrames());
        assertEquals(1, session.skippedFrames());

        // After invalidation (e.g. reload), same frame renders again
        session.invalidateLastFrame();
        assertTrue(session.updateBossBarIfChanged(frameB));
        assertEquals(3, session.renderedFrames());
    }
}
