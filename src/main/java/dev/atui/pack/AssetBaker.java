package dev.atui.pack;

import dev.atui.model.UiColor;
import dev.atui.model.UiElement;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.Polygon;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * Pure HiDPI (2x supersampled) True iOS 26 Liquid Glass Optical Engine for atUI v3.0.
 * <p>
 * Eliminates the flat "glossy plastic" look by modeling real glass refraction physics:
 * <ul>
 *   <li>Apple continuous G2 Squircle corners &amp; full pill capsules ({@link #createSquircleShape}).</li>
 *   <li>True Fresnel optical density: clearer interior center with denser frosted luminous edge thickness.</li>
 *   <li>Directional specular rim light (bright crystal top-left, transparent fading sides, caustic lower-right bounce)
 *       instead of a uniform plastic 4-sided stroke.</li>
 *   <li>Subtle prismatic chromatic dispersion along curved specular corners (ice-blue &amp; soft-lavender micro-fringes).</li>
 *   <li>Automatic light/clear vs. dark/obsidian crystal optical calibration based on fill luminance.</li>
 * </ul>
 */
public final class AssetBaker {

    /** 2x internal supersampling for silky-smooth curves, squircles, and specular rims on HD/2K/4K displays. */
    public static final int HIDPI_SCALE = 2;

    /** Number of animated diagonal refraction shimmer frames baked for hovered Liquid Glass buttons. */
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
                -1.0,
                false
        );
    }

    public BufferedImage bakeButton(UiElement.ButtonElement button, boolean hovered) {
        return bakeButton(button, hovered, hovered ? 2 : -1, SHIMMER_FRAMES);
    }

    public BufferedImage bakeButton(UiElement.ButtonElement button, boolean hovered, int shimmerFrame, int shimmerTotal) {
        UiColor fill = hovered ? button.hoverFillColor() : button.fillColor();
        UiColor border = hovered ? button.hoverBorderColor() : button.borderColor();
        boolean light = isLightColor(fill);
        UiColor gradientEnd = light
                ? shiftAlphaAndTone(fill, 0.96f, 0.97f)
                : shiftBrightness(fill, hovered ? 0.94f : 0.86f);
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
                shimmerPos,
                false
        );
    }

    /**
     * Bakes a 140ms tactile Glass Press Bloom frame for responsive iOS-like physical click feedback.
     */
    public BufferedImage bakeButtonClick(UiElement.ButtonElement button) {
        UiColor base = button.hoverFillColor();
        UiColor fill = isLightColor(base)
                ? new UiColor((Math.min(240, base.alpha() + 36) << 24) | 0xFFFFFF)
                : shiftBrightness(base, 1.24f);
        UiColor border = new UiColor(0xFFFFFFFF);
        return bakeLiquidGlassBox(
                button.width(),
                button.height(),
                fill,
                base,
                border,
                Math.max(1, button.borderWidth()),
                button.cornerRadius(),
                true,
                true,
                0.5,
                true
        );
    }

    /**
     * Bakes an iOS 26 Clear Light Liquid Glass floating capsule tooltip pill.
     */
    public BufferedImage bakeTooltipPill(int width, int height) {
        return bakeLiquidGlassBox(
                width,
                height,
                new UiColor(0xCCF6FAFF),
                new UiColor(0xBCE8F1FC),
                new UiColor(0xFFFFFFFF),
                1,
                Math.max(5, height / 2),
                true,
                true,
                -1.0,
                false
        );
    }

    /**
     * Bakes an Apple Fitness / iOS 26 Liquid Glass circular ring gauge ({@link UiElement.RadialGaugeElement})
     * with adaptive clear-frosted or dark-crystal inner disc, recessed track, luminous gradient arc,
     * subtle arc specular ridge, and a floating glass pearl at the leading endpoint.
     */
    public BufferedImage bakeRadialGaugeStep(UiElement.RadialGaugeElement gauge, int step, int totalSteps) {
        int s = gauge.size();
        int px = s * HIDPI_SCALE;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double pad = 2.0;
        double outerDia = Math.max(8.0, s - pad * 2.0);
        double cx = s / 2.0;
        double cy = s / 2.0;
        double thick = Math.min(gauge.thickness(), outerDia * 0.28);
        boolean lightTheme = isLightColor(gauge.trackColor());

        // 1. Optional True Fresnel Liquid Glass circular core disc
        if (gauge.glassCenter()) {
            double discR = outerDia / 2.0;
            Ellipse2D disc = new Ellipse2D.Double(cx - discR, cy - discR, outerDia, outerDia);

            if (lightTheme) {
                // Clear iOS Light crystal disc: clearer center, luminous frosted edge
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx, cy),
                        (float) discR,
                        new float[]{ 0.0f, 0.72f, 1.0f },
                        new Color[]{
                                new Color(255, 255, 255, 118),
                                new Color(244, 249, 255, 152),
                                new Color(255, 255, 255, 215)
                        }
                ));
                g.fill(disc);
                g.setClip(disc);
                // Top-left lens gleam
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx - discR * 0.38, cy - discR * 0.45),
                        (float) (outerDia * 0.72),
                        new float[]{ 0f, 1f },
                        new Color[]{ new Color(255, 255, 255, 145), new Color(255, 255, 255, 0) }
                ));
                g.fill(disc);
                g.setClip(null);
                // Directional crystal rim
                g.setPaint(new LinearGradientPaint(
                        new Point2D.Double(cx - discR, cy - discR),
                        new Point2D.Double(cx + discR, cy + discR),
                        new float[]{ 0.0f, 0.50f, 1.0f },
                        new Color[]{
                                new Color(255, 255, 255, 230),
                                new Color(148, 163, 184, 52),
                                new Color(255, 255, 255, 150)
                        }
                ));
                g.setStroke(new BasicStroke(0.85f));
                g.draw(disc);
            } else {
                // Dark smoked crystal disc (for dark / boss / obsidian themes)
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx, cy),
                        (float) discR,
                        new float[]{ 0.0f, 0.74f, 1.0f },
                        new Color[]{
                                new Color(14, 18, 28, 128),
                                new Color(20, 26, 40, 158),
                                new Color(255, 255, 255, 72)
                        }
                ));
                g.fill(disc);
                g.setClip(disc);
                g.setPaint(new RadialGradientPaint(
                        new Point2D.Double(cx - discR * 0.35, cy - discR * 0.45),
                        (float) (outerDia * 0.75),
                        new float[]{ 0f, 1f },
                        new Color[]{ new Color(255, 255, 255, 68), new Color(255, 255, 255, 0) }
                ));
                g.fill(disc);
                g.setClip(null);
                g.setPaint(new LinearGradientPaint(
                        new Point2D.Double(cx - discR, cy - discR),
                        new Point2D.Double(cx + discR, cy + discR),
                        new float[]{ 0.0f, 0.50f, 1.0f },
                        new Color[]{
                                new Color(255, 255, 255, 175),
                                new Color(255, 255, 255, 22),
                                new Color(255, 255, 255, 85)
                        }
                ));
                g.setStroke(new BasicStroke(0.75f));
                g.draw(disc);
            }
        }

        // 2. Recessed frosted ring track
        double ringDia = Math.max(4.0, outerDia - thick - 1.4);
        double rx = cx - ringDia / 2.0;
        double ry = cy - ringDia / 2.0;
        Color track = gauge.trackColor().toAwt();
        g.setColor(lightTheme
                ? new Color(15, 23, 42, Math.min(72, Math.max(36, track.getAlpha() / 3)))
                : track);
        g.setStroke(new BasicStroke((float) thick, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Ellipse2D.Double(rx, ry, ringDia, ringDia));

        // 3. Vibrant iOS Fitness gradient progress arc (starts at 12 o'clock = 90°, sweeps clockwise)
        if (step > 0 && totalSteps > 0) {
            double ratio = Math.min(1.0, (double) step / totalSteps);
            double extent = -360.0 * ratio;
            Arc2D arc = new Arc2D.Double(rx, ry, ringDia, ringDia, 90.0, extent, Arc2D.OPEN);

            Color c1 = gauge.fillColor().toAwt();
            Color c2 = gauge.fillEndColor() != null ? gauge.fillEndColor().toAwt() : mixWithWhite(c1, 0.22f);

            // Soft luminous ambient bloom behind active arc
            g.setColor(new Color(c1.getRed(), c1.getGreen(), c1.getBlue(), lightTheme ? 42 : 56));
            g.setStroke(new BasicStroke((float) (thick + 2.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arc);

            // Crisp gradient arc
            g.setPaint(new GradientPaint((float) rx, (float) ry, c1, (float) (rx + ringDia), (float) (ry + ringDia), c2));
            g.setStroke(new BasicStroke((float) thick, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arc);

            // Delicate liquid glass specular ridge along the arc
            g.setColor(new Color(255, 255, 255, 115));
            g.setStroke(new BasicStroke((float) Math.max(0.65, thick * 0.24), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arc);

            // Crystal glass pearl at the leading endpoint
            double rad = Math.toRadians(90.0 + extent);
            double tipX = cx + Math.cos(rad) * (ringDia / 2.0);
            double tipY = cy - Math.sin(rad) * (ringDia / 2.0);
            double orbR = Math.max(1.2, thick * 0.40);
            g.setColor(new Color(255, 255, 255, 242));
            g.fill(new Ellipse2D.Double(tipX - orbR, tipY - orbR, orbR * 2.0, orbR * 2.0));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Bakes a floating iOS 26 Clear Liquid Glass page-indicator capsule ({@code ● ○ ○}).
     */
    public BufferedImage bakeScrollIndicator(int activeIndex, int totalPages) {
        int pages = Math.max(2, Math.min(8, totalPages));
        int w = 14 + pages * 9;
        int h = 10;
        BufferedImage img = bakeLiquidGlassBox(
                w, h,
                new UiColor(0x9EF4F8FF),
                new UiColor(0x88E4EEFC),
                new UiColor(0xFFFFFFFF),
                1, 5, false, false, -1.0, false
        );
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double startX = (w - (pages - 1) * 9.0) / 2.0;
        double cy = h / 2.0;
        for (int i = 0; i < pages; i++) {
            double cx = startX + i * 9.0;
            if (i == activeIndex) {
                g.setColor(new Color(0, 122, 255, 65));
                g.fill(new Ellipse2D.Double(cx - 3.2, cy - 3.2, 6.4, 6.4));
                g.setColor(new Color(0, 122, 255, 245));
                g.fill(new Ellipse2D.Double(cx - 2.0, cy - 2.0, 4.0, 4.0));
            } else {
                g.setColor(new Color(15, 23, 42, 96));
                g.fill(new Ellipse2D.Double(cx - 1.35, cy - 1.35, 2.7, 2.7));
            }
        }
        g.dispose();
        return img;
    }

    /**
     * Bakes the recessed iOS 26 Liquid Glass capsule track for a layered trailing progress bar.
     */
    public BufferedImage bakeProgressTrack(UiElement.ProgressBarElement bar) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
        Shape outer = createSquircleShape(0, 0, w - 0.25, h - 0.25, r);
        boolean light = isLightColor(bar.backgroundColor());

        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);
        g.setClip(outer);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, light ? 36 : 72),
                0, Math.max(2f, h * 0.55f), new Color(0, 0, 0, 0)));
        g.fillRect(0, 0, w, Math.max(2, h / 2 + 1));
        g.setColor(new Color(255, 255, 255, light ? 115 : 44));
        g.draw(new Line2D.Double(r * 0.5, h - 0.55, w - r * 0.5, h - 0.55));
        g.setClip(null);

        // Directional crystal hairline instead of heavy opaque border
        g.setPaint(new LinearGradientPaint(
                new Point2D.Double(0, 0),
                new Point2D.Double(w, h),
                new float[]{ 0.0f, 0.5f, 1.0f },
                new Color[]{
                        new Color(255, 255, 255, light ? 170 : 120),
                        new Color(148, 163, 184, light ? 42 : 28),
                        new Color(255, 255, 255, light ? 130 : 85)
                }
        ));
        g.setStroke(new BasicStroke(0.65f));
        g.draw(createSquircleShape(0.35, 0.35, w - 0.7, h - 0.7, Math.max(0.0, r - 0.35)));

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Bakes the luminous pearlescent trailing damage bar layer.
     */
    public BufferedImage bakeProgressTrailStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        if (step > 0 && totalSteps > 0) {
            double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
            Shape outer = createSquircleShape(0, 0, w - 0.25, h - 0.25, r);
            double ratio = Math.min(1.0, (double) step / totalSteps);
            double fillW = Math.max(1.5, (w - 2.0) * ratio);
            Shape trailShape = createSquircleShape(
                    1.0, 1.0, fillW, Math.max(1.0, h - 2.0), Math.max(0.0, r - 1.0));

            g.setClip(outer);
            g.setPaint(new GradientPaint(
                    1f, 1f, new Color(255, 245, 200, 232),
                    1f, Math.max(2f, h - 1f), new Color(251, 191, 36, 212)
            ));
            g.fill(trailShape);
            g.setClip(null);
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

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

    public BufferedImage bakeProgressBarStep(UiElement.ProgressBarElement bar, int step, int totalSteps) {
        int w = bar.width();
        int h = bar.height();
        BufferedImage img = new BufferedImage(w * HIDPI_SCALE, h * HIDPI_SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double r = Math.min(bar.cornerRadius(), Math.min(w, h) / 2.0);
        Shape outer = createSquircleShape(0, 0, w - 0.25, h - 0.25, r);
        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);
        g.setClip(outer);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 42), 0, Math.max(2f, h * 0.5f), new Color(0, 0, 0, 0)));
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
        Shape outer = createSquircleShape(0, 0, w - 0.25, h - 0.25, r);

        g.setClip(outer);
        if (step > 0 && totalSteps > 0) {
            double ratio = Math.min(1.0, (double) step / totalSteps);
            double fillW = Math.max(1.5, (w - 2.0) * ratio);
            Shape fillShape = createSquircleShape(
                    1.0, 1.0, fillW, Math.max(1.0, h - 2.0), Math.max(0.0, r - 1.0));

            if (bar.fillEndColor() != null) {
                g.setPaint(new GradientPaint(1f, 0f, bar.fillColor().toAwt(),
                        (float) Math.max(2.0, 1.0 + fillW), 0f, bar.fillEndColor().toAwt()));
            } else {
                g.setColor(bar.fillColor().toAwt());
            }
            g.fill(fillShape);

            // Liquid crystal inner specular sheen
            g.setClip(fillShape);
            g.setPaint(new GradientPaint(
                    0f, 1f, new Color(255, 255, 255, 132),
                    0f, (float) Math.max(2.0, 1.0 + (h - 2.0) * 0.50), new Color(255, 255, 255, 0)
            ));
            g.fillRect(1, 1, (int) Math.ceil(fillW), Math.max(1, (h - 2) / 2 + 1));

            // Luminous crystal tip highlight
            if (ratio < 0.99 && fillW >= 3.0) {
                g.setColor(new Color(255, 255, 255, 200));
                g.fillRect((int) Math.round(fillW) - 1, 1, 2, Math.max(1, h - 2));
            }
            g.setClip(outer);
        }

        if (bar.segments() > 1 && w >= bar.segments() * 3) {
            boolean lightTrack = isLightColor(bar.backgroundColor());
            g.setColor(lightTrack ? new Color(255, 255, 255, 130) : new Color(5, 10, 20, 115));
            g.setStroke(new BasicStroke(0.70f));
            double segW = (w - 2.0) / bar.segments();
            for (int i = 1; i < bar.segments(); i++) {
                double sx = 1.0 + i * segW;
                g.draw(new Line2D.Double(sx, 1.0, sx, h - 1.0));
            }
        }
        g.setClip(null);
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
                double r = Math.min(elem.cornerRadius(), Math.min(w, h) / 2.0);
                g.setClip(createSquircleShape(0, 0, w, h, r));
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

    /**
     * Bakes a delicate iOS-style ambient dimming veil (much lighter than dark opaque scrims)
     * so the vibrant Minecraft world remains visible behind Clear Liquid Glass sheets.
     */
    public BufferedImage bakeDimBackdrop(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(width / 2.0, height / 2.0),
                (float) Math.hypot(width / 2.0, height / 2.0),
                new float[]{ 0.0f, 1.0f },
                new Color[]{ new Color(10, 16, 28, 34), new Color(6, 11, 22, 82) }
        ));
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
            g.setColor(new Color(0, 122, 255, 88));
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolygon(arrow);
        }
        g.translate(0.9, 1.0);
        g.setColor(new Color(2, 6, 23, 115));
        g.fillPolygon(arrow);
        g.translate(-0.9, -1.0);

        g.setPaint(hoveringButton
                ? new GradientPaint(1, 1, new Color(255, 255, 255), 10, 12, new Color(186, 230, 253))
                : new GradientPaint(1, 1, new Color(255, 255, 255), 10, 12, new Color(241, 245, 249)));
        g.fillPolygon(arrow);

        g.setColor(new Color(15, 23, 42, 245));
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
     * Constructs an Apple-style continuous G2 Squircle path (superellipse corner smoothing).
     * Automatically degrades cleanly to a pure rectangle when {@code r <= 0.5} or a true
     * full capsule / circle when {@code r >= min(w, h) / 2}.
     */
    public static Shape createSquircleShape(double x, double y, double w, double h, double r) {
        double maxR = Math.min(w, h) / 2.0;
        double cr = Math.max(0.0, Math.min(r, maxR));
        if (cr <= 0.5) {
            return new Rectangle2D.Double(x, y, w, h);
        }
        if (cr >= maxR - 0.15) {
            return new RoundRectangle2D.Double(x, y, w, h, cr * 2.0, cr * 2.0);
        }
        // Apple HIG corner smoothing: extend tangent anchor ~1.28x radius with soft cubic handles
        double s = Math.min(cr * 1.28, maxR);
        double k = s * 0.42;

        double x0 = x, y0 = y, x1 = x + w, y1 = y + h;
        Path2D.Double p = new Path2D.Double();
        p.moveTo(x0 + s, y0);
        // Top edge -> Top-right squircle corner
        p.lineTo(x1 - s, y0);
        p.curveTo(x1 - k, y0, x1, y0 + k, x1, y0 + s);
        // Right edge -> Bottom-right squircle corner
        p.lineTo(x1, y1 - s);
        p.curveTo(x1, y1 - k, x1 - k, y1, x1 - s, y1);
        // Bottom edge -> Bottom-left squircle corner
        p.lineTo(x0 + s, y1);
        p.curveTo(x0 + k, y1, x0, y1 - k, x0, y1 - s);
        // Left edge -> Top-left squircle corner
        p.lineTo(x0, y0 + s);
        p.curveTo(x0, y0 + k, x0 + k, y0, x0 + s, y0);
        p.closePath();
        return p;
    }

    /**
     * True iOS 26 Liquid Glass Optical Surface Renderer (HiDPI 2x).
     * <p>
     * Uses authentic Fresnel optics (clearer center, frosted luminous perimeter), directional specular
     * crystal rims (no uniform 4-sided plastic stroke), prismatic chromatic micro-dispersion, caustic
     * lower-right bounce lighting, and soft 2-pass Gaussian ambient elevation shadows.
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
        return bakeLiquidGlassBox(w, h, fill, gradientEnd, border, borderWidth, radius,
                shadow, emphasizeHover, shimmerProgress, false);
    }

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
            double shimmerProgress,
            boolean clickRipple
    ) {
        int pxW = w * HIDPI_SCALE;
        int pxH = h * HIDPI_SCALE;
        BufferedImage img = new BufferedImage(pxW, pxH, BufferedImage.TYPE_INT_ARGB);

        // Ultrathin dividers (height <= 2 or width <= 2) render cleanly without glass padding or shadows
        if (w <= 2 || h <= 2) {
            Graphics2D g = prepareGraphics(img, true);
            g.scale(HIDPI_SCALE, HIDPI_SCALE);
            if (gradientEnd != null) {
                g.setPaint(new GradientPaint(0, 0, fill.toAwt(), w, h, gradientEnd.toAwt()));
            } else {
                g.setColor(fill.toAwt());
            }
            g.fill(createSquircleShape(0, 0, w, h, Math.min(radius, Math.min(w, h) / 2.0)));
            ensureRightEdgeAnchor(img);
            g.dispose();
            return img;
        }

        double pad = (shadow && w > 12 && h > 12) ? 3.0 : 0.0;
        double boxW = Math.max(2.0, w - pad);
        double boxH = Math.max(2.0, h - pad);
        double r = Math.min(radius, Math.min(boxW, boxH) / 2.0);
        boolean isLight = isLightColor(fill);

        // 1. Soft 2-pass Gaussian ambient elevation shadow (airy on iOS Clear Light, deep on Dark Crystal)
        if (pad > 0) {
            BufferedImage shadowLayer = new BufferedImage(pxW, pxH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D sg = prepareGraphics(shadowLayer, true);
            sg.scale(HIDPI_SCALE, HIDPI_SCALE);
            int shadowAlpha = isLight
                    ? (emphasizeHover ? 66 : 48)
                    : (emphasizeHover ? 115 : 88);
            sg.setColor(new Color(8, 15, 32, shadowAlpha));
            sg.fill(createSquircleShape(1.0, 2.0, boxW - 0.5, boxH - 0.5, r));
            sg.dispose();
            BufferedImage blurred = boxBlurGaussian(shadowLayer, 2, isLight ? 0x0A1224 : 0x020612);
            Graphics2D bg = img.createGraphics();
            bg.drawImage(blurred, 0, 0, null);
            bg.dispose();
        }

        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        Shape outerShape = createSquircleShape(0, 0, boxW - 0.25, boxH - 0.25, r);

        // 2. Base translucent Liquid Glass body (with authentic center-clearer-than-edge Fresnel optical depth)
        if (gradientEnd != null) {
            g.setPaint(new GradientPaint(0, 0, fill.toAwt(), (float) (boxW * 0.2), (float) boxH, gradientEnd.toAwt()));
        } else {
            g.setColor(fill.toAwt());
        }
        g.fill(outerShape);

        // 3. Clipped physical glass optics inside the squircle
        g.setClip(outerShape);

        // 3a. True Fresnel inner edge thickness band (perimeter is denser/brighter than the transparent center!)
        if (boxW >= 16 && boxH >= 12) {
            double thickness = Math.min(4.2, Math.min(boxW, boxH) * 0.14);
            Shape innerClear = createSquircleShape(
                    thickness, thickness,
                    Math.max(1.0, boxW - thickness * 2.0), Math.max(1.0, boxH - thickness * 2.0),
                    Math.max(0.0, r - thickness)
            );
            Area fresnelRing = new Area(outerShape);
            fresnelRing.subtract(new Area(innerClear));
            g.setPaint(new LinearGradientPaint(
                    new Point2D.Double(0, 0),
                    new Point2D.Double(boxW, boxH),
                    new float[]{ 0.0f, 0.45f, 1.0f },
                    isLight
                            ? new Color[]{
                                    new Color(255, 255, 255, emphasizeHover ? 115 : 88),
                                    new Color(255, 255, 255, emphasizeHover ? 38 : 24),
                                    new Color(235, 245, 255, emphasizeHover ? 78 : 56)
                              }
                            : new Color[]{
                                    new Color(255, 255, 255, emphasizeHover ? 58 : 40),
                                    new Color(255, 255, 255, 10),
                                    new Color(210, 232, 255, emphasizeHover ? 42 : 26)
                              }
            ));
            g.fill(fresnelRing);
        }

        // 3b. Subtle upper-left specular lens gleam (NOT a harsh diagonal plastic stripe!)
        float gleamR = (float) Math.max(10.0, Math.hypot(boxW, boxH) * 0.56);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(boxW * 0.14, -boxH * 0.18),
                gleamR,
                new float[]{ 0.0f, 0.50f, 1.0f },
                isLight
                        ? new Color[]{
                                new Color(255, 255, 255, emphasizeHover ? 96 : 68),
                                new Color(255, 255, 255, emphasizeHover ? 26 : 16),
                                new Color(255, 255, 255, 0)
                          }
                        : new Color[]{
                                new Color(255, 255, 255, emphasizeHover ? 62 : 38),
                                new Color(224, 242, 254, emphasizeHover ? 18 : 10),
                                new Color(255, 255, 255, 0)
                          }
        ));
        g.fill(outerShape);

        // 3c. Signature iOS 26 lower-right caustic bounce light (ambient light bent through glass base)
        if (boxH >= 14) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(boxW * 0.86, boxH * 1.12),
                    (float) Math.max(10.0, Math.max(boxW, boxH) * 0.48),
                    new float[]{ 0.0f, 1.0f },
                    isLight
                            ? new Color[]{ new Color(255, 255, 255, emphasizeHover ? 74 : 52), new Color(255, 255, 255, 0) }
                            : new Color[]{ new Color(186, 230, 253, emphasizeHover ? 40 : 24), new Color(186, 230, 253, 0) }
            ));
            g.fill(outerShape);
        }

        // 3d. Tactile Glass Press Bloom (on 140ms click pulse)
        if (clickRipple) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(boxW * 0.5, boxH * 0.5),
                    (float) Math.max(8.0, boxW * 0.52),
                    new float[]{ 0.0f, 0.65f, 1.0f },
                    new Color[]{ new Color(255, 255, 255, 138), new Color(224, 242, 254, 52), new Color(255, 255, 255, 0) }
            ));
            g.fill(outerShape);
        }

        // 3e. Animated crystal hover refraction sweep (soft white prism ribbon across glass surface)
        if (shimmerProgress >= 0.0 && !clickRipple) {
            double sweepCenter = -boxW * 0.35 + shimmerProgress * (boxW * 1.7);
            double bandW = Math.max(14.0, boxW * 0.28);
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
                    (float) sweepCenter, (float) (boxH * 0.5), new Color(255, 255, 255, isLight ? 105 : 82),
                    true
            ));
            g.fillPolygon(band);
        }

        // 3f. Micro prismatic chromatic dispersion rim (ultra-subtle ice-cyan top-left & lavender bottom-right)
        if (boxW >= 16 && boxH >= 12) {
            Shape innerPrism = createSquircleShape(
                    1.15, 1.15,
                    Math.max(1.0, boxW - 2.3), Math.max(1.0, boxH - 2.3),
                    Math.max(0.0, r - 1.15)
            );
            g.setPaint(new LinearGradientPaint(
                    new Point2D.Double(0, 0),
                    new Point2D.Double(boxW, boxH),
                    new float[]{ 0.0f, 0.26f, 0.50f, 0.76f, 1.0f },
                    new Color[]{
                            new Color(125, 211, 252, emphasizeHover ? 96 : 62),
                            new Color(255, 255, 255, emphasizeHover ? 54 : 30),
                            new Color(255, 255, 255, 0),
                            new Color(232, 121, 249, emphasizeHover ? 48 : 30),
                            new Color(196, 181, 253, emphasizeHover ? 72 : 48)
                    }
            ));
            g.setStroke(new BasicStroke(0.72f));
            g.draw(innerPrism);
        }

        g.setClip(null);

        // 4. Directional Specular Crystal Rim (bright top-left -> fading transparent mid-sides -> caustic lower-right)
        // Replaces the uniform 4-sided plastic stroke!
        if (border != null && borderWidth > 0 && border.alpha() > 0) {
            float strokeW = Math.max(0.8f, Math.min(1.35f, borderWidth * 0.88f));
            double inset = strokeW * 0.5;
            Shape rimShape = createSquircleShape(
                    inset, inset,
                    Math.max(1.0, boxW - strokeW), Math.max(1.0, boxH - strokeW),
                    Math.max(0.0, r - inset)
            );

            // Hairline contrast separator on bright sky/snow for Clear Light glass (almost invisible, prevents wash-out)
            if (isLight) {
                g.setColor(new Color(15, 23, 42, emphasizeHover ? 36 : 24));
                g.setStroke(new BasicStroke(strokeW + 0.45f));
                g.draw(rimShape);
            }

            Color raw = border.toAwt();
            Color topLeft = mixWithWhite(raw, isLight ? 0.82f : 0.68f);
            Color botRight = mixWithWhite(raw, isLight ? 0.65f : 0.45f);
            int topAlpha = Math.min(250, emphasizeHover ? 248 : (isLight ? 236 : 196));
            int midAlpha = isLight ? (emphasizeHover ? 46 : 26) : (emphasizeHover ? 34 : 18);
            int botAlpha = Math.min(210, emphasizeHover ? 185 : (isLight ? 148 : 96));

            g.setPaint(new LinearGradientPaint(
                    new Point2D.Double(0, 0),
                    new Point2D.Double(boxW, boxH),
                    new float[]{ 0.0f, 0.28f, 0.50f, 0.74f, 1.0f },
                    new Color[]{
                            new Color(topLeft.getRed(), topLeft.getGreen(), topLeft.getBlue(), topAlpha),
                            new Color(topLeft.getRed(), topLeft.getGreen(), topLeft.getBlue(), Math.max(midAlpha, topAlpha / 3)),
                            new Color(raw.getRed(), raw.getGreen(), raw.getBlue(), midAlpha),
                            new Color(botRight.getRed(), botRight.getGreen(), botRight.getBlue(), Math.max(midAlpha, botAlpha / 2)),
                            new Color(botRight.getRed(), botRight.getGreen(), botRight.getBlue(), botAlpha)
                    }
            ));
            g.setStroke(new BasicStroke(strokeW));
            g.draw(rimShape);
        }

        // 5. Imperceptible 1px high-frequency organic frosted luminosity variation (silky optical frost)
        if (pxW >= 32 && pxH >= 28) {
            applyOrganicFrostNoise(img, (int) (boxW * HIDPI_SCALE), (int) (boxH * HIDPI_SCALE));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Returns true when the glass surface uses a light/clear palette (luminance &gt;= 0.52).
     */
    public static boolean isLightColor(UiColor c) {
        if (c == null) return false;
        double lum = (0.299 * c.red() + 0.587 * c.green() + 0.114 * c.blue()) / 255.0;
        return lum >= 0.52;
    }

    private static BufferedImage boxBlurGaussian(BufferedImage src, int radius, int shadowRgb) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] cur = src.getRGB(0, 0, w, h, null, 0, w);
        int[] tmp = new int[w * h];
        int window = radius * 2 + 1;

        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < h; y++) {
                int row = y * w;
                int sumA = 0;
                for (int kx = -radius; kx <= radius; kx++) {
                    int sx = Math.max(0, Math.min(w - 1, kx));
                    sumA += (cur[row + sx] >>> 24) & 0xFF;
                }
                for (int x = 0; x < w; x++) {
                    int avgA = sumA / window;
                    tmp[row + x] = (avgA << 24) | shadowRgb;
                    int remX = Math.max(0, x - radius);
                    int addX = Math.min(w - 1, x + radius + 1);
                    sumA += ((cur[row + addX] >>> 24) & 0xFF) - ((cur[row + remX] >>> 24) & 0xFF);
                }
            }
            for (int x = 0; x < w; x++) {
                int sumA = 0;
                for (int ky = -radius; ky <= radius; ky++) {
                    int sy = Math.max(0, Math.min(h - 1, ky));
                    sumA += (tmp[sy * w + x] >>> 24) & 0xFF;
                }
                for (int y = 0; y < h; y++) {
                    int avgA = sumA / window;
                    cur[y * w + x] = (avgA << 24) | shadowRgb;
                    int remY = Math.max(0, y - radius);
                    int addY = Math.min(h - 1, y + radius + 1);
                    sumA += ((tmp[addY * w + x] >>> 24) & 0xFF) - ((tmp[remY * w + x] >>> 24) & 0xFF);
                }
            }
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, cur, 0, w);
        return out;
    }

    private static void applyOrganicFrostNoise(BufferedImage img, int maxW, int maxH) {
        int seed = (maxW * 73856093) ^ (maxH * 19349663) ^ 0x27D4EB2D;
        int w = Math.min(img.getWidth() - 2, maxW - 2);
        int h = Math.min(img.getHeight() - 2, maxH - 2);
        for (int y = 3; y < h; y++) {
            for (int x = 3; x < w; x++) {
                int argb = img.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a < 64) continue;
                seed = seed * 1664525 + 1013904223;
                int delta = ((seed >>> 30) & 0x3) - 1; // -1..+2 silky subtle frost
                if (delta == 0) continue;
                int r = clampByte(((argb >>> 16) & 0xFF) + delta);
                int g = clampByte(((argb >>> 8) & 0xFF) + delta);
                int b = clampByte((argb & 0xFF) + delta);
                img.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
    }

    private static int clampByte(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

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

    private static UiColor shiftAlphaAndTone(UiColor c, float toneFactor, float alphaFactor) {
        int a = Math.min(255, Math.max(0, Math.round(c.alpha() * alphaFactor)));
        int r = Math.min(255, Math.max(0, Math.round(c.red() * toneFactor)));
        int g = Math.min(255, Math.max(0, Math.round(c.green() * toneFactor)));
        int b = Math.min(255, Math.max(0, Math.round(c.blue() * toneFactor)));
        return new UiColor((a << 24) | (r << 16) | (g << 8) | b);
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
