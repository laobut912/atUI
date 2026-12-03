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
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Logger;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class LiquidGlassV2Test {

    private static AtUiConfig defaultV2Config() {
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
    void bundledBeVietnam3xRegularAndTrueBoldAtlasesHaveSymbolsAndZeroCellBleed(@TempDir Path tempDir) {
        FontAtlasBuilder builder = new FontAtlasBuilder(Logger.getAnonymousLogger(), tempDir);
        FontAtlasBuilder.BakedFontAtlas regular = builder.buildAtlas("bevietnam", 8, false);
        FontAtlasBuilder.BakedFontAtlas bold = builder.buildAtlas("bevietnam", 8, true);

        assertEquals("bevietnam", regular.familyKey());
        assertEquals("bevietnam_b", bold.familyKey());
        assertEquals(8 * 3, regular.atlasImage().getHeight() / regular.rows().length);

        // Must support Vietnamese stacked diacritics and new v2.0 UI symbols (×, ↻, ⚖, ◈)
        for (char c : new char[]{'Ắ', 'Ế', 'Ố', 'Ứ', 'Ệ', 'Ự', 'Đ', 'đ', '×', '↻', '⚖', '◈'}) {
            assertTrue(regular.charAdvances().containsKey(c), "Missing char in regular atlas: " + c);
            assertTrue(bold.charAdvances().containsKey(c), "Missing char in bold atlas: " + c);
            assertTrue(regular.charAdvances().get(c) >= 2);
        }

        // True Bold atlas pixels must genuinely differ from Regular (bundled bevietnam_bold.ttf)
        assertFalse(Arrays.equals(
                regular.atlasImage().getRGB(0, 0, regular.atlasImage().getWidth(), regular.atlasImage().getHeight(), null, 0, regular.atlasImage().getWidth()),
                bold.atlasImage().getRGB(0, 0, bold.atlasImage().getWidth(), bold.atlasImage().getHeight(), null, 0, bold.atlasImage().getWidth())
        ), "True Bold atlas should render distinct bold weight from Regular atlas");

        // Verify unused trailing cells on the last row have ZERO leaked pixels
        BufferedImage img = regular.atlasImage();
        int cellW = img.getWidth() / 16;
        int cellH = img.getHeight() / regular.rows().length;
        String lastRow = regular.rows()[regular.rows().length - 1];
        for (int col = 0; col < 16; col++) {
            if (lastRow.charAt(col) == '\u0000') {
                for (int y = 0; y < cellH; y++) {
                    for (int x = 0; x < cellW; x++) {
                        int argb = img.getRGB(col * cellW + x, (regular.rows().length - 1) * cellH + y);
                        assertEquals(0, (argb >>> 24) & 0xFF, "Pixel bled into empty atlas cell");
                    }
                }
            }
        }
    }

    @Test
    void radialGaugeRoundTripsThroughYamlAndJsonCodec(@TempDir Path tempDir) throws Exception {
        UiElement.RadialGaugeElement gauge = new UiElement.RadialGaugeElement(
                "mana_ring", 120, 90, 44, 3, "%player_level% >= 5",
                "%player_exp_pct%", "100",
                new UiColor(0x88192742), new UiColor(0xFF38BDF8), new UiColor(0xFFC084FC),
                4, 24, true
        );
        UiPage original = new UiPage(
                "gauge_demo", "Gauge Demo", PageMode.SCREEN, false, null, 1, 480, 270,
                true, true, List.of(gauge)
        );

        // YAML round-trip
        String yaml = PageSerializer.toYamlString(original);
        Path ymlFile = tempDir.resolve("gauge_demo.yml");
        Files.writeString(ymlFile, yaml);
        PageLoader loader = new PageLoader(Logger.getAnonymousLogger(), defaultV2Config());
        UiPage reloaded = loader.loadPage(tempDir, ymlFile);
        assertNotNull(reloaded);
        assertEquals(1, reloaded.elements().size());
        UiElement.RadialGaugeElement rgYaml = assertInstanceOf(UiElement.RadialGaugeElement.class, reloaded.elements().get(0));
        assertEquals(44, rgYaml.size());
        assertEquals(4, rgYaml.thickness());
        assertEquals(24, rgYaml.steps());
        assertTrue(rgYaml.glassCenter());
        assertEquals("%player_exp_pct%", rgYaml.valueExpr());

        // JSON codec round-trip (Web Studio 2.0)
        JsonObject encoded = PageJsonCodec.encodePage(original);
        UiPage decoded = PageJsonCodec.decodePage(encoded, "bevietnam");
        UiElement.RadialGaugeElement rgJson = assertInstanceOf(UiElement.RadialGaugeElement.class, decoded.elements().get(0));
        assertEquals(gauge.size(), rgJson.size());
        assertEquals(gauge.thickness(), rgJson.thickness());
        assertEquals(gauge.steps(), rgJson.steps());
        assertEquals(gauge.fillEndColor(), rgJson.fillEndColor());
    }

    @Test
    void liquidGlassV2PackBuildsBossBarRpgRadialGaugesClickRippleAndScrollPills(@TempDir Path tempDir) throws Exception {
        Path pagesDir = tempDir.resolve("pages");
        Files.createDirectories(pagesDir);

        for (String res : List.of(
                "pages/hud/boss_bar_rpg.yml",
                "pages/screens/rpg_profile.yml",
                "pages/screens/main_menu.yml"
        )) {
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(res)) {
                assertNotNull(is, "Bundled resource missing: " + res);
                Path dst = pagesDir.resolve(res.substring("pages/".length()));
                Files.createDirectories(dst.getParent());
                Files.copy(is, dst);
            }
        }

        PageLoader loader = new PageLoader(Logger.getAnonymousLogger(), defaultV2Config());
        List<UiPage> pages = loader.loadAll(pagesDir);
        assertEquals(3, pages.size());

        ResourcePackBuilder packBuilder = new ResourcePackBuilder(Logger.getAnonymousLogger(), tempDir);
        BuiltPack pack = packBuilder.build(defaultV2Config(), pages);

        // Verify Radial Gauge glyphs across themes on boss_bar_rpg & rpg_profile
        assertNotNull(pack.radialGaugeGlyphForTheme("boss_bar_rpg", "default", "boss_phase_ring", 10, 0));
        assertNotNull(pack.radialGaugeGlyphForTheme("boss_bar_rpg", "frost", "boss_phase_ring", 10, 0));
        assertNotNull(pack.radialGaugeGlyphForTheme("rpg_profile", "default", "gauge_hp", 16, 0));

        // Verify Button Click Ripple Pulse glyph
        assertNotNull(pack.buttonClickGlyph("main_menu", "btn_shop"));

        // Verify Liquid Glass Scroll Indicator Pill glyphs for main_menu (max-scroll: 1 -> 2 pages)
        assertNotNull(pack.scrollIndicatorGlyph("main_menu", 0));
        assertNotNull(pack.scrollIndicatorGlyph("main_menu", 1));

        // Verify True Bold & Regular font atlases in ZIP
        try (ZipFile zf = new ZipFile(pack.zipPath().toFile())) {
            assertNotNull(zf.getEntry("assets/atui/textures/font/atlas_bevietnam_b_9.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/main_menu_btn_shop_click.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/main_menu_scroll_0.png"));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/rpg_profile_gauge_hp_rg12.png"));
        }
    }
}
