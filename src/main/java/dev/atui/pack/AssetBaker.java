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
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/**
 * Pure HiDPI (2x supersampled) Liquid Glass 2.0 Optical Graphics Engine for atUI.
 * Renders visionOS-inspired frosted translucent glass cards with true 2-pass Gaussian blur
 * drop shadows, curved radial lens specular reflections, subtle iridescent Fresnel top rims,
 * organic micro-frost, 6-frame hover shimmer ribbons, tactile click ripple frames,
 * circular Liquid Glass radial gauges, scroll page indicator pills, layered glossy/trailing
 * progress bars, 9-slice images, and HiDPI cursors.
 */
public final class AssetBaker {

    /** 2x internal supersampling for silky-smooth curves, borders, and highlights on HD/2K/4K displays. */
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
                shimmerPos,
                false
        );
    }

    /**
     * Bakes a 140ms tactile click-ripple pulse frame for responsive physical button feedback.
     */
    public BufferedImage bakeButtonClick(UiElement.ButtonElement button) {
        UiColor fill = shiftBrightness(button.hoverFillColor(), 1.18f);
        UiColor border = new UiColor(0xFFFFFFFF);
        return bakeLiquidGlassBox(
                button.width(),
                button.height(),
                fill,
                button.hoverFillColor(),
                border,
                Math.max(1, button.borderWidth()),
                button.cornerRadius(),
                true,
                true,
                0.5,
                true
        );
    }

    public BufferedImage bakeTooltipPill(int width, int height) {
        return bakeLiquidGlassBox(
                width,
                height,
                new UiColor(0xEB070E1D),
                new UiColor(0xF212203A),
                new UiColor(0xCC93C5FD),
                1,
                6,
                true,
                true,
                -1.0,
                false
        );
    }

    /**
     * Bakes a sleek Liquid Glass circular ring gauge ({@link UiElement.RadialGaugeElement})
     * with frosted inner glass disk, recessed track ring, smooth gradient arc, rounded endcaps,
     * soft arc bloom, and a luminous specular orb at the live leading tip.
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

        // 1. Optional frosted Liquid Glass circular core disc
        if (gauge.glassCenter()) {
            double discR = outerDia / 2.0;
            Ellipse2D disc = new Ellipse2D.Double(cx - discR, cy - discR, outerDia, outerDia);
            g.setPaint(new GradientPaint(0, (float) (cy - discR), new Color(10, 17, 32, 210),
                    0, (float) (cy + discR), new Color(18, 30, 54, 225)));
            g.fill(disc);
            g.setClip(disc);
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(cx - discR * 0.35, cy - discR * 0.45),
                    (float) (outerDia * 0.8),
                    new float[]{ 0f, 1f },
                    new Color[]{ new Color(255, 255, 255, 58), new Color(255, 255, 255, 0) }
            ));
            g.fill(disc);
            g.setClip(null);
            g.setColor(new Color(255, 255, 255, 55));
            g.setStroke(new BasicStroke(0.75f));
            g.draw(disc);
        }

        // 2. Recessed glass ring track
        double ringDia = Math.max(4.0, outerDia - thick - 1.4);
        double rx = cx - ringDia / 2.0;
        double ry = cy - ringDia / 2.0;
        g.setColor(gauge.trackColor().toAwt());
        g.setStroke(new BasicStroke((float) thick, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Ellipse2D.Double(rx, ry, ringDia, ringDia));

        // 3. Glowing gradient progress arc (starts at 12 o'clock = 90°, sweeps clockwise)
        if (step > 0 && totalSteps > 0) {
            double ratio = Math.min(1.0, (double) step / totalSteps);
            double extent = -360.0 * ratio;
            Arc2D arc = new Arc2D.Double(rx, ry, ringDia, ringDia, 90.0, extent, Arc2D.OPEN);

            Color c1 = gauge.fillColor().toAwt();
            Color c2 = gauge.fillEndColor() != null ? gauge.fillEndColor().toAwt() : mixWithWhite(c1, 0.25f);

            // Soft outer bloom glow behind active arc
            g.setColor(new Color(c1.getRed(), c1.getGreen(), c1.getBlue(), 56));
            g.setStroke(new BasicStroke((float) (thick + 2.4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arc);

            // Crisp gradient arc
            g.setPaint(new GradientPaint((float) rx, (float) ry, c1, (float) (rx + ringDia), (float) (ry + ringDia), c2));
            g.setStroke(new BasicStroke((float) thick, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arc);

            // Specular highlight hairline along the arc
            g.setColor(new Color(255, 255, 255, 95));
            g.setStroke(new BasicStroke((float) Math.max(0.7, thick * 0.26), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arc);

            // Luminous orb at the live leading endpoint
            double rad = Math.toRadians(90.0 + extent);
            double tipX = cx + Math.cos(rad) * (ringDia / 2.0);
            double tipY = cy - Math.sin(rad) * (ringDia / 2.0);
            double orbR = Math.max(1.2, thick * 0.42);
            g.setColor(new Color(255, 255, 255, 235));
            g.fill(new Ellipse2D.Double(tipX - orbR, tipY - orbR, orbR * 2.0, orbR * 2.0));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Bakes a compact translucent Liquid Glass scroll-page indicator capsule ({@code ● ○ ○}).
     */
    public BufferedImage bakeScrollIndicator(int activeIndex, int totalPages) {
        int pages = Math.max(2, Math.min(8, totalPages));
        int w = 12 + pages * 9;
        int h = 10;
        BufferedImage img = bakeLiquidGlassBox(
                w, h,
                new UiColor(0xC808101E),
                new UiColor(0xD812203A),
                new UiColor(0x88BAE6FD),
                1, 5, false, false, -1.0, false
        );
        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        double startX = (w - (pages - 1) * 9.0) / 2.0;
        double cy = h / 2.0;
        for (int i = 0; i < pages; i++) {
            double cx = startX + i * 9.0;
            if (i == activeIndex) {
                g.setColor(new Color(56, 189, 248, 85));
                g.fill(new Ellipse2D.Double(cx - 3.2, cy - 3.2, 6.4, 6.4));
                g.setColor(new Color(224, 242, 254, 250));
                g.fill(new Ellipse2D.Double(cx - 2.0, cy - 2.0, 4.0, 4.0));
            } else {
                g.setColor(new Color(148, 163, 184, 145));
                g.fill(new Ellipse2D.Double(cx - 1.4, cy - 1.4, 2.8, 2.8));
            }
        }
        g.dispose();
        return img;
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
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 88), 0, Math.max(2f, h * 0.55f), new Color(0, 0, 0, 0)));
        g.fillRect(0, 0, w, Math.max(2, h / 2 + 1));
        g.setColor(new Color(255, 255, 255, 36));
        g.draw(new Line2D.Double(r * 0.5, h - 0.55, w - r * 0.5, h - 0.55));
        g.setClip(null);

        if (bar.borderColor() != null && bar.borderColor().alpha() > 0) {
            Color bd = mixWithWhite(bar.borderColor().toAwt(), 0.25f);
            g.setColor(new Color(bd.getRed(), bd.getGreen(), bd.getBlue(), Math.min(185, bd.getAlpha())));
            g.setStroke(new BasicStroke(0.75f));
            g.draw(new RoundRectangle2D.Double(0.4, 0.4, w - 0.8, h - 0.8, r * 2.0, r * 2.0));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Bakes the transparent-background luminous pearlescent trailing damage bar layer.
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
                    1f, 1f, new Color(255, 251, 235, 232),
                    1f, Math.max(2f, h - 1f), new Color(253, 224, 71, 215)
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
        RoundRectangle2D outer = new RoundRectangle2D.Double(0, 0, w - 0.25, h - 0.25, r * 2.0, r * 2.0);
        g.setColor(bar.backgroundColor().toAwt());
        g.fill(outer);
        g.setClip(outer);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 80), 0, Math.max(2f, h * 0.5f), new Color(0, 0, 0, 0)));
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

            // Liquid Glass glossy specular reflection
            g.setClip(fillShape);
            g.setPaint(new GradientPaint(
                    0f, 1f, new Color(255, 255, 255, 128),
                    0f, (float) Math.max(2.0, 1.0 + (h - 2.0) * 0.52), new Color(255, 255, 255, 0)
            ));
            g.fillRect(1, 1, (int) Math.ceil(fillW), Math.max(1, (h - 2) / 2 + 1));

            // Luminous leading glass edge
            if (ratio < 0.99 && fillW >= 3.0) {
                g.setColor(new Color(255, 255, 255, 185));
                g.fillRect((int) Math.round(fillW) - 1, 1, 2, Math.max(1, h - 2));
            }
            g.setClip(outer);
        }

        if (bar.segments() > 1 && w >= bar.segments() * 3) {
            g.setColor(new Color(5, 10, 20, 125));
            g.setStroke(new BasicStroke(0.75f));
            double segW = (w - 2.0) / bar.segments();
            for (int i = 1; i < bar.segments(); i++) {
                double sx = 1.0 + i * segW;
                g.draw(new Line2D.Double(sx, 1.0, sx, h - 1.0));
            }
        }
        g.setClip(null);

        if (bar.borderColor() != null && bar.borderColor().alpha() > 0) {
            Color bdTop = mixWithWhite(bar.borderColor().toAwt(), 0.42f);
            Color bdBot = shiftBrightness(bar.borderColor(), 0.72f).toAwt();
            g.setPaint(new GradientPaint(0, 0, new Color(bdTop.getRed(), bdTop.getGreen(), bdTop.getBlue(), 195),
                    0, h, new Color(bdBot.getRed(), bdBot.getGreen(), bdBot.getBlue(), 135)));
            g.setStroke(new BasicStroke(0.75f));
            g.draw(new RoundRectangle2D.Double(0.4, 0.4, w - 0.8, h - 0.8, r * 2.0, r * 2.0));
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
        // Subtle radial vignette dim backdrop so the center Liquid Glass window glows forward
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(width / 2.0, height / 2.0),
                (float) Math.hypot(width / 2.0, height / 2.0),
                new float[]{ 0.0f, 1.0f },
                new Color[]{ new Color(4, 8, 18, 118), new Color(2, 5, 14, 178) }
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
            g.setColor(new Color(125, 211, 252, 95));
            g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolygon(arrow);
        }
        g.translate(0.9, 1.0);
        g.setColor(new Color(2, 6, 23, 125));
        g.fillPolygon(arrow);
        g.translate(-0.9, -1.0);

        g.setPaint(hoveringButton
                ? new GradientPaint(1, 1, new Color(240, 249, 255), 10, 12, new Color(56, 189, 248))
                : new GradientPaint(1, 1, new Color(255, 255, 255), 10, 12, new Color(226, 232, 240)));
        g.fillPolygon(arrow);

        g.setColor(new Color(10, 16, 30, 248));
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
     * Liquid Glass 2.0 Optical Surface Renderer (HiDPI 2x).
     * Features true 2-pass Gaussian blur drop shadow, radial curved-lens specular sheen,
     * subtle organic 1px frosted texture (zero polka-dot pattern), iridescent Fresnel top rim,
     * animated hover shimmer ribbon, and tactile click ripple burst.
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

        double pad = (shadow && w > 12 && h > 12) ? 3.0 : 0.0;
        double boxW = Math.max(2.0, w - pad);
        double boxH = Math.max(2.0, h - pad);
        double r = Math.min(radius, Math.min(boxW, boxH) / 2.0);

        // 1. True 2-pass Gaussian blur drop shadow (cinema-grade floating visionOS elevation)
        if (pad > 0) {
            BufferedImage shadowLayer = new BufferedImage(pxW, pxH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D sg = prepareGraphics(shadowLayer, true);
            sg.scale(HIDPI_SCALE, HIDPI_SCALE);
            sg.setColor(new Color(2, 6, 20, emphasizeHover ? 130 : 108));
            sg.fill(new RoundRectangle2D.Double(1.0, 1.8, boxW - 0.5, boxH - 0.5, r * 2.0, r * 2.0));
            sg.dispose();
            BufferedImage blurred = boxBlur3Pass(shadowLayer, 2);
            Graphics2D bg = img.createGraphics();
            bg.drawImage(blurred, 0, 0, null);
            bg.dispose();
        }

        Graphics2D g = prepareGraphics(img, true);
        g.scale(HIDPI_SCALE, HIDPI_SCALE);

        // Soft outer luminous halo on hovered/clicked glass buttons
        if (emphasizeHover && border != null && w > 12 && h > 10) {
            Color halo = border.toAwt();
            g.setColor(new Color(halo.getRed(), halo.getGreen(), halo.getBlue(), clickRipple ? 78 : 38));
            g.setStroke(new BasicStroke(clickRipple ? 2.8f : 2.0f));
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, boxW - 1.0, boxH - 1.0, r * 2.0, r * 2.0));
        }

        // 2. Translucent tinted smoked/frosted glass body
        RoundRectangle2D shape = new RoundRectangle2D.Double(0, 0, boxW - 0.25, boxH - 0.25, r * 2.0, r * 2.0);
        if (gradientEnd != null) {
            g.setPaint(new GradientPaint(0, 0, fill.toAwt(), 0, (float) boxH, gradientEnd.toAwt()));
        } else {
            g.setColor(fill.toAwt());
        }
        g.fill(shape);

        // 3. Clipped optical glass reflections
        g.setClip(shape);

        // Curved radial upper-left lens specular reflection (realistic curved glass optics)
        float lensR = (float) Math.max(12.0, Math.hypot(boxW, boxH) * 0.72);
        g.setPaint(new RadialGradientPaint(
                new Point2D.Double(boxW * 0.16, -boxH * 0.12),
                lensR,
                new float[]{ 0.0f, 0.45f, 1.0f },
                new Color[]{
                        new Color(255, 255, 255, emphasizeHover ? 76 : 52),
                        new Color(220, 240, 255, emphasizeHover ? 24 : 14),
                        new Color(255, 255, 255, 0)
                }
        ));
        g.fill(shape);

        // Soft lower-right ambient bounce reflection
        if (boxH >= 16) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(boxW * 0.85, boxH * 1.15),
                    (float) Math.max(10.0, Math.max(boxW, boxH) * 0.55),
                    new float[]{ 0.0f, 1.0f },
                    new Color[]{ new Color(186, 230, 253, emphasizeHover ? 36 : 22), new Color(186, 230, 253, 0) }
            ));
            g.fill(shape);
        }

        // Tactile click ripple radial burst
        if (clickRipple) {
            g.setPaint(new RadialGradientPaint(
                    new Point2D.Double(boxW * 0.5, boxH * 0.5),
                    (float) Math.max(8.0, boxW * 0.55),
                    new float[]{ 0.0f, 0.7f, 1.0f },
                    new Color[]{ new Color(255, 255, 255, 115), new Color(186, 230, 253, 45), new Color(255, 255, 255, 0) }
            ));
            g.fill(shape);
        }

        // Animated diagonal hover shimmer ribbon gliding smoothly across the button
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
                    (float) sweepCenter, (float) (boxH * 0.5), new Color(240, 249, 255, 86),
                    true
            ));
            g.fillPolygon(band);
        }

        // Subtle iridescent Fresnel top-edge glass refraction (white -> soft cyan -> whisper violet)
        if (boxH >= 6 && boxW >= 8) {
            g.setPaint(new LinearGradientPaint(
                    new Point2D.Double(0, 0.85),
                    new Point2D.Double(boxW, 0.85),
                    new float[]{ 0.0f, 0.25f, 0.55f, 0.82f, 1.0f },
                    new Color[]{
                            new Color(255, 255, 255, 32),
                            new Color(255, 255, 255, emphasizeHover ? 195 : 155),
                            new Color(224, 242, 254, emphasizeHover ? 165 : 125),
                            new Color(233, 213, 255, emphasizeHover ? 135 : 95),
                            new Color(255, 255, 255, 28)
                    }
            ));
            g.setStroke(new BasicStroke(0.95f));
            g.draw(new Line2D.Double(Math.max(1.0, r * 0.3), 0.9, boxW - Math.max(1.0, r * 0.3), 0.9));
        }

        // Delicate recessed dark inner rim for crystal legibility over bright sky/clouds
        if (boxW >= 12 && boxH >= 10) {
            g.setColor(new Color(0, 0, 0, 34));
            g.setStroke(new BasicStroke(0.7f));
            g.draw(new RoundRectangle2D.Double(
                    1.2, 1.2, Math.max(1.0, boxW - 2.4), Math.max(1.0, boxH - 2.4),
                    Math.max(0.0, (r - 1.0) * 2.0), Math.max(0.0, (r - 1.0) * 2.0)));
        }

        g.setClip(null);

        // 4. Refined translucent Fresnel cut-glass outer border (luminous top -> delicate translucent sides/base)
        if (border != null && borderWidth > 0 && border.alpha() > 0) {
            float half = borderWidth / 2.0f;
            Color raw = border.toAwt();
            Color topRim = mixWithWhite(raw, emphasizeHover ? 0.62f : 0.48f);
            Color midRim = new Color(raw.getRed(), raw.getGreen(), raw.getBlue(),
                    Math.min(raw.getAlpha(), emphasizeHover ? 210 : 152));
            Color botRim = new Color(
                    Math.min(255, (raw.getRed() + 255) / 2),
                    Math.min(255, (raw.getGreen() + 255) / 2),
                    Math.min(255, (raw.getBlue() + 255) / 2),
                    Math.min(raw.getAlpha(), emphasizeHover ? 165 : 112));
            g.setPaint(new LinearGradientPaint(
                    new Point2D.Double(0, 0),
                    new Point2D.Double(0, boxH),
                    new float[]{ 0.0f, 0.55f, 1.0f },
                    new Color[]{
                            new Color(topRim.getRed(), topRim.getGreen(), topRim.getBlue(), Math.min(245, emphasizeHover ? 245 : 210)),
                            midRim,
                            botRim
                    }
            ));
            g.setStroke(new BasicStroke(Math.max(0.85f, borderWidth * 0.9f)));
            g.draw(new RoundRectangle2D.Double(
                    half, half,
                    Math.max(1.0, boxW - borderWidth), Math.max(1.0, boxH - borderWidth),
                    r * 2.0, r * 2.0));
        }

        // 5. Ultra-subtle organic 1px frosted micro-grain directly on raster (imperceptible individually, silky frosted feel)
        if (pxW >= 32 && pxH >= 28) {
            applyOrganicFrostNoise(img, (int) (boxW * HIDPI_SCALE), (int) (boxH * HIDPI_SCALE));
        }

        ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    /**
     * Fast 3-pass separable box blur approximating a true Gaussian kernel for silky-smooth glass shadows.
     */
    private static BufferedImage boxBlur3Pass(BufferedImage src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] cur = src.getRGB(0, 0, w, h, null, 0, w);
        int[] tmp = new int[w * h];
        int window = radius * 2 + 1;

        for (int pass = 0; pass < 2; pass++) {
            // Horizontal pass (alpha only — shadow RGB is constant dark navy)
            for (int y = 0; y < h; y++) {
                int row = y * w;
                int sumA = 0;
                for (int kx = -radius; kx <= radius; kx++) {
                    int sx = Math.max(0, Math.min(w - 1, kx));
                    sumA += (cur[row + sx] >>> 24) & 0xFF;
                }
                for (int x = 0; x < w; x++) {
                    int avgA = sumA / window;
                    tmp[row + x] = (avgA << 24) | 0x020614;
                    int remX = Math.max(0, x - radius);
                    int addX = Math.min(w - 1, x + radius + 1);
                    sumA += ((cur[row + addX] >>> 24) & 0xFF) - ((cur[row + remX] >>> 24) & 0xFF);
                }
            }
            // Vertical pass
            for (int x = 0; x < w; x++) {
                int sumA = 0;
                for (int ky = -radius; ky <= radius; ky++) {
                    int sy = Math.max(0, Math.min(h - 1, ky));
                    sumA += (tmp[sy * w + x] >>> 24) & 0xFF;
                }
                for (int y = 0; y < h; y++) {
                    int avgA = sumA / window;
                    cur[y * w + x] = (avgA << 24) | 0x020614;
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

    /**
     * Applies imperceptible 1px high-frequency organic frosted luminosity variation (+/- 3 levels)
     * to opaque glass interior pixels — eliminates flat banding without any visible dot grid.
     */
    private static void applyOrganicFrostNoise(BufferedImage img, int maxW, int maxH) {
        int seed = (maxW * 73856093) ^ (maxH * 19349663) ^ 0x27D4EB2D;
        int w = Math.min(img.getWidth() - 2, maxW - 2);
        int h = Math.min(img.getHeight() - 2, maxH - 2);
        for (int y = 3; y < h; y++) {
            for (int x = 3; x < w; x++) {
                int argb = img.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a < 140) continue;
                seed = seed * 1664525 + 1013904223;
                int delta = ((seed >>> 29) & 0x7) - 3; // -3..+4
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

    public static int computeAdvance(BufferedImage img) {
        return computeAdvance(img, img.getHeight());
    }

    public static int computeAdvance(BufferedImage img, int displayHeight) {
        int actual = FontAtlasBuilder.scanActualGlyphWidth(img, 0, 0, img.getWidth(), img.getHeight());
        double scale = img.getHeight() > 0 ? (double) displayHeight / img.getHeight() : 1.0;
        return (int) (0.5 + actual * scale) + 1;
    }
}
