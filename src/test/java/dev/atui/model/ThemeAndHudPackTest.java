package dev.atui.model;

import dev.atui.config.AtUiConfig;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.ResourcePackBuilder;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThemeAndHudPackTest {

    @Test
    void loadsThemedScoreboardAndBakesMultiThemeAndVerticalOffsetFonts(@TempDir Path tempDir) throws Exception {
        Logger logger = Logger.getLogger("ThemeAndHudPackTest");
        AtUiConfig config = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 4, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        Path pagesDir = tempDir.resolve("pages/hud");
        Files.createDirectories(pagesDir);
        Path sbFile = pagesDir.resolve("scoreboard.yml");
        try (InputStream is = getClass().getResourceAsStream("/pages/hud/scoreboard.yml")) {
            assertNotNull(is, "Bundled scoreboard.yml should exist");
            Files.copy(is, sbFile);
        }

        PageLoader loader = new PageLoader(logger, config);
        UiPage scoreboard = loader.loadPage(tempDir.resolve("pages"), sbFile);

        assertTrue(scoreboard.movable());
        assertTrue(scoreboard.adaptiveGlass());
        assertEquals(List.of("default", "dark", "aurora", "emerald"), scoreboard.themeNames());

        UiElement.PanelElement defaultCard = (UiElement.PanelElement) scoreboard.elements().stream()
                .filter(e -> e.id().equals("bg_card")).findFirst().orElseThrow();
        UiElement.PanelElement auroraCard = (UiElement.PanelElement) scoreboard.resolveElementForTheme(defaultCard, "aurora");
        UiElement.PanelElement darkCard = (UiElement.PanelElement) scoreboard.resolveElementForTheme(defaultCard, "dark");
        assertNotEquals(defaultCard.borderColor(), auroraCard.borderColor());
        assertEquals(UiColor.parse("#DCE9D5FF", null), auroraCard.borderColor());
        assertEquals(UiStyle.GLASS, auroraCard.style());
        assertEquals(UiStyle.GLASS, darkCard.style());

        // Round-trip via PageSerializer preserves themes and @token bindings
        String savedYaml = PageSerializer.toYamlString(scoreboard);
        assertTrue(savedYaml.contains("themes:"));
        assertTrue(savedYaml.contains("'@card'") || savedYaml.contains("\"@card\"") || savedYaml.contains("@card"));

        ResourcePackBuilder builder = new ResourcePackBuilder(logger, tempDir);
        BuiltPack pack = builder.build(config, List.of(scoreboard));

        BuiltPack.GlyphRef defGlyph = pack.glyphForTheme("scoreboard", "default", "bg_card", 0);
        BuiltPack.GlyphRef auroraGlyph = pack.glyphForTheme("scoreboard", "aurora", "bg_card", 16);
        assertNotNull(defGlyph);
        assertNotNull(auroraGlyph);
        assertNotEquals(defGlyph.codepoint(), auroraGlyph.codepoint());
        assertEquals(Key.key("atui", "ui_dy_p16"), auroraGlyph.fontKey());

        Set<String> zipNames = new HashSet<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(pack.zipBytes()))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                zipNames.add(ze.getName());
            }
        }
        assertTrue(zipNames.contains("assets/atui/font/ui_dy_n48.json"));
        assertTrue(zipNames.contains("assets/atui/font/ui_dy_p48.json"));
        assertTrue(zipNames.contains("assets/atui/textures/ui/scoreboard_aurora_bg_card.png"));
        assertTrue(zipNames.contains("assets/atui/textures/ui/scoreboard_dark_bg_card.png"));
        assertTrue(zipNames.contains("assets/atui/textures/ui/scoreboard_emerald_bg_card.png"));
    }
}
