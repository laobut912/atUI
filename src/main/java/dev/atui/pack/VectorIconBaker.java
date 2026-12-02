package dev.atui.pack;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Procedurally paints 16 crisp multi-color HiDPI (24x24) vector UI icons into a single
 * compact 96x96 PNG sprite sheet ({@code assets/atui/textures/font/icons.png}), mapped to
 * Private Use Area codepoints {@code U+E080..U+E08F}.
 *
 * <p>Users can insert icons inline inside any text, button label, or tooltip using shortcodes
 * such as {@code :heart:}, {@code :coin:}, {@code :sword:}, {@code :crown:}, {@code :ping:}, etc.
 */
public final class VectorIconBaker {

    public static final String ICON_TEXTURE_RES = "atui:font/icons.png";
    public static final String ICON_TEXTURE_ZIP = "assets/atui/textures/font/icons.png";
    public static final char BASE_CODEPOINT = '\uE080';

    private static final int GRID = 4;
    private static final int CELL = 24;

    private static final List<String> NAMES = List.of(
            "heart", "coin", "sword", "shield",
            "crown", "star", "compass", "clock",
            "ping", "player", "globe", "bolt",
            "fire", "trophy", "chest", "spark"
    );

    private static final Map<String, Character> NAME_TO_CHAR;
    static {
        Map<String, Character> m = new LinkedHashMap<>();
        for (int i = 0; i < NAMES.size(); i++) {
            m.put(NAMES.get(i), (char) (BASE_CODEPOINT + i));
        }
        NAME_TO_CHAR = Collections.unmodifiableMap(m);
    }

    private VectorIconBaker() {}

    public static List<String> iconNames() {
        return NAMES;
    }

    public static Map<String, Character> iconMap() {
        return NAME_TO_CHAR;
    }

    public static Character codepointOf(String name) {
        if (name == null) return null;
        return NAME_TO_CHAR.get(name.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean isIconChar(char c) {
        return c >= BASE_CODEPOINT && c < (BASE_CODEPOINT + NAMES.size());
    }

    /**
     * Returns the 4-row {@code chars} array matching the 4x4 {@link #bakeIconSheet()} grid.
     */
    public static String[] bitmapRows() {
        String[] rows = new String[GRID];
        for (int r = 0; r < GRID; r++) {
            StringBuilder sb = new StringBuilder(GRID);
            for (int c = 0; c < GRID; c++) {
                sb.append((char) (BASE_CODEPOINT + r * GRID + c));
            }
            rows[r] = sb.toString();
        }
        return rows;
    }

    /**
     * Bakes all 16 multi-color vector icons onto a single 96x96 ARGB sprite sheet.
     */
    public static BufferedImage bakeIconSheet() {
        BufferedImage sheet = new BufferedImage(GRID * CELL, GRID * CELL, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        for (int idx = 0; idx < NAMES.size(); idx++) {
            int ox = (idx % GRID) * CELL;
            int oy = (idx / GRID) * CELL;
            Graphics2D cg = (Graphics2D) g.create(ox, oy, CELL, CELL);
            cg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            paintIcon(cg, NAMES.get(idx));
            cg.dispose();

            // Right-edge 1% alpha anchor so Minecraft gives every icon exact square width = fontSize + 1
            int rx = ox + CELL - 1;
            if (((sheet.getRGB(rx, oy) >>> 24) & 0xFF) == 0) {
                sheet.setRGB(rx, oy, 0x01000000);
            }
        }
        g.dispose();
        return sheet;
    }

    private static void paintIcon(Graphics2D g, String name) {
        Color darkOutline = new Color(15, 23, 42, 235);
        switch (name) {
            case "heart" -> {
                Path2D heart = new Path2D.Double();
                heart.moveTo(12, 20.5);
                heart.curveTo(3, 14.5, 2, 7.5, 6.8, 4.8);
                heart.curveTo(9.5, 3.3, 11.5, 5.2, 12, 7.2);
                heart.curveTo(12.5, 5.2, 14.5, 3.3, 17.2, 4.8);
                heart.curveTo(22, 7.5, 21, 14.5, 12, 20.5);
                heart.closePath();
                g.setPaint(new GradientPaint(12, 4, new Color(251, 113, 133), 12, 20, new Color(220, 38, 38)));
                g.fill(heart);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.3f));
                g.draw(heart);
                g.setColor(new Color(255, 255, 255, 175));
                g.fill(new Ellipse2D.Double(6.2, 6.8, 3.6, 2.5));
            }
            case "coin" -> {
                Ellipse2D outer = new Ellipse2D.Double(3, 3, 18, 18);
                g.setPaint(new GradientPaint(4, 4, new Color(254, 240, 138), 20, 20, new Color(217, 119, 6)));
                g.fill(outer);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.3f));
                g.draw(outer);
                g.setColor(new Color(180, 83, 9, 180));
                g.setStroke(new BasicStroke(1.1f));
                g.draw(new Ellipse2D.Double(6, 6, 12, 12));
                // Inner golden diamond emblem
                int[] xs = {12, 15, 12, 9};
                int[] ys = {8, 12, 16, 12};
                g.setColor(new Color(255, 251, 235));
                g.fillPolygon(xs, ys, 4);
            }
            case "sword" -> {
                // Blade
                Polygon blade = new Polygon(new int[]{19, 21, 10, 8}, new int[]{3, 5, 16, 14}, 4);
                g.setPaint(new GradientPaint(19, 3, new Color(165, 243, 252), 9, 15, new Color(6, 182, 212)));
                g.fill(blade);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(blade);
                // Crossguard
                g.setColor(new Color(250, 204, 21));
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(6, 12, 12, 18);
                // Grip & pommel
                g.setColor(new Color(146, 64, 14));
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(8, 16, 4, 20);
                g.setColor(new Color(253, 224, 71));
                g.fill(new Ellipse2D.Double(2.5, 18.5, 3.6, 3.6));
            }
            case "shield" -> {
                Path2D sh = new Path2D.Double();
                sh.moveTo(12, 2.5);
                sh.lineTo(20, 5.5);
                sh.lineTo(19, 13.5);
                sh.curveTo(18.5, 17.5, 14.5, 20, 12, 21.5);
                sh.curveTo(9.5, 20, 5.5, 17.5, 5, 13.5);
                sh.lineTo(4, 5.5);
                sh.closePath();
                g.setPaint(new GradientPaint(4, 4, new Color(96, 165, 250), 20, 20, new Color(29, 78, 216)));
                g.fill(sh);
                g.setColor(new Color(226, 232, 240));
                g.setStroke(new BasicStroke(1.6f));
                g.draw(sh);
                g.setColor(new Color(250, 204, 21));
                g.setStroke(new BasicStroke(2f));
                g.draw(new Line2D.Double(12, 7, 12, 16));
                g.draw(new Line2D.Double(8.5, 11, 15.5, 11));
            }
            case "crown" -> {
                Polygon cr = new Polygon(
                        new int[]{3, 5, 9, 12, 15, 19, 21, 19, 5},
                        new int[]{17, 7, 12, 5, 12, 7, 17, 19, 19},
                        9
                );
                g.setPaint(new GradientPaint(12, 5, new Color(254, 240, 138), 12, 19, new Color(234, 179, 8)));
                g.fill(cr);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(cr);
                g.setColor(new Color(239, 68, 68));
                g.fill(new Ellipse2D.Double(10.7, 13.5, 2.6, 2.6));
                g.setColor(new Color(56, 189, 248));
                g.fill(new Ellipse2D.Double(6.2, 14.2, 2.2, 2.2));
                g.fill(new Ellipse2D.Double(15.6, 14.2, 2.2, 2.2));
            }
            case "star" -> {
                Path2D star = buildStar(12, 12, 9.5, 4.3, 5);
                g.setPaint(new GradientPaint(12, 2, new Color(254, 249, 195), 12, 21, new Color(245, 158, 11)));
                g.fill(star);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(star);
            }
            case "compass" -> {
                Ellipse2D rim = new Ellipse2D.Double(3, 3, 18, 18);
                g.setColor(new Color(15, 23, 42));
                g.fill(rim);
                g.setColor(new Color(203, 213, 225));
                g.setStroke(new BasicStroke(1.8f));
                g.draw(rim);
                // Red north needle & white south needle
                g.setColor(new Color(239, 68, 68));
                g.fillPolygon(new int[]{12, 15, 9}, new int[]{5, 12, 12}, 3);
                g.setColor(new Color(241, 245, 249));
                g.fillPolygon(new int[]{9, 15, 12}, new int[]{12, 12, 19}, 3);
                g.setColor(new Color(250, 204, 21));
                g.fill(new Ellipse2D.Double(10.8, 10.8, 2.4, 2.4));
            }
            case "clock" -> {
                Ellipse2D face = new Ellipse2D.Double(3.5, 4, 17, 17);
                g.setColor(new Color(248, 250, 252));
                g.fill(face);
                g.setColor(new Color(245, 158, 11));
                g.setStroke(new BasicStroke(2.1f));
                g.draw(face);
                g.setColor(new Color(15, 23, 42));
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(12, 12.5, 12, 7.5));
                g.draw(new Line2D.Double(12, 12.5, 15.8, 13.8));
            }
            case "ping" -> {
                int[] hs = {5, 9, 13, 17};
                Color[] cols = {
                        new Color(34, 197, 94),
                        new Color(74, 222, 128),
                        new Color(134, 239, 172),
                        new Color(74, 222, 128)
                };
                for (int i = 0; i < 4; i++) {
                    int bx = 3 + i * 5;
                    int bh = hs[i];
                    int by = 21 - bh;
                    RoundRectangle2D bar = new RoundRectangle2D.Double(bx, by, 3.6, bh, 1.4, 1.4);
                    g.setColor(cols[i]);
                    g.fill(bar);
                    g.setColor(darkOutline);
                    g.setStroke(new BasicStroke(0.8f));
                    g.draw(bar);
                }
            }
            case "player" -> {
                Ellipse2D head = new Ellipse2D.Double(7.5, 3.5, 9, 9);
                Arc2D body = new Arc2D.Double(4, 13, 16, 13, 0, 180, Arc2D.CHORD);
                g.setPaint(new GradientPaint(12, 3, new Color(125, 211, 252), 12, 21, new Color(37, 99, 235)));
                g.fill(body);
                g.fill(head);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(body);
                g.draw(head);
            }
            case "globe" -> {
                Ellipse2D earth = new Ellipse2D.Double(3, 3, 18, 18);
                g.setPaint(new GradientPaint(5, 4, new Color(56, 189, 248), 19, 20, new Color(29, 78, 216)));
                g.fill(earth);
                g.setClip(earth);
                g.setColor(new Color(52, 211, 153));
                g.fill(new Ellipse2D.Double(5, 6, 8, 6));
                g.fill(new Ellipse2D.Double(12, 11, 8, 7));
                g.fill(new Ellipse2D.Double(6, 14, 5, 5));
                g.setClip(null);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(earth);
            }
            case "bolt" -> {
                Polygon bolt = new Polygon(
                        new int[]{14, 6, 11, 9, 18, 13},
                        new int[]{2, 13, 13, 22, 10, 10},
                        6
                );
                g.setPaint(new GradientPaint(12, 2, new Color(254, 249, 195), 12, 22, new Color(245, 158, 11)));
                g.fill(bolt);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(bolt);
            }
            case "fire" -> {
                Path2D outer = new Path2D.Double();
                outer.moveTo(12, 2.5);
                outer.curveTo(18, 8, 20, 14, 17, 18.5);
                outer.curveTo(15, 21, 9, 21, 7, 18.5);
                outer.curveTo(4, 14, 6.5, 9, 9.5, 6.5);
                outer.curveTo(9.2, 9.5, 10.5, 10.2, 12, 2.5);
                outer.closePath();
                g.setPaint(new GradientPaint(12, 3, new Color(251, 146, 60), 12, 21, new Color(220, 38, 38)));
                g.fill(outer);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(outer);
                g.setColor(new Color(254, 240, 138));
                g.fill(new Ellipse2D.Double(9.2, 12.2, 5.6, 6.8));
            }
            case "trophy" -> {
                g.setColor(new Color(245, 158, 11));
                g.setStroke(new BasicStroke(1.8f));
                g.draw(new Arc2D.Double(3.5, 6, 5, 6, 90, 180, Arc2D.OPEN));
                g.draw(new Arc2D.Double(15.5, 6, 5, 6, 270, 180, Arc2D.OPEN));
                Path2D cup = new Path2D.Double();
                cup.moveTo(6.5, 4.5);
                cup.lineTo(17.5, 4.5);
                cup.lineTo(16, 12);
                cup.curveTo(15.5, 14.5, 8.5, 14.5, 8, 12);
                cup.closePath();
                g.setPaint(new GradientPaint(7, 4, new Color(254, 240, 138), 17, 15, new Color(217, 119, 6)));
                g.fill(cup);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(cup);
                g.setColor(new Color(234, 179, 8));
                g.fill(new Rectangle2D.Double(10.5, 14, 3, 4));
                g.fill(new RoundRectangle2D.Double(7, 18, 10, 3, 1.5, 1.5));
            }
            case "chest" -> {
                RoundRectangle2D box = new RoundRectangle2D.Double(3, 5, 18, 15, 2.5, 2.5);
                g.setPaint(new GradientPaint(12, 5, new Color(180, 105, 46), 12, 20, new Color(120, 62, 22)));
                g.fill(box);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.6f));
                g.draw(box);
                g.drawLine(3, 11, 21, 11);
                g.setColor(new Color(250, 204, 21));
                g.fill(new RoundRectangle2D.Double(10, 9.5, 4, 4.5, 1, 1));
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(0.9f));
                g.draw(new RoundRectangle2D.Double(10, 9.5, 4, 4.5, 1, 1));
            }
            case "spark" -> {
                Path2D sp = buildStar(12, 12, 9.5, 3.0, 4);
                g.setPaint(new GradientPaint(12, 2, new Color(224, 242, 254), 12, 21, new Color(56, 189, 248)));
                g.fill(sp);
                g.setColor(darkOutline);
                g.setStroke(new BasicStroke(1.0f));
                g.draw(sp);
                g.setColor(Color.WHITE);
                g.fill(new Ellipse2D.Double(10.5, 10.5, 3, 3));
            }
            default -> {
                g.setColor(new Color(148, 163, 184));
                g.fill(new Ellipse2D.Double(6, 6, 12, 12));
            }
        }
    }

    private static Path2D buildStar(double cx, double cy, double outerR, double innerR, int points) {
        Path2D path = new Path2D.Double();
        double step = Math.PI / points;
        for (int i = 0; i < points * 2; i++) {
            double r = (i % 2 == 0) ? outerR : innerR;
            double angle = i * step - Math.PI / 2.0;
            double x = cx + Math.cos(angle) * r;
            double y = cy + Math.sin(angle) * r;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.closePath();
        return path;
    }
}
