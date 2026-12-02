package dev.atui.pack;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.render.PlayerSkinCache;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaAndAvatarTest {

    @Test
    void decodesMultiFrameGifAndBakesPlayerHeadAndGifIntoPack(@TempDir Path tempDir) throws Exception {
        Logger logger = Logger.getLogger("MediaAndAvatarTest");
        Path imagesDir = tempDir.resolve("images");
        Files.createDirectories(imagesDir);
        Path gifPath = imagesDir.resolve("pulse.gif");
        writeTwoFrameGif(gifPath);

        List<GifDecoder.DecodedFrame> frames = GifDecoder.decode(gifPath, 16, 16, 2, 16, 1.0, logger);
        assertEquals(2, frames.size());
        assertTrue(frames.get(0).delayMs() >= 80);

        AtUiConfig config = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 4, 8, 32),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        UiPage hud = new UiPage(
                "media_hud", "Media HUD", PageMode.HUD, true, null, 2, 480, 270, true, false,
                List.of(
                        new UiElement.GifElement("anim", 10, 10, 16, 16, 1, null, "pulse.gif", 2, 16, 1.0),
                        new UiElement.PlayerHeadElement("face", 34, 10, 16, 2, null, true)
                )
        );

        ResourcePackBuilder builder = new ResourcePackBuilder(logger, tempDir);
        BuiltPack pack = builder.build(config, List.of(hud));

        assertNotNull(pack.gifFrameGlyph("media_hud", "anim", 0L, 0));
        assertNotNull(pack.gifFrameGlyph("media_hud", "anim", 120L, 8));
        for (int row = 0; row < 8; row++) {
            assertNotNull(pack.headRowGlyph("media_hud", "face", row, 0));
            assertNotNull(pack.headRowGlyph("media_hud", "face", row, -16));
        }

        Set<String> zipNames = new HashSet<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(pack.zipBytes()))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                zipNames.add(ze.getName());
            }
        }
        assertTrue(zipNames.contains("assets/atui/textures/ui/pixel.png"));
        assertTrue(zipNames.contains("assets/atui/textures/ui/media_hud_anim_f0.png"));
        assertTrue(zipNames.contains("assets/atui/textures/ui/media_hud_anim_f1.png"));
    }

    @Test
    void extractsFaceAndHatLayerFromStandard64x64Skin() {
        BufferedImage skin = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        // Base face (8..15, 8..15) filled solid blue (#0000FF)
        for (int y = 8; y < 16; y++) {
            for (int x = 8; x < 16; x++) {
                skin.setRGB(x, y, 0xFF0000FF);
            }
        }
        // Hat top-left pixel (40, 8) solid red (#FF0000), pixel (41, 8) transparent
        skin.setRGB(40, 8, 0xFFFF0000);
        skin.setRGB(41, 8, 0x00000000);

        PlayerSkinCache.HeadPixels extracted = PlayerSkinCache.extractFromSkinImage(skin);
        assertEquals(0x0000FF, extracted.pixels(false)[0]);
        assertEquals(0xFF0000, extracted.pixels(true)[0]);
        assertEquals(0x0000FF, extracted.pixels(true)[1]);
    }

    private static void writeTwoFrameGif(Path path) throws Exception {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(path.toFile())) {
            writer.setOutput(ios);
            writer.prepareWriteSequence(null);

            for (Color color : new Color[]{Color.CYAN, Color.MAGENTA}) {
                BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = img.createGraphics();
                g.setColor(color);
                g.fillRect(0, 0, 8, 8);
                g.dispose();

                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param);
                String formatName = meta.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(formatName);
                IIOMetadataNode gce = new IIOMetadataNode("GraphicControlExtension");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("delayTime", "10");
                gce.setAttribute("transparentColorIndex", "0");
                root.appendChild(gce);
                meta.setFromTree(formatName, root);

                writer.writeToSequence(new IIOImage(img, null, meta), param);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
    }
}
