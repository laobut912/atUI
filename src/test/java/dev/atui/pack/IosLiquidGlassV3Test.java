package dev.atui.pack;

import com.google.gson.JsonObject;
import dev.atui.config.AtUiConfig;
import dev.atui.editor.PageJsonCodec;
import dev.atui.model.PageLoader;
import dev.atui.model.PageMode;
import dev.atui.model.PageSerializer;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.render.MotionTracker;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class IosLiquidGlassV3Test {

    private static AtUiConfig defaultV3Config() {
        return new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 0, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 0, "bevietnam", 4, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 48.0, 28.0, "ui.button.click", 1.5f, "ui.button.click", 1.0f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );
    }

    @Test
    void squircleFresnelOpticsAndLightDarkCalibrationWorkAccurately() {
        // Intermediate radius generates Apple continuous Squircle Path2D
        Shape squircle = AssetBaker.createSquircleShape(0, 0, 140, 80, 14);
        assertInstanceOf(Path2D.class, squircle);
        // Full capsule radius produces pill RoundRectangle2D
        Shape pill = AssetBaker.createSquircleShape(0, 0, 120, 22, 11);
        assertInstanceOf(RoundRectangle2D.class, pill);

        assertTrue(AssetBaker.isLightColor(new UiColor(0xA4F8FBFF)));
        assertFalse(AssetBaker.isLightColor(new UiColor(0x7A0E1422)));

        // True Fresnel optical check: edge pixels of a Clear Light card are more luminous/opaque than interior center
        BufferedImage clearCard = AssetBaker.bakeLiquidGlassBox(
                140, 80,
                new UiColor(0x98F8FBFF),
                new UiColor(0x84EBF2FC),
                new UiColor(0xFFFFFFFF),
                1, 14, true, false, -1.0, false
        );
        int centerAlpha = (clearCard.getRGB(140, 80) >>> 24) & 0xFF;
        int topRimAlpha = (clearCard.getRGB(70, 2) >>> 24) & 0xFF;
        assertTrue(centerAlpha >= 110 && centerAlpha <= 200,
                "Center of iOS Clear Glass should remain genuinely translucent, got alpha=" + centerAlpha);
        assertTrue(topRimAlpha > centerAlpha,
                "Fresnel top-left specular rim alpha (" + topRimAlpha + ") should exceed center alpha (" + centerAlpha + ")");
    }

    @Test
    void springPhysicsAndAdaptiveDayNightSwitchingBehaveNaturally() {
        // Spring slide-in starts at +16px, eases smoothly with subtle negative elastic overshoot, and settles at 0px
        long openMs = 1_000L;
        assertEquals(16, MotionTracker.computeSlideInOffsetX(openMs, openMs));
        boolean sawOvershoot = false;
        for (long dt = 10; dt < 220; dt += 10) {
            if (MotionTracker.computeSlideInOffsetX(openMs, openMs + dt) < 0) {
                sawOvershoot = true;
                break;
            }
        }
        assertTrue(sawOvershoot, "Underdamped iOS Spring Physics should exhibit subtle elastic overshoot");
        assertEquals(0, MotionTracker.computeSlideInOffsetX(openMs, openMs + 220));

        // Adaptive Glass day/night/cave/dimension logic
        assertFalse(MotionTracker.shouldUseDarkAdaptiveGlass(6_000L, 15, false), "Sunny noon outdoors -> Clear Light");
        assertTrue(MotionTracker.shouldUseDarkAdaptiveGlass(15_000L, 15, false), "Midnight outdoors -> Dark Crystal");
        assertTrue(MotionTracker.shouldUseDarkAdaptiveGlass(6_000L, 3, false), "Deep cave at noon -> Dark Crystal");
        assertTrue(MotionTracker.shouldUseDarkAdaptiveGlass(6_000L, 15, true), "Nether/End dimension -> Dark Crystal");
    }

    @Test
    void adaptiveGlassAndAllTenBundledIosPagesLoadSerializeAndBuildCleanly(@TempDir Path tempDir) throws Exception {
        List<String> bundled = List.of(
                "pages/hud/dynamic_island.yml",
                "pages/hud/scoreboard.yml",
                "pages/hud/status_bar.yml",
                "pages/hud/minimap.yml",
                "pages/hud/quest_tracker.yml",
                "pages/hud/boss_bar_rpg.yml",
                "pages/screens/main_menu.yml",
                "pages/screens/glass_shop.yml",
                "pages/screens/rpg_profile.yml",
                "pages/screens/tictactoe.yml"
        );
        Path pagesDir = tempDir.resolve("pages");
        for (String res : bundled) {
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(res)) {
                assertNotNull(is, "Missing bundled resource: " + res);
                Path dst = pagesDir.resolve(res.substring("pages/".length()));
                Files.createDirectories(dst.getParent());
                Files.copy(is, dst);
            }
        }

        PageLoader loader = new PageLoader(Logger.getAnonymousLogger(), defaultV3Config());
        List<UiPage> pages = loader.loadAll(pagesDir);
        assertEquals(10, pages.size());

        UiPage island = pages.stream().filter(p -> p.id().equals("dynamic_island")).findFirst().orElseThrow();
        assertEquals(PageMode.HUD, island.mode());
        assertTrue(island.autoOpen());

        UiPage sb = pages.stream().filter(p -> p.id().equals("scoreboard")).findFirst().orElseThrow();
        assertTrue(sb.adaptiveGlass());

        // YAML & JSON round-trip preserves adaptive-glass flag
        String yaml = PageSerializer.toYamlString(sb);
        assertTrue(yaml.contains("adaptive-glass: true"));
        JsonObject json = PageJsonCodec.encodePage(sb);
        assertTrue(json.get("adaptiveGlass").getAsBoolean());
        UiPage decoded = PageJsonCodec.decodePage(json, "bevietnam");
        assertTrue(decoded.adaptiveGlass());

        // Full ResourcePackBuilder builds all 10 iOS Clear Glass pages with zero errors
        ResourcePackBuilder packBuilder = new ResourcePackBuilder(Logger.getAnonymousLogger(), tempDir);
        BuiltPack pack = packBuilder.build(defaultV3Config(), pages);
        assertNotNull(pack.glyphForTheme("dynamic_island", "default", "island_pill", 0));
        assertNotNull(pack.glyphForTheme("dynamic_island", "clear", "island_pill", 0));
        assertNotNull(pack.glyphForTheme("scoreboard", "dark", "bg_card", 0));
        assertNotNull(pack.scrollIndicatorGlyph("main_menu", 0));
    }
}
