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
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * Pure HiDPI (2x supersampled) Liquid Glass graphics engine for atUI.
 * Renders frosted translucent cards with subtle tactile micro-grain, curved Fresnel top-rim
 * specular refraction, soft multi-layer ambient elevation shadows, animated diagonal hover
 * shimmer ribbons, layered glossy/trailing progress bars, 9-slice images, and HiDPI cursors.
 */
public final class AssetBaker {

    /** 2x internal supersampling for razor-sharp curves, borders, and highlights on HD/2K/4K displays. */
    public static final int HIDPI_SCALE = 2;

    /** Number of animated diagonal light-sweep shimmer frames baked for hovered Liquid Glass buttons. */
    public static final int SHIMMER_FRAMES = 6;

    private final Logger logger;
    private final Path imagesDir;

    public AssetBaker(Logger logger, Path imagesDir) {
        this.logger = logger;
        this.imagesDir = imagesDir;
    }

    public BufferedImage bakePanel(UiElement.PanelElement panel) {
        return bakeLiquidGlassBox(
                panel.width(),
                panel.height(),
                panel.fillColor(),
                panel.gradientEndColor(),
                panel.borderColor(),
                panel.borderWidth(),
                panel.cornerRadius(),
                panel.shadow(),
                false,
                -1.0
        );
    }

    public BufferedImage bakeButton(UiElement.ButtonElement button, boolean hovered) {
        return bakeButton(button, hovered, hovered ? 2 : -1, SHIMMER_FRAMES);
    }

    /**
     * Bakes a Liquid Glass button with optional animated diagonal shimmer ribbon
     * ({@code shimmerFrame} in {@code 0 .. shimmerTotal - 1} when {@code hovered == true}).
     */
    public BufferedImage bakeButton(UiElement.ButtonElement button, boolean hovered, int shimmerFrame, int shimmerTotal) {
        UiColor fill = hovered ? button.hoverFillColor() : button.fillColor();
        UiColor border = hovered ? button.hoverBorderColor() : button.borderColor();
        UiColor gradientEnd = shiftBrightness(fill, hovered ? 0.90f : 0.78f);
        double shimmerPos = (hovered && shimmerFrame >= 0 && shimmerTotal > 0)
                ? (shimmerFrame + 0.5) / shimmerTotal
                : -1.0;
        return bakeLiquidGlassBox(
                button.width(),
                button.height(),
                fill,
                gradientEnd,
                border,
                button.borderWidth(),
                button.cornerRadius(),
                hovered,
                hovered,
                shimmerPos
        );
    }

    public BufferedImage bakeTooltipPill(int width, int height) {
        return bakeLiquidGlassBox(
                width,
                height,
                new UiColor(0xEE081020),
                new UiColor(0xF512203A),
                new UiColor(0xFF7DD3FC),
                1,
                5,
                true,
                true,
                -1.0
        );
    }

    /**
     * Bakes the recessed Liquid Glass track layer for a layered trailing progress bar.
     */
    public BufferedImage bakeProgressTrack(UiElement.ProgressBarElement bar) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
        RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.25, h - 0.25, r * 2.0, r * 2.0);

        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);
        g.setClip(outer);
        // Recessed glass top inner shadow + subtle bottom rim bounce light
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 82), 0, Math.max(2f, h * 0.5f), new Color(0, 0, 0, 0)));
        g.fillRect(0, 0, w, Math.max(2, h / 2 + 1));
        g.setColor(new Color(255, 255, 255, 32));
        g.draw(new Line2D.Double(r * 0.5, h - 0.6, w - r * 0.5, h - 0.6));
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

    /**
     * Bakes the transparent-background luminous pearlescent trailing damage bar layer
     * drawn between the recessed glass track and the foreground fill.
     */
    public BufferedImage bakeProgressTrailStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        if (step > 0 && totalSteps > 0) {
            double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
            RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.25, h - 0.25, r * 2.0, r * 2.0);
            double ratio = Math.min(1.0, (double) step / totalSteps);
            double fillW = Math.max(1.5, (w - 2.0) * ratio);
            RoundRectangle2D trailShape = new RoundRectangle2D.Double(
                    1.0, 1.0, fillW, Math.max(1.0, h - 2.0), r * 1.4, r * 1.4);

            g.setClip(outer);
            g.setPaint(new GradientPaint(
                    1f, 1f, new Color(255, 251, 235, 225),
                    1f, Math.max(2f, h - 1f), new Color(253, 224, 71, 210)
            ));
            g.fill(trailShape);
            g.setClip(null);
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Bakes the foreground glossy fill + specular highlight + RPG segments + Fresnel border rim
     * (transparent track so the trailing damage layer glows through cleanly when shrinking).
     */
    public BufferedImage bakeProgressFillStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        paintProgressFillOverlay(g, bar, step, totalSteps);
        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Bakes a single combined Liquid Glass progress bar frame (track + glossy fill + segments + border).
     */
    public BufferedImage bakeProgressBarStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
        RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.25, h - 0.25, r * 2.0, r * 2.0);
        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);
        g.setClip(outer);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 75), 0, Math.max(2f, h * 0.48f), new Color(0, 0, 0, 0)));
        g.fillRect(0, 0, w, Math.max(2, h / 2));
        g.setClip(null);

        paintProgressFillOverlay(g, bar, step, totalSteps);

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    private static void paintProgressFillOverlay(Graphics2D g, UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
        RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.25, h - 0.25, r * 2.0, r * 2.0);

        g.setClip(outer);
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

            // Liquid Glass glossy specular upper reflection
            g.setClip(fillShape);
            g.setPaint(new GradientPaint(
                    0f, 1f, new Color(255, 255, 255, 115),
                    0f, (float) Math.max(2.0, 1.0 + (h - 2.0) * 0.55), new Color(255, 255, 255, 0)
            ));
            g.fillRect(1, 1, (int) Math.ceil(fillW), Math.max(1, (h - 2) / 2 + 1));

            // Luminous glass leading tip highlight
            if (ratio < 0.99 && fillW >= 3.0) {
                g.setColor(new Color(255, 255, 255, 165));
                g.fillRect((int) Math.round(fillW) - 1, 1, 2, Math.max(1, h - 2));
            }
            g.setClip(outer);
        }

        // Optional RPG segment dividers
        if (bar.segments() > 1 && w >= bar.segments() * 3) {
            g.setColor(new Color(0, 0, 0, 118));
            g.setStroke(new BasicStroke(0.75f));
            double segW = (w - 2.0) / bar.segments();
            for (int i = 1; i < bar.segments(); i++) {
                double sx = 1.0 + i * segW;
                g.draw(new Line2D.Double(sx, 1.0, sx, h - 1.0));
            }
        }
        g.setClip(null);

        if (bar.borderColor() != null && bar.borderColor().alpha() > 0) {
            Color bdTop = shiftBrightness(bar.borderColor(), 1.2f).toAwt();
            Color bdBot = shiftBrightness(bar.borderColor(), 0.75f).toAwt();
            g.setPaint(new GradientPaint(0, 0, bdTop, 0, h, bdBot));
            g.setStroke(new BasicStroke(0.85f));
            g.draw(new RoundRectangle2D.Double(0.45, 0.45, w - 0.9, h - 0.9, r * 2.0, r * 2.0));
        }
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
        g.setColor(new Color(4, 8, 18, 148));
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

        if (hoveringButton) {
            g.setColor(new Color(125, 211, 252, 85));
            g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolygon(arrow);
        }
        g.translate(0.9, 1.0);
        g.setColor(new Color(2, 6, 23, 115));
        g.fillPolygon(arrow);
        g.translate(-0.9, -1.0);

        g.setPaint(hoveringButton
                ? new GradientPaint(1, 1, new Color(224, 242, 254), 10, 12, new Color(56, 189, 248))
                : new GradientPaint(1, 1, new Color(255, 255, 255), 10, 12, new Color(226, 232, 240)));
        g.fillPolygon(arrow);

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

    /**
     * Core Liquid Glass surface renderer (HiDPI 2x).
     * Combines 5-layer soft ambient shadow, frosted micro-grain texture, curved upper-left
     * specular light sweep, Fresnel top-edge refraction highlight, optional diagonal shimmer
     * ribbon, and gradient luminous glass border.
     */
    public static BufferedImage bakeLiquidGlassBox(
            int w,
            int h,
            UiColor fill,
            UiColor gradientEnd,
            UiColor border,
            int borderWidth,
            int radius,
            boolean shadow,
            boolean emphasizeHover,
            double shimmerProgress
    ) {
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double pad = (shadow && w > 10 && h > 10) ? 2.5 : 0.0;
        double boxW = Math.max(2.0, w - pad);
        double boxH = Math.max(2.0, h - pad);
        double r = Math.min(radius, Math.min(boxW, boxH) / 2.0);

        // 1. Multi-layer soft ambient elevation shadow (floating visionOS/macOS glass depth)
        if (pad > 0) {
            int[] alphas = { 12, 18, 24, 30, 36 };
            double[] offsets = { 2.5, 2.0, 1.5, 1.0, 0.5 };
            for (int i = 0; i < alphas.length; i++) {
                g.setColor(new Color(2, 6, 23, alphas[i]));
                g.fill(new RoundRectangle2D.Double(
                        offsets[i] * 0.75, offsets[i],
                        boxW - 0.25, boxH - 0.25, r * 2.0, r * 2.0));
            }
        }

        // Subtle luminous outer bloom when hovering glass button
        if (emphasizeHover && border != null && w > 12 && h > 10) {
            Color halo = border.toAwt();
            g.setColor(new Color(halo.getRed(), halo.getGreen(), halo.getBlue(), 44));
            g.setStroke(new BasicStroke(2.2f));
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, boxW - 1.0, boxH - 1.0, r * 2.0, r * 2.0));
        }

        // 2. Translucent tinted glass body gradient
        RoundRectangle2D shape = new RoundRectangle2D.Double(0, 0, boxW - 0.25, boxH - 0.25, r * 2.0, r * 2.0);
        if (gradientEnd != null) {
            g.setPaint(new GradientPaint(0, 0, fill.toAwt(), 0, (float) boxH, gradientEnd.toAwt()));
        } else {
            g.setColor(fill.toAwt());
        }
        g.fill(shape);

        // 3. Clipped Liquid Glass surface optics (sheen, frosted micro-grain, hover shimmer, inner rim)
        g.setClip(shape);

        // Diagonal upper-left frosted specular wash
        g.setPaint(new GradientPaint(
                0f, 0f, new Color(255, 255, 255, emphasizeHover ? 74 : 50),
                (float) (boxW * 0.42), (float) (boxH * 0.68), new Color(255, 255, 255, 0)
        ));
        g.fill(shape);

        // Soft bottom internal bounce reflection
        if (boxH >= 14) {
            g.setPaint(new GradientPaint(
                    0f, (float) (boxH * 0.74), new Color(255, 255, 255, 0),
                    0f, (float) boxH, new Color(200, 232, 255, emphasizeHover ? 34 : 20)
            ));
            g.fill(shape);
        }

        // Subtle deterministic frosted-glass micro-grain (tactile frosted acrylic feel)
        if (boxW >= 18 && boxH >= 14) {
            paintFrostedGrain(g, (int) Math.floor(boxW), (int) Math.floor(boxH));
        }

        // Animated diagonal hover shimmer ribbon gliding smoothly across the button
        if (shimmerProgress >= 0.0) {
            double sweepCenter = -boxW * 0.35 + shimmerProgress * (boxW * 1.7);
            double bandW = Math.max(14.0, boxW * 0.26);
            Polygon band = new Polygon(
                    new int[]{
                            (int) Math.round(sweepCenter - bandW * 0.5),
                            (int) Math.round(sweepCenter + bandW * 0.5),
                            (int) Math.round(sweepCenter + bandW * 0.5 - boxH * 0.55),
                            (int) Math.round(sweepCenter - bandW * 0.5 - boxH * 0.55)
                    },
                    new int[]{ 0, 0, (int) Math.ceil(boxH), (int) Math.ceil(boxH) },
                    4
            );
            g.setPaint(new GradientPaint(
                    (float) (sweepCenter - bandW * 0.5), 0f, new Color(255, 255, 255, 0),
                    (float) sweepCenter, (float) (boxH * 0.5), new Color(224, 247, 255, 88),
                    true
            ));
            g.fillPolygon(band);
        }

        // Pearlescent Fresnel top-edge refraction highlight
        if (boxH >= 6) {
            g.setPaint(new GradientPaint(
                    0f, 0.8f, new Color(255, 255, 255, 36),
                    (float) (boxW * 0.5), 0.8f, new Color(255, 255, 255, emphasizeHover ? 175 : 142),
                    true
            ));
            g.setStroke(new BasicStroke(1.0f));
            g.draw(new Line2D.Double(Math.max(1.0, r * 0.35), 0.95, boxW - Math.max(1.0, r * 0.35), 0.95));
        }

        // Delicate recessed dark inner rim for crystal clarity over bright terrain/sky
        if (boxW >= 12 && boxH >= 10) {
            g.setColor(new Color(0, 0, 0, 44));
            g.setStroke(new BasicStroke(0.75f));
            g.draw(new RoundRectangle2D.Double(
                    1.3, 1.3, Math.max(1.0, boxW - 2.6), Math.max(1.0, boxH - 2.6),
                    Math.max(0.0, (r - 1.0) * 2.0), Math.max(0.0, (r - 1.0) * 2.0)));
        }

        g.setClip(null);

        // 4. Gradient refractive Liquid Glass outer border (bright specular top -> subtle grounded base)
        if (border != null && borderWidth > 0 && border.alpha() > 0) {
            float half = borderWidth / 2.0f;
            Color topCol = mixWithWhite(border.toAwt(), emphasizeHover ? 0.52f : 0.38f);
            Color botCol = shiftBrightness(border, 0.72f).toAwt();
            g.setPaint(new GradientPaint(0, 0, topCol, 0, (float) boxH, botCol));
            g.setStroke(new BasicStroke(Math.max(0.9f, borderWidth)));
            g.draw(new RoundRectangle2D.Double(
                    half, half,
                    Math.max(1.0, boxW - borderWidth), Math.max(1.0, boxH - borderWidth),
                    r * 2.0, r * 2.0));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Paints a subtle deterministic frosted-glass micro-grain (sparse translucent speckles)
     * so large glass panels look rich and tactile rather than flat plastic.
     */
    private static void paintFrostedGrain(Graphics2D g, int w, int h) {
        int seed = (w * 73856093) ^ (h * 19349663) ^ 0x5F3759DF;
        Color lightSpeck = new Color(255, 255, 255, 11);
        Color darkSpeck = new Color(0, 0, 0, 9);
        int step = 3;
        for (int y = 2; y < h - 2; y += step) {
            for (int x = 2; x < w - 2; x += step) {
                seed = seed * 1664525 + 1013904223;
                int bucket = (seed >>> 28) & 0xF;
                if (bucket == 0 || bucket == 1) {
                    g.setColor(lightSpeck);
                    g.fillRect(x, y, 1, 1);
                } else if (bucket == 2) {
                    g.setColor(darkSpeck);
                    g.fillRect(x, y, 1, 1);
                }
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
    public static void ensureRightEdgeAnchor(BufferedImage img) {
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

    private static Color mixWithWhite(Color c, float amount) {
        int r = Math.min(255, Math.round(c.getRed() + (255 - c.getRed()) * amount));
        int g = Math.min(255, Math.round(c.getGreen() + (255 - c.getGreen()) * amount));
        int b = Math.min(255, Math.round(c.getBlue() + (255 - c.getBlue()) * amount));
        return new Color(r, g, b, c.getAlpha());
    }

    private static UiColor shiftBrightness(UiColor c, float factor) {
        int r = Math.min(255, Math.max(0, Math.round(c.red() * factor)));
        int g = Math.min(255, Math.max(0, Math.round(c.green() * factor)));
        int b = Math.min(255, Math.max(0, Math.round(c.blue() * factor)));
        return new UiColor((c.alpha() << 24) | (r << 16) | (g << 8) | b);
    }

    public static int computeAdvance(BufferedImage img) {
        return computeAdvance(img, img.getHeight());
    }

    public static int computeAdvance(BufferedImage img, int displayHeight) {
        int actual = FontAtlasBuilder.scanActualGlyphWidth(img, 0, 0, img.getWidth(), img.getHeight());
        double scale = img.getHeight() > 0 ? (double) displayHeight / img.getHeight() : 1.0;
        return (int) (0.5 + actual * scale) + 1;
    }
}
