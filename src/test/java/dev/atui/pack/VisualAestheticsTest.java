package dev.atui.pack;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.model.UiStyle;
import dev.atui.render.RichTextParser;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class VisualAestheticsTest {

    @Test
    void hiDpiAssetBakerRendersAllFiveStylesSegmentedBarAndNineSlice(@TempDir Path tempDir) throws Exception {
        AssetBaker baker = new AssetBaker(Logger.getAnonymousLogger(), tempDir);

        for (UiStyle style : UiStyle.values()) {
            UiElement.PanelElement panel = new UiElement.PanelElement(
                    "p_" + style, 0, 0, 120, 48, 1, null,
                    UiColor.DARK_CARD, new UiColor(0xEE1E293B), UiColor.ACCENT_BLUE,
                    1, 6, true, style
            );
            BufferedImage img = baker.bakePanel(panel);
            assertEquals(120 * AssetBaker.HIDPI_SCALE, img.getWidth());
            assertEquals(48 * AssetBaker.HIDPI_SCALE, img.getHeight());
            assertEquals(121, AssetBaker.computeAdvance(img, 48));
        }

        // Segmented glossy progress bar
        UiElement.ProgressBarElement bar = new UiElement.ProgressBarElement(
                "hp", 0, 0, 100, 8, 2, null, "15", "20",
                new UiColor(0xCC1E293B), new UiColor(0xFFDC2626), new UiColor(0xFFFB7185),
                UiColor.ACCENT_BLUE, 3, 20, 10
        );
        BufferedImage barImg = baker.bakeProgressBarStep(bar, 15, 20);
        assertEquals(200, barImg.getWidth());
        assertEquals(16, barImg.getHeight());
        assertEquals(101, AssetBaker.computeAdvance(barImg, 8));

        // 9-Slice image preserves exact corner pixels when stretched
        BufferedImage src = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 24; y++) {
            for (int x = 0; x < 24; x++) {
                boolean border = x < 6 || x >= 18 || y < 6 || y >= 18;
                src.setRGB(x, y, border ? Color.ORANGE.getRGB() : Color.BLUE.getRGB());
            }
        }
        ImageIO.write(src, "png", tempDir.resolve("frame.png").toFile());
        UiElement.ImageElement sliced = new UiElement.ImageElement(
                "frm", 0, 0, 96, 40, 1, null, "frame.png", 0, 6
        );
        BufferedImage out = baker.bakeImage(sliced);
        assertEquals(96 * AssetBaker.HIDPI_SCALE, out.getWidth());
        assertEquals(40 * AssetBaker.HIDPI_SCALE, out.getHeight());
        // Corner pixel stays orange, center pixel stays blue
        assertEquals(Color.ORANGE.getRGB(), out.getRGB(2, 2));
        assertEquals(Color.BLUE.getRGB(), out.getRGB(out.getWidth() / 2, out.getHeight() / 2));

        // HiDPI cursor has 28x28 pixels and logical advance 15 at height=14
        BufferedImage cur = baker.bakeCursor(true);
        assertEquals(28, cur.getWidth());
        assertEquals(28, cur.getHeight());
        assertEquals(15, AssetBaker.computeAdvance(cur, 14));
    }

    @Test
    void vectorIconsAndRichTextGradientWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        BufferedImage sheet = VectorIconBaker.bakeIconSheet();
        assertEquals(96, sheet.getWidth());
        assertEquals(96, sheet.getHeight());
        assertEquals(16, VectorIconBaker.iconNames().size());
        assertNotNull(VectorIconBaker.codepointOf("heart"));
        assertTrue(VectorIconBaker.isIconChar(VectorIconBaker.codepointOf("crown")));

        Set<Character> asciiAndVi = Set.of('a', 't', 'U', 'I', 'V', 'i', 'ệ', '1', '8', '/', '2', '0');
        List<RichTextParser.StyledRun> runs = RichTextParser.parse(
                ":crown: <gradient:#38bdf8:#c084fc>atUI</gradient> <red>18</red>",
                NamedTextColor.WHITE,
                false,
                asciiAndVi
        );
        assertTrue(runs.size() >= 4);
        // First run is the isolated multi-color white icon run
        assertTrue(runs.get(0).isIcon());
        assertEquals(NamedTextColor.WHITE, runs.get(0).color());

        String plain = RichTextParser.toPlainDisplay(":heart: <gradient:#38bdf8:#c084fc>Xin chào</gradient>");
        assertEquals("♥ Xin chào", plain);

        // Full ResourcePackBuilder emits icons.png and button tooltip pill cleanly
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 0, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 0, "SansSerif", 8, 16, 32),
                new AtUiConfig.CursorConfig(1.0, 48.0, 28.0, "ui.button.click", 1.5f, "ui.button.click", 1.0f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );
        UiPage screen = new UiPage(
                "shop", "Shop", PageMode.SCREEN, false, null, 1, 480, 270, true, true,
                List.of(
                        new UiElement.ButtonElement(
                                "buy", 100, 100, 110, 24, 2, null,
                                ":coin: Mua ngay", "SansSerif", 8,
                                UiColor.WHITE, UiColor.WHITE,
                                UiColor.DARK_CARD, UiColor.ACCENT_BLUE,
                                UiColor.ACCENT_BLUE, UiColor.WHITE,
                                1, 5, ":spark: <gold>Giá 100 xu</gold>",
                                List.of("[close]"), null, UiStyle.GLASS
                        )
                )
        );

        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getAnonymousLogger(), tempDir);
        BuiltPack pack = builder.build(cfg, List.of(screen));
        assertNotNull(pack.glyph(ResourcePackBuilder.tooltipKey("shop", "buy")));
        try (ZipFile zf = new ZipFile(pack.zipPath().toFile())) {
            assertNotNull(zf.getEntry(VectorIconBaker.ICON_TEXTURE_ZIP));
            assertNotNull(zf.getEntry("assets/atui/textures/ui/shop_buy_tip.png"));
        }
    }
}
