package dev.atui.pack;

import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiStyle;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * Bakes crisp HiDPI (2x supersampled) 2D UI graphics: rounded cards with 5 procedural
 * {@link UiStyle} aesthetics (Modern, Glass, Neon, RPG Bevel, Minecraft Pixel),
 * glossy & segmented progress bars, 9-slice images, styled tooltip pills, HiDPI cursors,
 * and transparent BossBar channel sprites.
 */
public final class AssetBaker {

    /** 2x internal supersampling so curves, borders, and highlights stay razor-sharp on Full HD/2K/4K displays. */
    public static final int HIDPI_SCALE = 2;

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
                panel.shadow(),
                panel.style(),
                false
        );
    }

    public BufferedImage bakeButton(UiElement.ButtonElement button, boolean hovered) {
        UiColor fill = hovered ? button.hoverFillColor() : button.fillColor();
        UiColor border = hovered ? button.hoverBorderColor() : button.borderColor();
        UiColor gradientEnd = shiftBrightness(fill, hovered ? 0.90f : 0.80f);
        return bakeBox(
                button.width(),
                button.height(),
                fill,
                gradientEnd,
                border,
                button.borderWidth(),
                button.cornerRadius(),
                hovered,
                button.style(),
                hovered
        );
    }

    public BufferedImage bakeTooltipPill(int width, int height) {
        return bakeBox(
                width,
                height,
                new UiColor(0xF2080F1E),
                new UiColor(0xF6111B33),
                new UiColor(0xFF38BDF8),
                1,
                4,
                true,
                UiStyle.GLASS,
                false
        );
    }

    public BufferedImage bakeProgressBarStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
        RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.25, h - 0.25, r * 2.0, r * 2.0);

        // Recessed dark track + subtle inner top shadow
        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);
        g.setClip(outer);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 65), 0, Math.max(2f, h * 0.45f), new Color(0, 0, 0, 0)));
        g.fillRect(0, 0, w, Math.max(2, h / 2));

        // Active fill bar + glossy upper sheen + glowing right tip
        if (step > 0 && totalSteps > 0) {
            double ratio = Math.min(1.0, (double) step / totalSteps);
            double fillW = Math.max(1.5, (w - 2.0) * ratio);
            RoundRectangle2D fillShape = new RoundRectangle2D.Double(
                    1.0, 1.0, fillW, Math.max(1.0, h - 2.0), r * 1.5, r * 1.5);

            if (bar.fillEndColor() != null) {
                g.setPaint(new GradientPaint(1f, 0f, bar.fillColor().toAwt(),
                        (float) Math.max(2.0, 1.0 + fillW), 0f, bar.fillEndColor().toAwt()));
            } else {
                g.setColor(bar.fillColor().toAwt());
            }
            g.fill(fillShape);

            // Glossy specular upper sheen
            g.setClip(fillShape);
            g.setPaint(new GradientPaint(
                    0f, 1f, new Color(255, 255, 255, 88),
                    0f, (float) Math.max(2.0, 1.0 + (h - 2.0) * 0.52), new Color(255, 255, 255, 0)
            ));
            g.fillRect(1, 1, (int) Math.ceil(fillW), Math.max(1, (h - 2) / 2 + 1));

            // Glowing tip highlight when partially filled
            if (ratio < 0.99 && fillW >= 3.0) {
                g.setColor(new Color(255, 255, 255, 130));
                g.fillRect((int) Math.round(fillW) - 1, 1, 2, Math.max(1, h - 2));
            }
            g.setClip(outer);
        }

        // Optional RPG segment dividers
        if (bar.segments() > 1 && w >= bar.segments() * 3) {
            g.setColor(new Color(0, 0, 0, 120));
            g.setStroke(new BasicStroke(0.75f));
            double segW = (w - 2.0) / bar.segments();
            for (int i = 1; i < bar.segments(); i++) {
                double sx = 1.0 + i * segW;
                g.draw(new Line2D.Double(sx, 1.0, sx, h - 1.0));
            }
        }
        g.setClip(null);

        if (bar.borderColor() != null && bar.borderColor().alpha() > 0) {
            g.setColor(bar.borderColor().toAwt());
            g.setStroke(new BasicStroke(0.85f));
            g.draw(new RoundRectangle2D.Double(0.45, 0.45, w - 0.9, h - 0.9, r * 2.0, r * 2.0));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    public BufferedImage bakeImage(UiElement.ImageElement elem) {
        int w = elem.width();
        int h = elem.height();
        BufferedImage out = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(out, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        BufferedImage src = loadImageSafe(elem.source());
        if (src != null) {
            if (elem.cornerRadius() > 0) {
                int r = Math.min(elem.cornerRadius(), Math.min(w, h) / 2);
                g.setClip(new RoundRectangle2D.Double(0, 0, w, h, r * 2.0, r * 2.0));
            }
            if (elem.slice() > 0) {
                drawNineSlice(g, src, w, h, elem.slice());
            } else {
                g.drawImage(src, 0, 0, w, h, null);
            }
        } else {
            g.setColor(new Color(30, 41, 59, 220));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(244, 63, 94, 220));
            g.setStroke(new BasicStroke(1f));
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
        g.setColor(new Color(5, 8, 16, 152));
        g.fillRect(0, 0, width, height);
        g.dispose();
        return img;
    }

    public BufferedImage bakeCursor(boolean hoveringButton) {
        int size = 14;
        BufferedImage img = new BufferedImage(size * HIDPI_SCALE, size * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        int[] xs = { 1, 1, 4, 6, 8, 6, 10 };
        int[] ys = { 1, 11, 8, 12, 11, 7, 7 };
        Polygon arrow = new Polygon(xs, ys, xs.length);

        // Soft multi-pass shadow / hover glow
        if (hoveringButton) {
            g.setColor(new Color(56, 189, 248, 70));
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolygon(arrow);
        }
        g.translate(0.9, 1.0);
        g.setColor(new Color(0, 0, 0, 110));
        g.fillPolygon(arrow);
        g.translate(-0.9, -1.0);

        // Fill
        g.setPaint(hoveringButton
                ? new GradientPaint(1, 1, new Color(186, 230, 253), 10, 12, new Color(56, 189, 248))
                : new GradientPaint(1, 1, new Color(255, 255, 255), 10, 12, new Color(226, 232, 240)));
        g.fillPolygon(arrow);

        // Crisp dark outline
        g.setColor(new Color(15, 23, 42, 248));
        g.setStroke(new BasicStroke(1.05f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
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
            boolean shadow,
            UiStyle style,
            boolean emphasizeHover
    ) {
        UiStyle effStyle = style == null ? UiStyle.MODERN : style;
        boolean antiAlias = effStyle != UiStyle.PIXEL;
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, antiAlias);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        if (effStyle == UiStyle.PIXEL) {
            paintPixelBox(g, w, h, fill, gradientEnd, border, shadow);
            ensureRightEdgeAnchor(img);
            g.dispose();
            return img;
        }

        double glowPad = (effStyle == UiStyle.NEON && w > 12 && h > 12) ? 2.0 : 0.0;
        double shadowPad = (shadow && w > 8 && h > 8) ? 2.0 : 0.0;
        double pad = Math.max(glowPad, shadowPad);
        double boxX = glowPad;
        double boxY = glowPad;
        double boxW = Math.max(2.0, w - (glowPad > 0 ? glowPad * 2.0 : shadowPad));
        double boxH = Math.max(2.0, h - (glowPad > 0 ? glowPad * 2.0 : shadowPad));
        double r = Math.min(radius, Math.min(boxW, boxH) / 2.0);

        // 1. Soft multi-pass drop shadow
        if (shadow && pad > 0) {
            int[] alphas = { 24, 34, 46 };
            double[] offsets = { 2.0, 1.3, 0.7 };
            for (int i = 0; i < alphas.length; i++) {
                g.setColor(new Color(2, 6, 23, alphas[i]));
                g.fill(new RoundRectangle2D.Double(
                        boxX + offsets[i], boxY + offsets[i],
                        boxW - 0.25, boxH - 0.25, r * 2.0, r * 2.0));
            }
        }

        // 2. Outer neon bloom halo for NEON style
        if (effStyle == UiStyle.NEON) {
            Color glowBase = border != null ? border.toAwt() : new Color(56, 189, 248);
            int[] glowAlphas = emphasizeHover ? new int[]{ 42, 75, 115 } : new int[]{ 28, 52, 85 };
            float[] glowWidths = { 4.2f, 2.6f, 1.4f };
            for (int i = 0; i < glowAlphas.length; i++) {
                g.setColor(new Color(glowBase.getRed(), glowBase.getGreen(), glowBase.getBlue(), glowAlphas[i]));
                g.setStroke(new BasicStroke(glowWidths[i]));
                g.draw(new RoundRectangle2D.Double(
                        boxX + 0.5, boxY + 0.5, boxW - 1.0, boxH - 1.0, r * 2.0, r * 2.0));
            }
        }

        // 3. Base fill / vertical gradient
        RoundRectangle2D shape = new RoundRectangle2D.Double(boxX, boxY, boxW - 0.25, boxH - 0.25, r * 2.0, r * 2.0);
        if (gradientEnd != null) {
            g.setPaint(new GradientPaint((float) boxX, (float) boxY, fill.toAwt(),
                    (float) boxX, (float) (boxY + boxH), gradientEnd.toAwt()));
        } else {
            g.setColor(fill.toAwt());
        }
        g.fill(shape);

        // 4. Surface aesthetic overlays (clipped neatly inside rounded shape)
        g.setClip(shape);
        switch (effStyle) {
            case MODERN -> {
                if (boxH >= 8) {
                    g.setColor(new Color(255, 255, 255, emphasizeHover ? 56 : 30));
                    g.setStroke(new BasicStroke(0.9f));
                    g.draw(new Line2D.Double(boxX + r * 0.5, boxY + 1.0, boxX + boxW - r * 0.5, boxY + 1.0));
                }
            }
            case GLASS -> {
                // Frosted diagonal glass sheen across upper half
                g.setPaint(new GradientPaint(
                        (float) boxX, (float) boxY, new Color(255, 255, 255, emphasizeHover ? 72 : 46),
                        (float) (boxX + boxW * 0.35), (float) (boxY + boxH * 0.65), new Color(255, 255, 255, 0)
                ));
                g.fill(shape);
                // Bright top luminous rim
                g.setPaint(new GradientPaint(
                        (float) boxX, (float) boxY, new Color(255, 255, 255, 30),
                        (float) (boxX + boxW * 0.5), (float) boxY, new Color(255, 255, 255, 130),
                        true
                ));
                g.setStroke(new BasicStroke(1.0f));
                g.draw(new Line2D.Double(boxX + 1.0, boxY + 0.9, boxX + boxW - 1.0, boxY + 0.9));
            }
            case NEON -> {
                Color glowBase = border != null ? border.toAwt() : new Color(56, 189, 248);
                // Subtle inner top glow band
                g.setPaint(new GradientPaint(
                        (float) boxX, (float) boxY, new Color(glowBase.getRed(), glowBase.getGreen(), glowBase.getBlue(), 52),
                        (float) boxX, (float) (boxY + Math.min(18.0, boxH * 0.45)), new Color(glowBase.getRed(), glowBase.getGreen(), glowBase.getBlue(), 0)
                ));
                g.fill(shape);
            }
            case RPG -> {
                // Dark recessed inner vignette + warm metallic bevel
                g.setPaint(new GradientPaint(
                        (float) boxX, (float) boxY, new Color(255, 236, 179, 28),
                        (float) boxX, (float) (boxY + Math.min(14.0, boxH * 0.4)), new Color(0, 0, 0, 0)
                ));
                g.fill(shape);
                g.setColor(new Color(0, 0, 0, 115));
                g.setStroke(new BasicStroke(1.2f));
                g.draw(new RoundRectangle2D.Double(
                        boxX + 2.2, boxY + 2.2, Math.max(1.0, boxW - 4.4), Math.max(1.0, boxH - 4.4),
                        Math.max(0.0, (r - 1.5) * 2.0), Math.max(0.0, (r - 1.5) * 2.0)));
            }
            default -> {}
        }
        g.setClip(null);

        // 5. Border stroke
        if (border != null && borderWidth > 0 && border.alpha() > 0) {
            float half = borderWidth / 2.0f;
            if (effStyle == UiStyle.RPG) {
                // Outer dark contour + metallic gold/border bevel
                g.setColor(new Color(15, 10, 6, 220));
                g.setStroke(new BasicStroke(borderWidth + 1.2f));
                g.draw(new RoundRectangle2D.Double(
                        boxX + half, boxY + half,
                        Math.max(1.0, boxW - borderWidth), Math.max(1.0, boxH - borderWidth),
                        r * 2.0, r * 2.0));
                Color hi = shiftBrightness(border, 1.25f).toAwt();
                Color lo = shiftBrightness(border, 0.72f).toAwt();
                g.setPaint(new GradientPaint((float) boxX, (float) boxY, hi,
                        (float) (boxX + boxW), (float) (boxY + boxH), lo));
                g.setStroke(new BasicStroke(Math.max(1.1f, borderWidth)));
                g.draw(new RoundRectangle2D.Double(
                        boxX + half, boxY + half,
                        Math.max(1.0, boxW - borderWidth), Math.max(1.0, boxH - borderWidth),
                        r * 2.0, r * 2.0));
                // Ornate 4-corner diamond studs on RPG cards >= 20px
                if (boxW >= 24 && boxH >= 20) {
                    paintCornerStud(g, boxX + 3.2, boxY + 3.2, hi);
                    paintCornerStud(g, boxX + boxW - 3.2, boxY + 3.2, hi);
                    paintCornerStud(g, boxX + 3.2, boxY + boxH - 3.2, hi);
                    paintCornerStud(g, boxX + boxW - 3.2, boxY + boxH - 3.2, hi);
                }
            } else {
                g.setColor(border.toAwt());
                g.setStroke(new BasicStroke(borderWidth));
                g.draw(new RoundRectangle2D.Double(
                        boxX + half, boxY + half,
                        Math.max(1.0, boxW - borderWidth), Math.max(1.0, boxH - borderWidth),
                        r * 2.0, r * 2.0));
            }
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    private static void paintCornerStud(Graphics2D g, double cx, double cy, Color c) {
        Path2D diamond = new Path2D.Double();
        diamond.moveTo(cx, cy - 1.6);
        diamond.lineTo(cx + 1.6, cy);
        diamond.lineTo(cx, cy + 1.6);
        diamond.lineTo(cx - 1.6, cy);
        diamond.closePath();
        g.setColor(c);
        g.fill(diamond);
    }

    private static void paintPixelBox(
            Graphics2D g, int w, int h, UiColor fill, UiColor gradEnd, UiColor border, boolean shadow
    ) {
        int pad = (shadow && w > 8 && h > 8) ? 2 : 0;
        int bw = Math.max(4, w - pad);
        int bh = Math.max(4, h - pad);
        int notch = Math.min(2, Math.min(bw, bh) / 4);

        if (pad > 0) {
            g.setColor(new Color(0, 0, 0, 110));
            g.fillRect(pad + notch, pad, bw - notch * 2, bh);
            g.fillRect(pad, pad + notch, bw, bh - notch * 2);
        }

        // Stepped notched rectangle fill
        if (gradEnd != null) {
            g.setPaint(new GradientPaint(0, 0, fill.toAwt(), 0, bh, gradEnd.toAwt()));
        } else {
            g.setColor(fill.toAwt());
        }
        g.fillRect(notch, 0, bw - notch * 2, bh);
        g.fillRect(0, notch, bw, bh - notch * 2);

        // Classic 2-tone Minecraft pixel bevel (light top/left, dark bottom/right)
        g.setColor(new Color(255, 255, 255, 48));
        g.fillRect(notch, 1, bw - notch * 2, 1);
        g.fillRect(1, notch, 1, bh - notch * 2);
        g.setColor(new Color(0, 0, 0, 95));
        g.fillRect(notch, bh - 2, bw - notch * 2, 1);
        g.fillRect(bw - 2, notch, 1, bh - notch * 2);

        if (border != null && border.alpha() > 0) {
            g.setColor(border.toAwt());
            g.fillRect(notch, 0, bw - notch * 2, 1);
            g.fillRect(notch, bh - 1, bw - notch * 2, 1);
            g.fillRect(0, notch, 1, bh - notch * 2);
            g.fillRect(bw - 1, notch, 1, bh - notch * 2);
            if (notch > 1) {
                g.fillRect(1, 1, 1, 1);
                g.fillRect(bw - 2, 1, 1, 1);
                g.fillRect(1, bh - 2, 1, 1);
                g.fillRect(bw - 2, bh - 2, 1, 1);
            }
        }
    }

    /**
     * Draws a 9-slice scalable PNG preserving crisp unstretched corners ({@code slice x slice})
     * and single-axis edge scaling for any target panel size.
     */
    public static void drawNineSlice(Graphics2D g, BufferedImage src, int dstW, int dstH, int slice) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        int s = Math.max(1, Math.min(slice, Math.min(Math.min(sw, sh) / 2, Math.min(dstW, dstH) / 2)));

        int[] sx = { 0, s, sw - s, sw };
        int[] sy = { 0, s, sh - s, sh };
        int[] dx = { 0, s, dstW - s, dstW };
        int[] dy = { 0, s, dstH - s, dstH };

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                if (dx[col + 1] > dx[col] && dy[row + 1] > dy[row]
                        && sx[col + 1] > sx[col] && sy[row + 1] > sy[row]) {
                    g.drawImage(src,
                            dx[col], dy[row], dx[col + 1], dy[row + 1],
                            sx[col], sy[row], sx[col + 1], sy[row + 1],
                            null);
                }
            }
        }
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

    private static Graphics2D prepareGraphics(BufferedImage img, boolean antiAlias) {
        Graphics2D g = img.createGraphics();
        g.setComposite(AlphaComposite.SrcOver);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                antiAlias ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                antiAlias ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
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
        return computeAdvance(img, img.getHeight());
    }

    /**
     * Computes exact Minecraft horizontal advance in GUI pixels for a HiDPI-scaled bitmap glyph
     * rendered at {@code displayHeight} GUI pixels.
     */
    public static int computeAdvance(BufferedImage img, int displayHeight) {
        int actual = FontAtlasBuilder.scanActualGlyphWidth(img, 0, 0, img.getWidth(), img.getHeight());
        double scale = img.getHeight() > 0 ? (double) displayHeight / img.getHeight() : 1.0;
        return (int) (0.5 + actual * scale) + 1;
    }
}
