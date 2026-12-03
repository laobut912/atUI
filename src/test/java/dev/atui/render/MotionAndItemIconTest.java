package dev.atui.render;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageLoader;
import dev.atui.model.PageMode;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.model.UiStyle;
import dev.atui.pack.AssetBaker;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.ItemIconBaker;
import dev.atui.pack.ResourcePackBuilder;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class MotionAndItemIconTest {

    @Test
    void motionTrackerSmoothLerpsTrailingDamageBarAndSlideIn() {
        MotionTracker tracker = new MotionTracker();

        // First sample snaps immediately to full health (no initial ramp-up)
        MotionTracker.BarMotion init = tracker.sampleProgress("hud::hp", 1.0, 1000L);
        assertEquals(1.0, init.displayRatio(), 0.001);
        assertEquals(1.0, init.trailRatio(), 0.001);
        assertFalse(init.animating());

        // Player takes 50% damage -> display lerps down, trail holds during 180ms hit-stop
        MotionTracker.BarMotion hit1 = tracker.sampleProgress("hud::hp", 0.5, 1050L);
        assertTrue(hit1.displayRatio() < 1.0 && hit1.displayRatio() > 0.5);
        assertEquals(1.0, hit1.trailRatio(), 0.001);
        assertTrue(hit1.animating());
        assertTrue(tracker.hasActiveAnimations());

        // After hit-stop (>180ms), trail smoothly glides downward behind display
        MotionTracker.BarMotion hit2 = tracker.sampleProgress("hud::hp", 0.5, 1280L);
        assertTrue(hit2.trailRatio() < 1.0 && hit2.trailRatio() > hit2.displayRatio());

        // Eventually converges cleanly to target
        MotionTracker.BarMotion settled = hit2;
        for (long t = 1400L; t <= 3600L; t += 150L) {
            settled = tracker.sampleProgress("hud::hp", 0.5, t);
        }
        assertEquals(0.5, settled.displayRatio(), 0.005);
        assertEquals(0.5, settled.trailRatio(), 0.005);
        assertFalse(settled.animating());

        // Screen spring slide-in starts at 16px, glides down with subtle spring bounce, settles at 0px by 220ms
        assertEquals(16, MotionTracker.computeSlideInOffsetX(2000L, 2000L));
        int early = MotionTracker.computeSlideInOffsetX(2000L, 2040L);
        assertTrue(early > 0 && early < 16);
        assertEquals(0, MotionTracker.computeSlideInOffsetX(2000L, 2220L));
    }

    @Test
    void pureLiquidGlassStyleItemIconsGlintHoverShimmerAndShowcasePagesWork(@TempDir Path tempDir) throws Exception {
        // Only GLASS style remains; legacy strings map cleanly to GLASS
        assertEquals(1, UiStyle.values().length);
        assertEquals(UiStyle.GLASS, UiStyle.parse("neon"));
        assertEquals(UiStyle.GLASS, UiStyle.parse("rpg"));
        assertEquals(UiStyle.GLASS, UiStyle.parse("pixel"));

        ItemIconBaker itemBaker = new ItemIconBaker(Logger.getAnonymousLogger(), tempDir);
        for (String mat : ItemIconBaker.BUILTIN_MATERIALS) {
            UiElement.ItemIconElement elem = new UiElement.ItemIconElement(
                    "it_" + mat, 0, 0, 24, 2, null, mat, true, true, null
            );
            BufferedImage img = itemBaker.bakeItemIcon(elem, 1);
            assertEquals(24 * AssetBaker.HIDPI_SCALE, img.getWidth());
            assertEquals(24 * AssetBaker.HIDPI_SCALE, img.getHeight());
            assertEquals(25, AssetBaker.computeAdvance(img, 24));
        }

        // Load all 3 brand-new Liquid Glass showcase pages and build pack end-to-end
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 0, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 0, "SansSerif", 8, 16, 32),
                new AtUiConfig.CursorConfig(1.0, 48.0, 28.0, "ui.button.click", 1.5f, "ui.button.click", 1.0f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        Path pagesDir = tempDir.resolve("pages");
        String[] bundled = {
                "pages/screens/glass_shop.yml",
                "pages/screens/rpg_profile.yml",
                "pages/hud/quest_tracker.yml"
        };
        for (String res : bundled) {
            Path dest = tempDir.resolve(res);
            Files.createDirectories(dest.getParent());
            try (InputStream is = getClass().getResourceAsStream("/" + res)) {
                assertNotNull(is, "Missing bundled resource " + res);
                Files.copy(is, dest);
            }
        }

        PageLoader loader = new PageLoader(Logger.getAnonymousLogger(), cfg);
        List<UiPage> pages = loader.loadAll(pagesDir);
        assertEquals(3, pages.size());

        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getAnonymousLogger(), tempDir);
        BuiltPack pack = builder.build(cfg, pages);

        // Verify item glint frames, trailing bar track+trail, radial gauge, and 6 hover shimmer frames
        assertNotNull(pack.itemIconGlyph("glass_shop", "ico_sword", true, 320L, 0));
        assertNotNull(pack.buttonHoverShimmerGlyph("glass_shop", "buy_sword", 285L));
        assertNotNull(pack.progressTrackGlyphForTheme("quest_tracker", "default", "quest_bar", 0));
        assertNotNull(pack.progressTrailGlyph("quest_tracker", "quest_bar", 12, 0));
        assertNotNull(pack.radialGaugeGlyphForTheme("rpg_profile", "default", "gauge_hp", 12, 0));

        try (ZipFile zf = new ZipFile(pack.zipPath().toFile())) {
            assertNotNull(zf.getEntry("assets/atui/textures/ui/glass_shop_ico_sword_g0.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/glass_shop_ico_sword_g3.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/glass_shop_buy_sword_hover_s0.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/glass_shop_buy_sword_hover_s5.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/quest_tracker_quest_bar_track.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/quest_tracker_quest_bar_tr12.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/rpg_profile_gauge_hp_rg12.png"));
        }
    }
}
