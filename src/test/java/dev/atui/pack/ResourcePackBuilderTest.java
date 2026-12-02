package dev.atui.pack;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcePackBuilderTest {

    @Test
    void buildsCompleteMultiVersionZipPack(@TempDir Path tempDir) throws Exception {
        AtUiConfig config = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 4, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        UiPage sampleScreen = new UiPage(
                "test_menu", "Test Menu", PageMode.SCREEN, false, null, 1, 480, 270, true, true,
                List.of(
                        new UiElement.PanelElement("card", 100, 40, 280, 160, 1, null,
                                UiColor.DARK_CARD, null, UiColor.ACCENT_BLUE, 1, 6, true),
                        new UiElement.TextElement("title", 120, 50, 240, 9, 2, null,
                                "Xin chào Việt Nam!", "SansSerif", 9, TextAlign.CENTER, UiColor.WHITE, true, true),
                        new UiElement.ButtonElement("ok", 180, 120, 120, 24, 3, null,
                                "Xác nhận", "SansSerif", 8, UiColor.WHITE, UiColor.WHITE,
                                UiColor.DARK_CARD, UiColor.ACCENT_BLUE, UiColor.WHITE, UiColor.WHITE, 1, 4,
                                "Bấm để đóng", List.of("[close]"), null)
                )
        );

        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getLogger("AtUiTest"), tempDir);
        BuiltPack pack = builder.build(config, List.of(sampleScreen));

        assertNotNull(pack);
        assertTrue(pack.zipBytes().length > 1000);
        assertFalse(pack.sha1Hex().isBlank());

        Set<String> entries = new HashSet<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(pack.zipBytes()))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                entries.add(ze.getName());
            }
        }

        assertTrue(entries.contains("pack.mcmeta"));
        assertTrue(entries.contains("assets/atui/font/space.json"));
        assertTrue(entries.contains("assets/atui/font/ui.json"));
        assertTrue(entries.contains("assets/minecraft/textures/gui/sprites/boss_bar/white_background.png"));
        assertTrue(entries.contains("assets/minecraft/textures/gui/sprites/boss_bar/white_progress.png"));
        assertTrue(entries.contains("assets/atui/textures/ui/cursor_normal.png"));
        assertTrue(entries.contains("assets/atui/textures/ui/cursor_hover.png"));
    }
}
