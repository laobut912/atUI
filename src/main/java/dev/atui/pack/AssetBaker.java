package dev.atui.pack;

import dev.atui.model.UiColor;
import dev.atui.model.UiElement;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * Bakes crisp 2D UI graphics (rounded cards, gradients, borders, progress bar steps,
 * user images, cursor sprites, and transparent BossBar channel sprites) using Java2D.
 */
public final class AssetBaker {

    private final Logger logger;
    private final Path imagesDir;

    public AssetBaker(Logger logger, Path imagesDir) {
        this.logger = logger;
        this.imagesDir = imagesDir;
    }

    public BufferedImage bakePanel(UiElement.PanelElement panel) {
        return bakeBox(
                panel.width(),
                panel.height(),
                panel.fillColor(),
                panel.gradientEndColor(),
                panel.borderColor(),
                panel.borderWidth(),
                panel.cornerRadius(),
                panel.shadow()
        );
    }

    public BufferedImage bakeButton(UiElement.ButtonElement button, boolean hovered) {
        UiColor fill = hovered ? button.hoverFillColor() : button.fillColor();
        UiColor border = hovered ? button.hoverBorderColor() : button.borderColor();
        UiColor gradientEnd = shiftBrightness(fill, hovered ? 0.92f : 0.85f);
        return bakeBox(
                button.width(),
                button.height(),
                fill,
                gradientEnd,
                border,
                button.borderWidth(),
                button.cornerRadius(),
                hovered
        );
    }

    public BufferedImage bakeProgressBarStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img);

        int r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2);
        RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.5, h - 0.5, r * 2.0, r * 2.0);
        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);

        if (step > 0 && totalSteps > 0) {
            double ratio = Math.min(1.0, (double) step / totalSteps);
            int fillW = Math.max(1, (int) Math.round((w - 2) * ratio));
            g.setClip(outer);
            if (bar.fillEndColor() != null) {
                g.setPaint(new GradientPaint(1, 0, bar.fillColor().toAwt(), Math.max(2, fillW), 0, bar.fillEndColor().toAwt()));
            } else {
                g.setColor(bar.fillColor().toAwt());
            }
            g.fill(new RoundRectangle2D.Double(1, 1, fillW, Math.max(1, h - 2), r * 1.6, r * 1.6));
            g.setClip(null);
        }

        if (bar.borderColor() != null && bar.borderColor().alpha() > 0) {
            g.setColor(bar.borderColor().toAwt());
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1.0, h - 1.0, r * 2.0, r * 2.0));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    public BufferedImage bakeImage(UiElement.ImageElement elem) {
        int w = elem.width();
        int h = elem.height();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(out);

        BufferedImage src = loadImageSafe(elem.source());
        if (src != null) {
            if (elem.cornerRadius() > 0) {
                int r = Math.min(elem.cornerRadius(), Math.min(w, h) / 2);
                g.setClip(new RoundRectangle2D.Double(0, 0, w, h, r * 2.0, r * 2.0));
            }
            g.drawImage(src, 0, 0, w, h, null);
        } else {
            // Visible magenta/dark checkerboard placeholder when image file is missing
            g.setColor(new Color(30, 41, 59, 220));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(244, 63, 94, 220));
            g.drawRect(0, 0, w - 1, h - 1);
            g.drawLine(0, 0, w - 1, h - 1);
            g.drawLine(w - 1, 0, 0, h - 1);
        }

        ensureRightEdgeAnchor(out);
        g.dispose();
        return out;
    }

    public BufferedImage bakeDimBackdrop(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(5, 8, 16, 145));
        g.fillRect(0, 0, width, height);
        g.dispose();
        return img;
    }

    public BufferedImage bakeCursor(boolean hoveringButton) {
        int size = 14;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img);

        int[] xs = { 1, 1, 4, 6, 8, 6, 10 };
        int[] ys = { 1, 11, 8, 12, 11, 7, 7 };
        Polygon arrow = new Polygon(xs, ys, xs.length);

        // Soft shadow
        g.translate(1, 1);
        g.setColor(new Color(0, 0, 0, 120));
        g.fillPolygon(arrow);
        g.translate(-1, -1);

        // Fill
        g.setColor(hoveringButton ? new Color(56, 189, 248, 255) : new Color(255, 255, 255, 255));
        g.fillPolygon(arrow);

        // Crisp dark outline
        g.setColor(new Color(15, 23, 42, 245));
        g.setStroke(new BasicStroke(1.1f));
        g.drawPolygon(arrow);

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    public BufferedImage bakeTransparentSprite(int width, int height) {
        return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    }

    private BufferedImage bakeBox(
            int w,
            int h,
            UiColor fill,
            UiColor gradientEnd,
            UiColor border,
            int borderWidth,
            int radius,
            boolean shadow
    ) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img);

        int pad = shadow && w > 6 && h > 6 ? 2 : 0;
        int boxW = Math.max(1, w - pad);
        int boxH = Math.max(1, h - pad);
        int r = Math.min(radius, Math.min(boxW, boxH) / 2);

        if (pad > 0) {
            g.setColor(new Color(0, 0, 0, 90));
            g.fill(new RoundRectangle2D.Double(pad, pad, boxW - 0.5, boxH - 0.5, r * 2.0, r * 2.0));
        }

        RoundRectangle2D shape = new RoundRectangle2D.Double(0, 0, boxW - 0.5, boxH - 0.5, r * 2.0, r * 2.0);
        if (gradientEnd != null) {
            g.setPaint(new GradientPaint(0, 0, fill.toAwt(), 0, boxH, gradientEnd.toAwt()));
        } else {
            g.setColor(fill.toAwt());
        }
        g.fill(shape);

        if (border != null && borderWidth > 0 && border.alpha() > 0) {
            float half = borderWidth / 2.0f;
            g.setColor(border.toAwt());
            g.setStroke(new BasicStroke(borderWidth));
            g.draw(new RoundRectangle2D.Double(
                    half,
                    half,
                    Math.max(1, boxW - borderWidth),
                    Math.max(1, boxH - borderWidth),
                    r * 2.0,
                    r * 2.0
            ));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    private BufferedImage loadImageSafe(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return null;
        }
        try {
            Path resolved = imagesDir.resolve(relativePath).normalize();
            if (!resolved.startsWith(imagesDir.normalize()) || !Files.isRegularFile(resolved)) {
                return null;
            }
            return ImageIO.read(resolved.toFile());
        } catch (IOException ex) {
            logger.warning("Failed to load UI image '" + relativePath + "': " + ex.getMessage());
            return null;
        }
    }

    /**
     * Ensures Minecraft's {@code BitmapProvider} measures the full intended pixel width
     * even when a panel has rounded corners or shadow padding on the rightmost column.
     */
    private static void ensureRightEdgeAnchor(BufferedImage img) {
        int x = img.getWidth() - 1;
        int argb = img.getRGB(x, 0);
        if (((argb >>> 24) & 0xFF) == 0) {
            img.setRGB(x, 0, 0x01000000);
        }
    }

    private static Graphics2D prepareGraphics(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setComposite(AlphaComposite.SrcOver);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        return g;
    }

    private static UiColor shiftBrightness(UiColor c, float factor) {
        int r = Math.min(255, Math.max(0, Math.round(c.red() * factor)));
        int g = Math.min(255, Math.max(0, Math.round(c.green() * factor)));
        int b = Math.min(255, Math.max(0, Math.round(c.blue() * factor)));
        return new UiColor((c.alpha() << 24) | (r << 16) | (g << 8) | b);
    }

    /**
     * Computes exact Minecraft horizontal advance in GUI pixels for a 1:1 baked bitmap glyph.
     */
    public static int computeAdvance(BufferedImage img) {
        int actual = FontAtlasBuilder.scanActualGlyphWidth(img, 0, 0, img.getWidth(), img.getHeight());
        return actual + 1;
    }
}
