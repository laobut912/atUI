package dev.atui.pack;

import dev.atui.model.UiColor;
import dev.atui.model.UiElement;

import javax.imageio.ImageIO;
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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * Bakes crisp HiDPI (2x supersampled) Minecraft item icons for {@link UiElement.ItemIconElement}
 * with optional Liquid Glass item slot framing and 4-frame animated enchantment glint.
 * Automatically prefers custom PNG textures from {@code plugins/atUI/images/} when provided,
 * falling back to built-in crisp procedural HiDPI artwork for 20+ iconic Minecraft items.
 */
public final class ItemIconBaker {

    public static final int GLINT_FRAMES = 4;

    public static final List<String> BUILTIN_MATERIALS = List.of(
            "diamond_sword", "netherite_sword", "diamond_pickaxe", "diamond", "emerald",
            "gold_ingot", "golden_apple", "enchanted_book", "potion", "experience_bottle",
            "ender_pearl", "nether_star", "chest", "shield", "bow",
            "totem_of_undying", "compass", "trident", "amethyst_shard", "cooked_beef"
    );

    private final Logger logger;
    private final Path imagesDir;

    public ItemIconBaker(Logger logger, Path imagesDir) {
        this.logger = logger;
        this.imagesDir = imagesDir;
    }

    public BufferedImage bakeItemIcon(UiElement.ItemIconElement elem, int glintFrame) {
        int size = elem.size();
        int px = size * AssetBaker.HIDPI_SCALE;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        // 1. Optional iOS 26 Clear Liquid Glass squircle item slot behind the icon
        if (elem.slotFrame()) {
            BufferedImage slot = AssetBaker.bakeLiquidGlassBox(
                    size, size,
                    elem.glint() ? new UiColor(0x96F6ECFF) : new UiColor(0x94FFFFFF),
                    elem.glint() ? new UiColor(0x7EE6DCFA) : new UiColor(0x7AE4EEF8),
                    elem.glint() ? new UiColor(0xFFD8B4FE) : new UiColor(0xFFFFFFFF),
                    1,
                    Math.max(4, size / 4),
                    true,
                    elem.glint(),
                    -1.0
            );
            g.drawImage(slot, 0, 0, null);
        }

        // 2. Draw item artwork inside padded area (using 24x24 virtual coordinate space)
        double pad = elem.slotFrame() ? (size * 0.16) : (size * 0.04);
        double inner = Math.max(4.0, size - pad * 2.0);
        BufferedImage custom = loadCustomTexture(elem);

        Graphics2D ig = (Graphics2D) g.create();
        ig.scale(AssetBaker.HIDPI_SCALE, AssetBaker.HIDPI_SCALE);
        ig.translate(pad, pad);

        if (custom != null) {
            ig.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            ig.drawImage(custom, 0, 0, (int) Math.round(inner), (int) Math.round(inner), null);
        } else {
            double unitScale = inner / 24.0;
            ig.scale(unitScale, unitScale);
            paintProceduralItem(ig, elem.material());
        }
        ig.dispose();

        // 3. Optional 4-frame animated purple-violet enchantment glint sweep
        if (elem.glint() && glintFrame >= 0) {
            double progress = (glintFrame + 0.5) / GLINT_FRAMES;
            Graphics2D gg = (Graphics2D) g.create();
            gg.scale(AssetBaker.HIDPI_SCALE, AssetBaker.HIDPI_SCALE);
            int r = Math.max(2, size / 5);
            gg.setClip(new RoundRectangle2D.Double(1, 1, size - 2, size - 2, r * 2.0, r * 2.0));
            double cx = -size * 0.3 + progress * (size * 1.6);
            double band = Math.max(6.0, size * 0.32);
            Polygon streak = new Polygon(
                    new int[]{
                            (int) Math.round(cx - band * 0.5),
                            (int) Math.round(cx + band * 0.5),
                            (int) Math.round(cx + band * 0.5 - size * 0.65),
                            (int) Math.round(cx - band * 0.5 - size * 0.65)
                    },
                    new int[]{ 0, 0, size, size },
                    4
            );
            gg.setPaint(new GradientPaint(
                    (float) (cx - band * 0.5), 0f, new Color(192, 132, 252, 0),
                    (float) cx, size * 0.5f, new Color(233, 213, 255, 118),
                    true
            ));
            gg.fillPolygon(streak);
            gg.dispose();
        }

        AssetBaker.ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    private BufferedImage loadCustomTexture(UiElement.ItemIconElement elem) {
        String[] candidates = elem.customTexture() != null && !elem.customTexture().isBlank()
                ? new String[]{ elem.customTexture(), "items/" + elem.material() + ".png" }
                : new String[]{ "items/" + elem.material() + ".png" };
        for (String rel : candidates) {
            try {
                Path root = imagesDir.toAbsolutePath().normalize();
                Path resolved = root.resolve(rel).normalize();
                if (resolved.startsWith(root) && Files.isRegularFile(resolved)) {
                    BufferedImage loaded = ImageIO.read(resolved.toFile());
                    if (loaded != null) {
                        return loaded;
                    }
                }
            } catch (IOException ex) {
                logger.warning("Failed to load custom item texture '" + rel + "': " + ex.getMessage());
            }
        }
        return null;
    }

    private static void paintProceduralItem(Graphics2D g, String rawMat) {
        String mat = rawMat == null ? "diamond_sword" : rawMat.trim().toLowerCase(Locale.ROOT);
        Color outline = new Color(12, 18, 32, 240);

        switch (mat) {
            case "diamond_sword", "netherite_sword" -> {
                boolean neth = mat.startsWith("netherite");
                Color hi = neth ? new Color(148, 138, 158) : new Color(165, 243, 252);
                Color lo = neth ? new Color(68, 60, 78) : new Color(6, 182, 212);
                Color guard = neth ? new Color(192, 132, 252) : new Color(56, 189, 248);
                Polygon blade = new Polygon(new int[]{20, 22, 10, 8}, new int[]{2, 4, 16, 14}, 4);
                g.setPaint(new GradientPaint(21, 3, hi, 9, 15, lo));
                g.fill(blade);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(blade);
                g.setColor(guard);
                g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(6, 12, 12, 18));
                g.setColor(new Color(146, 64, 14));
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(8, 16, 4, 20));
                g.setColor(neth ? new Color(216, 180, 254) : new Color(253, 224, 71));
                g.fill(new Ellipse2D.Double(2.3, 18.3, 3.6, 3.6));
            }
            case "diamond_pickaxe" -> {
                g.setColor(new Color(146, 64, 14));
                g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(5, 19, 17, 7));
                Path2D head = new Path2D.Double();
                head.moveTo(6, 4);
                head.quadTo(16, 3, 20, 18);
                head.lineTo(17, 17);
                head.quadTo(14, 7, 7, 7);
                head.closePath();
                g.setPaint(new GradientPaint(8, 4, new Color(165, 243, 252), 19, 17, new Color(8, 145, 178)));
                g.fill(head);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(head);
            }
            case "diamond" -> {
                Polygon gem = new Polygon(new int[]{12, 20, 17, 12, 7, 4}, new int[]{3, 9, 18, 21, 18, 9}, 6);
                g.setPaint(new GradientPaint(6, 4, new Color(207, 250, 254), 18, 20, new Color(6, 182, 212)));
                g.fill(gem);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(gem);
                g.setColor(new Color(255, 255, 255, 185));
                g.fillPolygon(new int[]{12, 16, 12, 8}, new int[]{6, 10, 13, 10}, 4);
            }
            case "emerald" -> {
                Polygon em = new Polygon(new int[]{12, 19, 19, 12, 5, 5}, new int[]{3, 7, 17, 21, 17, 7}, 6);
                g.setPaint(new GradientPaint(6, 4, new Color(167, 243, 208), 18, 20, new Color(5, 150, 105)));
                g.fill(em);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(em);
                g.setColor(new Color(236, 253, 245, 180));
                g.fill(new Rectangle2D.Double(9, 7, 6, 9));
            }
            case "gold_ingot" -> {
                // Isometric 3D Minecraft gold bar (top face, front bevel, side face)
                Polygon top = new Polygon(new int[]{8, 17, 21, 11}, new int[]{6, 6, 10, 12}, 4);
                Polygon sideL = new Polygon(new int[]{3, 8, 11, 5}, new int[]{13, 6, 12, 18}, 4);
                Polygon front = new Polygon(new int[]{5, 11, 21, 16}, new int[]{18, 12, 10, 18}, 4);
                g.setPaint(new GradientPaint(8, 6, new Color(254, 249, 195), 20, 12, new Color(250, 204, 21)));
                g.fill(top);
                g.setPaint(new GradientPaint(3, 13, new Color(245, 158, 11), 11, 18, new Color(180, 83, 9)));
                g.fill(sideL);
                g.setPaint(new GradientPaint(5, 12, new Color(234, 179, 8), 20, 18, new Color(161, 98, 7)));
                g.fill(front);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(top);
                g.draw(sideL);
                g.draw(front);
                g.setColor(new Color(255, 255, 255, 200));
                g.draw(new Line2D.Double(9.5, 7.8, 16.5, 7.8));
            }
            case "golden_apple" -> {
                // Authentic indented apple silhouette with golden glow & leaf
                Path2D apple = new Path2D.Double();
                apple.moveTo(12, 8.2);
                apple.curveTo(9, 5.2, 4, 6.8, 4.2, 12.5);
                apple.curveTo(4.4, 18.2, 8.2, 21, 12, 19.6);
                apple.curveTo(15.8, 21, 19.6, 18.2, 19.8, 12.5);
                apple.curveTo(20, 6.8, 15, 5.2, 12, 8.2);
                apple.closePath();
                g.setPaint(new GradientPaint(6, 6, new Color(254, 249, 195), 19, 20, new Color(217, 119, 6)));
                g.fill(apple);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.15f));
                g.draw(apple);
                g.setColor(new Color(120, 53, 15));
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(12, 8.2, 13.4, 3.6));
                Path2D leaf = new Path2D.Double();
                leaf.moveTo(13, 5.2);
                leaf.quadTo(17.5, 2.5, 19, 5.5);
                leaf.quadTo(15.8, 7.2, 13, 5.2);
                g.setColor(new Color(74, 222, 128));
                g.fill(leaf);
                g.setColor(new Color(255, 255, 255, 195));
                g.fill(new Ellipse2D.Double(6.8, 9.5, 3.0, 5.2));
            }
            case "enchanted_book" -> {
                // Tilted isometric enchanted grimoire with parchment pages & gold clasps
                Polygon cover = new Polygon(new int[]{4, 14, 21, 11}, new int[]{9, 3, 12, 19}, 4);
                Polygon pages = new Polygon(new int[]{4, 11, 11, 4}, new int[]{9, 19, 22, 12}, 4);
                Polygon edge = new Polygon(new int[]{11, 21, 21, 11}, new int[]{19, 12, 15, 22}, 4);
                g.setColor(new Color(254, 243, 199));
                g.fill(pages);
                g.setColor(new Color(226, 209, 165));
                g.fill(edge);
                g.setPaint(new GradientPaint(5, 4, new Color(192, 132, 252), 20, 18, new Color(88, 28, 135)));
                g.fill(cover);
                g.setColor(new Color(250, 204, 21));
                g.setStroke(new BasicStroke(1.6f));
                g.draw(new Line2D.Double(9, 11, 16, 7));
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(cover);
                g.draw(pages);
                g.draw(edge);
            }
            case "potion", "experience_bottle" -> {
                boolean xp = mat.equals("experience_bottle");
                g.setColor(new Color(180, 130, 80));
                g.fill(new Rectangle2D.Double(9.5, 3, 5, 3));
                Ellipse2D flask = new Ellipse2D.Double(5, 8, 14, 13);
                g.setPaint(xp
                        ? new GradientPaint(6, 8, new Color(190, 242, 100), 18, 20, new Color(22, 163, 74))
                        : new GradientPaint(6, 8, new Color(244, 114, 182), 18, 20, new Color(225, 29, 72)));
                g.fill(flask);
                g.setColor(new Color(226, 232, 240));
                g.setStroke(new BasicStroke(1.4f));
                g.draw(flask);
                g.draw(new Rectangle2D.Double(9, 5.5, 6, 3));
                g.setColor(new Color(255, 255, 255, 170));
                g.fill(new Ellipse2D.Double(7.5, 11, 3, 4.5));
            }
            case "ender_pearl" -> {
                Ellipse2D orb = new Ellipse2D.Double(4, 4, 16, 16);
                g.setPaint(new GradientPaint(6, 5, new Color(94, 234, 212), 19, 19, new Color(15, 118, 110)));
                g.fill(orb);
                g.setColor(new Color(4, 47, 46));
                g.fill(new Ellipse2D.Double(8.5, 8.5, 7, 7));
                g.setColor(new Color(153, 246, 228, 210));
                g.fill(new Ellipse2D.Double(7, 6.5, 3.2, 3.2));
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(orb);
            }
            case "nether_star" -> {
                Path2D star = buildStar(12, 12, 10, 3.8, 4);
                g.setPaint(new GradientPaint(12, 2, Color.WHITE, 12, 22, new Color(196, 181, 253)));
                g.fill(star);
                g.setColor(new Color(124, 58, 237));
                g.setStroke(new BasicStroke(1.2f));
                g.draw(star);
                g.setColor(new Color(254, 249, 195));
                g.fill(new Ellipse2D.Double(9.5, 9.5, 5, 5));
            }
            case "chest" -> {
                RoundRectangle2D box = new RoundRectangle2D.Double(3, 5, 18, 15, 2.5, 2.5);
                g.setPaint(new GradientPaint(12, 5, new Color(180, 105, 46), 12, 20, new Color(120, 62, 22)));
                g.fill(box);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.5f));
                g.draw(box);
                g.draw(new Line2D.Double(3, 11, 21, 11));
                g.setColor(new Color(250, 204, 21));
                g.fill(new RoundRectangle2D.Double(10, 9.5, 4, 4.5, 1, 1));
            }
            case "shield" -> {
                Path2D sh = new Path2D.Double();
                sh.moveTo(12, 2.5);
                sh.lineTo(20, 5.5);
                sh.lineTo(19, 14);
                sh.curveTo(18, 18, 14.5, 20.2, 12, 21.5);
                sh.curveTo(9.5, 20.2, 6, 18, 5, 14);
                sh.lineTo(4, 5.5);
                sh.closePath();
                g.setPaint(new GradientPaint(4, 4, new Color(96, 165, 250), 20, 20, new Color(30, 64, 175)));
                g.fill(sh);
                g.setColor(new Color(226, 232, 240));
                g.setStroke(new BasicStroke(1.7f));
                g.draw(sh);
            }
            case "bow" -> {
                // Curved composite bow with taut bowstring & notched diamond-tipped arrow
                g.setColor(new Color(226, 232, 240, 220));
                g.setStroke(new BasicStroke(1.0f));
                g.draw(new Line2D.Double(6, 5, 19, 18));
                g.setColor(new Color(180, 105, 46));
                g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Arc2D.Double(3, 3, 18, 18, -35, 160, Arc2D.OPEN));
                g.setColor(new Color(217, 179, 130));
                g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(6, 18, 18, 6));
                g.setColor(new Color(125, 211, 252));
                g.fillPolygon(new int[]{20, 15, 18}, new int[]{4, 6, 9}, 3);
            }
            case "totem_of_undying" -> {
                RoundRectangle2D body = new RoundRectangle2D.Double(7, 4, 10, 16, 3, 3);
                g.setPaint(new GradientPaint(12, 4, new Color(254, 240, 138), 12, 20, new Color(217, 119, 6)));
                g.fill(body);
                g.fill(new RoundRectangle2D.Double(3, 9, 18, 4.5, 2, 2));
                g.setColor(new Color(16, 185, 129));
                g.fill(new Rectangle2D.Double(9, 7.5, 2, 2));
                g.fill(new Rectangle2D.Double(13, 7.5, 2, 2));
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.1f));
                g.draw(body);
            }
            case "compass" -> {
                Ellipse2D rim = new Ellipse2D.Double(3, 3, 18, 18);
                g.setColor(new Color(15, 23, 42));
                g.fill(rim);
                g.setColor(new Color(203, 213, 225));
                g.setStroke(new BasicStroke(1.8f));
                g.draw(rim);
                g.setColor(new Color(239, 68, 68));
                g.fillPolygon(new int[]{12, 15, 9}, new int[]{5, 12, 12}, 3);
                g.setColor(new Color(241, 245, 249));
                g.fillPolygon(new int[]{9, 15, 12}, new int[]{12, 12, 19}, 3);
            }
            case "trident" -> {
                g.setColor(new Color(45, 212, 191));
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(5, 19, 17, 7));
                g.draw(new Line2D.Double(12, 6, 16, 2));
                g.draw(new Line2D.Double(16, 7, 21, 3));
                g.draw(new Line2D.Double(18, 12, 22, 8));
            }
            case "amethyst_shard" -> {
                Polygon crystal = new Polygon(new int[]{15, 20, 14, 7, 5, 10}, new int[]{3, 9, 20, 21, 15, 7}, 6);
                g.setPaint(new GradientPaint(6, 4, new Color(233, 213, 255), 18, 20, new Color(126, 34, 206)));
                g.fill(crystal);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(crystal);
            }
            case "cooked_beef" -> {
                Ellipse2D steak = new Ellipse2D.Double(3, 6, 18, 12);
                g.setPaint(new GradientPaint(4, 6, new Color(180, 83, 9), 20, 18, new Color(120, 53, 15)));
                g.fill(steak);
                g.setColor(new Color(254, 215, 170));
                g.setStroke(new BasicStroke(1.5f));
                g.draw(new Line2D.Double(7, 10, 13, 14));
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(steak);
            }
            default -> {
                // Shimmering crystal fallback tinted deterministically from material name
                int h = Math.abs(mat.hashCode());
                Color c1 = Color.getHSBColor((h % 360) / 360f, 0.65f, 0.96f);
                Color c2 = Color.getHSBColor(((h + 35) % 360) / 360f, 0.78f, 0.65f);
                Polygon gem = new Polygon(new int[]{12, 19, 16, 12, 8, 5}, new int[]{3, 9, 18, 21, 18, 9}, 6);
                g.setPaint(new GradientPaint(5, 4, c1, 19, 20, c2));
                g.fill(gem);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(gem);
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
