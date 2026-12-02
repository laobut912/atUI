package dev.atui.model;

import dev.atui.config.AtUiConfig;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageSerializerTest {

    @Test
    void roundTripsAllElementTypesThroughYaml(@TempDir Path tempDir) throws Exception {
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 2, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        UiPage original = new UiPage(
                "shop_menu", "Cửa hàng máy chủ", PageMode.SCREEN, false, "server.shop", 1, 480, 270, true, true,
                List.of(
                        new UiElement.PanelElement("bg", 80, 30, 320, 200, 1, null,
                                UiColor.DARK_CARD, new UiColor(0xFF1E293B), UiColor.ACCENT_BLUE, 2, 8, true),
                        new UiElement.ImageElement("logo", 92, 40, 24, 24, 2, null, "logo.png", 4),
                        new UiElement.TextElement("hdr", 124, 46, 200, 10, 3, "%player_level% >= 1",
                                "Xin chào %player_name%", "SansSerif", 10, TextAlign.CENTER, UiColor.WHITE, true, true),
                        new UiElement.ProgressBarElement("hp", 100, 80, 120, 8, 4, null,
                                "%player_health%", "%player_max_health%",
                                new UiColor(0xCC1E293B), new UiColor(0xFFEF4444), new UiColor(0xFFF43F5E),
                                new UiColor(0xFF475569), 3, 20),
                        new UiElement.ButtonElement("buy", 160, 140, 140, 26, 5, null,
                                "Mua vật phẩm", "SansSerif", 9, UiColor.WHITE, new UiColor(0xFFFDE68A),
                                new UiColor(0xE61E293B), new UiColor(0xF22563EB),
                                new UiColor(0xFF334155), new UiColor(0xFF60A5FA), 1, 5,
                                "Click để mua", List.of("[player] shop", "[close]"), "minecraft:ui.button.click")
                )
        );

        Path saved = PageSerializer.saveToDisk(tempDir, null, original);
        assertTrue(saved.toString().endsWith("shop_menu.yml"));

        PageLoader loader = new PageLoader(Logger.getLogger("PageSerializerTest"), cfg);
        UiPage reloaded = loader.loadPage(tempDir, saved);

        assertEquals(original.id(), reloaded.id());
        assertEquals(original.title(), reloaded.title());
        assertEquals(original.mode(), reloaded.mode());
        assertEquals(original.permission(), reloaded.permission());
        assertEquals(original.elements().size(), reloaded.elements().size());
        assertEquals(original.elements().get(4), reloaded.elements().get(4));
    }
}
