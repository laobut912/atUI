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
 * Bakes crisp HiDPI (2x supersampled) Minecraft item &amp; live equipment icons for {@link UiElement.ItemIconElement}
 * with iOS 26 Clear Liquid Glass squircle slot framing, 4-frame animated enchantment glint,
 * full armor-tier procedural artwork (Netherite / Diamond / Golden / Iron / Leather),
 * and frosted glass silhouette placeholders for empty equipment slots.
 */
public final class ItemIconBaker {

    public static final int GLINT_FRAMES = 4;

    public static final List<String> BUILTIN_MATERIALS = List.of(
            "diamond_sword", "netherite_sword", "diamond_pickaxe", "diamond", "emerald",
            "gold_ingot", "golden_apple", "enchanted_book", "potion", "experience_bottle",
            "ender_pearl", "nether_star", "chest", "shield", "bow",
            "totem_of_undying", "compass", "trident", "amethyst_shard", "cooked_beef"
    );

    /**
     * Compact shared catalog of representative icons baked once per unique {@code (size, ascent, slotFrame)}
     * pool when a page uses {@code slot: helmet|chestplate|leggings|boots|hand|offhand|0..35}.
     */
    public static final List<String> LIVE_CATALOG_KEYS = List.of(
            // Frosted empty slot silhouettes (never glinted)
            "empty_helmet", "empty_chestplate", "empty_leggings", "empty_boots",
            "empty_hand", "empty_offhand", "empty_slot",
            // Full Armor sets (5 tiers x 4 pieces + Elytra)
            "netherite_helmet", "netherite_chestplate", "netherite_leggings", "netherite_boots",
            "diamond_helmet", "diamond_chestplate", "diamond_leggings", "diamond_boots",
            "golden_helmet", "golden_chestplate", "golden_leggings", "golden_boots",
            "iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots",
            "leather_helmet", "leather_chestplate", "leather_leggings", "leather_boots",
            "elytra",
            // Weapons, Tools & Combat / Utility items
            "netherite_sword", "diamond_sword", "iron_sword", "golden_sword",
            "netherite_axe", "diamond_axe", "diamond_pickaxe", "mace",
            "bow", "crossbow", "trident", "shield", "totem_of_undying",
            "golden_apple", "ender_pearl", "potion", "experience_bottle",
            "diamond", "emerald", "gold_ingot", "nether_star", "cooked_beef", "generic_item"
    );

    private final Logger logger;
    private final Path imagesDir;

    public ItemIconBaker(Logger logger, Path imagesDir) {
        this.logger = logger;
        this.imagesDir = imagesDir;
    }

    public static boolean isEmptySlotKey(String key) {
        return key != null && key.startsWith("empty_");
    }

    /**
     * Maps any live Bukkit {@code Material} name (or {@code null}/{@code "air"} when empty)
     * onto the closest crisp HiDPI icon key in {@link #LIVE_CATALOG_KEYS}.
     */
    public static String resolveLiveCatalogKey(String rawMaterialName, String slotSpec) {
        if (rawMaterialName == null || rawMaterialName.isBlank()
                || rawMaterialName.equalsIgnoreCase("air")
                || rawMaterialName.equalsIgnoreCase("cave_air")
                || rawMaterialName.equalsIgnoreCase("void_air")) {
            if (slotSpec == null) return "empty_slot";
            return switch (slotSpec.trim().toLowerCase(Locale.ROOT)) {
                case "helmet", "head" -> "empty_helmet";
                case "chestplate", "chest" -> "empty_chestplate";
                case "leggings", "legs" -> "empty_leggings";
                case "boots", "feet" -> "empty_boots";
                case "hand", "mainhand", "main_hand" -> "empty_hand";
                case "offhand", "off_hand" -> "empty_offhand";
                default -> "empty_slot";
            };
        }

        String m = rawMaterialName.trim().toLowerCase(Locale.ROOT);
        if (LIVE_CATALOG_KEYS.contains(m)) {
            return m;
        }

        // Armor piece family normalization (chainmail, copper, turtle -> closest visual tier)
        if (m.endsWith("_helmet") || m.equals("turtle_helmet")) {
            return mapTierPrefix(m) + "_helmet";
        }
        if (m.endsWith("_chestplate")) {
            return mapTierPrefix(m) + "_chestplate";
        }
        if (m.endsWith("_leggings")) {
            return mapTierPrefix(m) + "_leggings";
        }
        if (m.endsWith("_boots")) {
            return mapTierPrefix(m) + "_boots";
        }

        // Weapons & tools family normalization
        if (m.endsWith("_sword")) {
            String tier = mapWeaponTier(m);
            return tier + "_sword";
        }
        if (m.endsWith("_axe") && !m.endsWith("_pickaxe")) {
            return m.startsWith("netherite") ? "netherite_axe" : "diamond_axe";
        }
        if (m.endsWith("_pickaxe") || m.endsWith("_shovel") || m.endsWith("_hoe")) {
            return "diamond_pickaxe";
        }
        if (m.contains("golden_apple") || m.equals("apple") || m.equals("golden_carrot")) {
            return "golden_apple";
        }
        if (m.contains("potion") || m.equals("honey_bottle") || m.equals("dragon_breath")) {
            return "potion";
        }
        if (m.equals("enchanted_book") || m.equals("book") || m.equals("writable_book") || m.equals("written_book")) {
            return "generic_item";
        }
        if (m.contains("beef") || m.contains("porkchop") || m.contains("mutton") || m.contains("chicken") || m.equals("bread")) {
            return "cooked_beef";
        }
        if (m.contains("pearl") || m.contains("eye")) {
            return "ender_pearl";
        }
        if (m.contains("ingot")) {
            return "gold_ingot";
        }
        return "generic_item";
    }

    private static String mapTierPrefix(String m) {
        if (m.startsWith("netherite")) return "netherite";
        if (m.startsWith("diamond")) return "diamond";
        if (m.startsWith("golden") || m.startsWith("gold")) return "golden";
        if (m.startsWith("iron") || m.startsWith("chainmail")) return "iron";
        return "leather";
    }

    private static String mapWeaponTier(String m) {
        if (m.startsWith("netherite")) return "netherite";
        if (m.startsWith("diamond")) return "diamond";
        if (m.startsWith("golden") || m.startsWith("gold")) return "golden";
        return "iron";
    }

    public BufferedImage bakeItemIcon(UiElement.ItemIconElement elem, int glintFrame) {
        return bakeCatalogIcon(elem.size(), elem.slotFrame(), elem.material(), elem.customTexture(), elem.glint(), glintFrame);
    }

    public BufferedImage bakeCatalogIcon(
            int size,
            boolean slotFrame,
            String materialKey,
            String customTexture,
            boolean glint,
            int glintFrame
    ) {
        int px = size * AssetBaker.HIDPI_SCALE;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        boolean emptySlot = isEmptySlotKey(materialKey);

        // 1. Optional iOS 26 Clear Liquid Glass squircle item slot behind the icon
        if (slotFrame) {
            UiColor fill1 = emptySlot ? new UiColor(0x5CFFFFFF) : (glint ? new UiColor(0x9AF5ECFF) : new UiColor(0x94FFFFFF));
            UiColor fill2 = emptySlot ? new UiColor(0x44E4EEF8) : (glint ? new UiColor(0x82E6DCFA) : new UiColor(0x7AE4EEF8));
            UiColor rim = glint ? new UiColor(0xFFD8B4FE) : new UiColor(0xFFFFFFFF);
            BufferedImage slot = AssetBaker.bakeLiquidGlassBox(
                    size, size,
                    fill1,
                    fill2,
                    rim,
                    1,
                    Math.max(4, size / 4),
                    !emptySlot,
                    glint,
                    -1.0
            );
            g.drawImage(slot, 0, 0, null);
        }

        // 2. Draw item artwork inside padded area (using 24x24 virtual coordinate space)
        double pad = slotFrame ? (size * 0.16) : (size * 0.04);
        double inner = Math.max(4.0, size - pad * 2.0);
        BufferedImage custom = emptySlot ? null : loadCustomTexture(materialKey, customTexture);

        Graphics2D ig = (Graphics2D) g.create();
        ig.scale(AssetBaker.HIDPI_SCALE, AssetBaker.HIDPI_SCALE);
        ig.translate(pad, pad);

        if (custom != null) {
            ig.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            ig.drawImage(custom, 0, 0, (int) Math.round(inner), (int) Math.round(inner), null);
        } else {
            double unitScale = inner / 24.0;
            ig.scale(unitScale, unitScale);
            paintProceduralItem(ig, materialKey);
        }
        ig.dispose();

        // 3. Optional 4-frame animated purple-violet enchantment glint sweep
        if (glint && glintFrame >= 0 && !emptySlot) {
            double progress = (glintFrame + 0.5) / GLINT_FRAMES;
            Graphics2D gg = (Graphics2D) g.create();
            gg.scale(AssetBaker.HIDPI_SCALE, AssetBaker.HIDPI_SCALE);
            int r = Math.max(3, size / 4);
            gg.setClip(AssetBaker.createSquircleShape(1, 1, size - 2, size - 2, r));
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
                    (float) cx, size * 0.5f, new Color(216, 180, 254, 128),
                    true
            ));
            gg.fillPolygon(streak);
            gg.dispose();
        }

        AssetBaker.ensureRightEdgeAnchor(img);
        g.dispose();
        return img;
    }

    private BufferedImage loadCustomTexture(String material, String customTexture) {
        String mat = material == null ? "diamond_sword" : material.trim().toLowerCase(Locale.ROOT);
        String[] candidates = customTexture != null && !customTexture.isBlank()
                ? new String[]{ customTexture, "items/" + mat + ".png" }
                : new String[]{ "items/" + mat + ".png" };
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
        Color outline = new Color(12, 18, 32, 238);

        // 0. Empty slot frosted glass silhouettes
        if (mat.startsWith("empty_")) {
            paintEmptySilhouette(g, mat);
            return;
        }

        // 1. Armor pieces (helmet, chestplate, leggings, boots across 5 material tiers)
        if (mat.endsWith("_helmet")) {
            paintHelmet(g, tierColors(mat), outline);
            return;
        }
        if (mat.endsWith("_chestplate")) {
            paintChestplate(g, tierColors(mat), outline);
            return;
        }
        if (mat.endsWith("_leggings")) {
            paintLeggings(g, tierColors(mat), outline);
            return;
        }
        if (mat.endsWith("_boots")) {
            paintBoots(g, tierColors(mat), outline);
            return;
        }

        switch (mat) {
            case "diamond_sword", "netherite_sword", "iron_sword", "golden_sword" -> {
                Color[] tc = tierColors(mat);
                Polygon blade = new Polygon(new int[]{20, 22, 10, 8}, new int[]{2, 4, 16, 14}, 4);
                g.setPaint(new GradientPaint(21, 3, tc[0], 9, 15, tc[1]));
                g.fill(blade);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(blade);
                g.setColor(tc[2]);
                g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(6, 12, 12, 18));
                g.setColor(new Color(146, 64, 14));
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(8, 16, 4, 20));
                g.setColor(tc[0]);
                g.fill(new Ellipse2D.Double(2.3, 18.3, 3.6, 3.6));
            }
            case "diamond_axe", "netherite_axe" -> {
                Color[] tc = tierColors(mat);
                g.setColor(new Color(146, 64, 14));
                g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(5, 19, 18, 6));
                Path2D head = new Path2D.Double();
                head.moveTo(12, 4);
                head.quadTo(20, 3, 21, 11);
                head.quadTo(16, 13, 13, 9);
                head.closePath();
                g.setPaint(new GradientPaint(12, 4, tc[0], 20, 12, tc[1]));
                g.fill(head);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.15f));
                g.draw(head);
            }
            case "mace" -> {
                g.setColor(new Color(100, 116, 139));
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(5, 19, 15, 9));
                RoundRectangle2D core = new RoundRectangle2D.Double(11, 3, 10, 10, 3, 3);
                g.setPaint(new GradientPaint(11, 3, new Color(226, 232, 240), 21, 13, new Color(71, 85, 105)));
                g.fill(core);
                g.setColor(new Color(56, 189, 248));
                g.fill(new Rectangle2D.Double(14.5, 6.5, 3, 3));
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(core);
            }
            case "elytra" -> {
                Path2D wingL = new Path2D.Double();
                wingL.moveTo(12, 4);
                wingL.curveTo(6, 5, 3, 12, 5, 20);
                wingL.quadTo(10, 18, 11.5, 10);
                wingL.closePath();
                Path2D wingR = new Path2D.Double();
                wingR.moveTo(12, 4);
                wingR.curveTo(18, 5, 21, 12, 19, 20);
                wingR.quadTo(14, 18, 12.5, 10);
                wingR.closePath();
                g.setPaint(new GradientPaint(4, 4, new Color(203, 213, 225), 20, 20, new Color(100, 116, 139)));
                g.fill(wingL);
                g.fill(wingR);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.15f));
                g.draw(wingL);
                g.draw(wingR);
            }
            case "crossbow" -> {
                g.setColor(new Color(146, 64, 14));
                g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(5, 19, 18, 6));
                g.setColor(new Color(71, 85, 105));
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Arc2D.Double(5, 3, 16, 16, 15, 150, Arc2D.OPEN));
                g.setColor(new Color(56, 189, 248));
                g.fillPolygon(new int[]{20, 15, 18}, new int[]{4, 6, 9}, 3);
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
                int h = Math.abs(mat.hashCode());
                Color c1 = Color.getHSBColor((h % 360) / 360f, 0.58f, 0.96f);
                Color c2 = Color.getHSBColor(((h + 35) % 360) / 360f, 0.75f, 0.68f);
                Polygon gem = new Polygon(new int[]{12, 19, 16, 12, 8, 5}, new int[]{3, 9, 18, 21, 18, 9}, 6);
                g.setPaint(new GradientPaint(5, 4, c1, 19, 20, c2));
                g.fill(gem);
                g.setColor(outline);
                g.setStroke(new BasicStroke(1.2f));
                g.draw(gem);
            }
        }
    }

    private static Color[] tierColors(String mat) {
        if (mat.startsWith("netherite")) {
            return new Color[]{ new Color(156, 142, 168), new Color(64, 56, 76), new Color(192, 132, 252) };
        }
        if (mat.startsWith("diamond")) {
            return new Color[]{ new Color(165, 243, 252), new Color(6, 182, 212), new Color(56, 189, 248) };
        }
        if (mat.startsWith("golden")) {
            return new Color[]{ new Color(254, 240, 138), new Color(217, 119, 6), new Color(250, 204, 21) };
        }
        if (mat.startsWith("leather")) {
            return new Color[]{ new Color(217, 148, 96), new Color(146, 64, 14), new Color(180, 83, 9) };
        }
        // Iron / Chainmail default
        return new Color[]{ new Color(241, 245, 249), new Color(100, 116, 139), new Color(148, 163, 184) };
    }

    private static void paintHelmet(Graphics2D g, Color[] tc, Color outline) {
        Path2D helm = new Path2D.Double();
        helm.moveTo(4, 16);
        helm.lineTo(4, 10);
        helm.curveTo(4, 4.5, 20, 4.5, 20, 10);
        helm.lineTo(20, 16);
        helm.lineTo(16, 17);
        helm.lineTo(15.5, 12);
        helm.lineTo(8.5, 12);
        helm.lineTo(8, 17);
        helm.closePath();
        g.setPaint(new GradientPaint(5, 5, tc[0], 19, 17, tc[1]));
        g.fill(helm);
        g.setColor(outline);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(helm);
        g.setColor(new Color(255, 255, 255, 155));
        g.draw(new Line2D.Double(8, 7.5, 15, 7.5));
    }

    private static void paintChestplate(Graphics2D g, Color[] tc, Color outline) {
        Path2D chest = new Path2D.Double();
        chest.moveTo(3, 6);
        chest.lineTo(8, 4);
        chest.quadTo(12, 8.5, 16, 4);
        chest.lineTo(21, 6);
        chest.lineTo(21, 12);
        chest.lineTo(18, 12);
        chest.lineTo(17.5, 20);
        chest.lineTo(6.5, 20);
        chest.lineTo(6, 12);
        chest.lineTo(3, 12);
        chest.closePath();
        g.setPaint(new GradientPaint(4, 4, tc[0], 20, 20, tc[1]));
        g.fill(chest);
        g.setColor(outline);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(chest);
        g.setColor(new Color(255, 255, 255, 140));
        g.draw(new Line2D.Double(9, 10, 15, 10));
    }

    private static void paintLeggings(Graphics2D g, Color[] tc, Color outline) {
        Path2D legs = new Path2D.Double();
        legs.moveTo(5.5, 4);
        legs.lineTo(18.5, 4);
        legs.lineTo(19, 20);
        legs.lineTo(14, 20);
        legs.lineTo(13, 11);
        legs.lineTo(11, 11);
        legs.lineTo(10, 20);
        legs.lineTo(5, 20);
        legs.closePath();
        g.setPaint(new GradientPaint(5, 4, tc[0], 19, 20, tc[1]));
        g.fill(legs);
        g.setColor(tc[2]);
        g.fill(new Rectangle2D.Double(6, 4.5, 12, 2.5));
        g.setColor(outline);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(legs);
    }

    private static void paintBoots(Graphics2D g, Color[] tc, Color outline) {
        Path2D left = new Path2D.Double();
        left.moveTo(4.5, 7);
        left.lineTo(9.5, 7);
        left.lineTo(9.5, 19);
        left.lineTo(2.5, 19);
        left.lineTo(2.5, 15.5);
        left.lineTo(4.5, 15);
        left.closePath();

        Path2D right = new Path2D.Double();
        right.moveTo(14.5, 7);
        right.lineTo(19.5, 7);
        right.lineTo(19.5, 15);
        right.lineTo(21.5, 15.5);
        right.lineTo(21.5, 19);
        right.lineTo(14.5, 19);
        right.closePath();

        g.setPaint(new GradientPaint(3, 7, tc[0], 21, 19, tc[1]));
        g.fill(left);
        g.fill(right);
        g.setColor(outline);
        g.setStroke(new BasicStroke(1.15f));
        g.draw(left);
        g.draw(right);
    }

    private static void paintEmptySilhouette(Graphics2D g, String emptyKey) {
        Color ghostFill = new Color(15, 23, 42, 34);
        Color ghostRim = new Color(15, 23, 42, 72);
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (emptyKey) {
            case "empty_helmet" -> {
                Arc2D dome = new Arc2D.Double(5, 6, 14, 13, 0, 180, Arc2D.CHORD);
                g.setColor(ghostFill);
                g.fill(dome);
                g.setColor(ghostRim);
                g.draw(dome);
            }
            case "empty_chestplate" -> {
                Polygon vest = new Polygon(new int[]{5, 9, 12, 15, 19, 17, 7}, new int[]{7, 5, 8, 5, 7, 19, 19}, 7);
                g.setColor(ghostFill);
                g.fill(vest);
                g.setColor(ghostRim);
                g.draw(vest);
            }
            case "empty_leggings" -> {
                Polygon pants = new Polygon(new int[]{6, 18, 18, 14, 12, 10, 6}, new int[]{5, 5, 19, 19, 11, 19, 19}, 7);
                g.setColor(ghostFill);
                g.fill(pants);
                g.setColor(ghostRim);
                g.draw(pants);
            }
            case "empty_boots" -> {
                g.setColor(ghostFill);
                g.fill(new RoundRectangle2D.Double(4, 9, 6, 9, 2, 2));
                g.fill(new RoundRectangle2D.Double(14, 9, 6, 9, 2, 2));
                g.setColor(ghostRim);
                g.draw(new RoundRectangle2D.Double(4, 9, 6, 9, 2, 2));
                g.draw(new RoundRectangle2D.Double(14, 9, 6, 9, 2, 2));
            }
            case "empty_offhand" -> {
                Path2D sh = new Path2D.Double();
                sh.moveTo(12, 4);
                sh.lineTo(19, 7);
                sh.lineTo(17.5, 15);
                sh.lineTo(12, 20);
                sh.lineTo(6.5, 15);
                sh.lineTo(5, 7);
                sh.closePath();
                g.setColor(ghostFill);
                g.fill(sh);
                g.setColor(ghostRim);
                g.draw(sh);
            }
            case "empty_hand" -> {
                g.setColor(ghostRim);
                g.draw(new Line2D.Double(6, 18, 18, 6));
                g.draw(new Line2D.Double(7, 13, 11, 17));
            }
            default -> {
                g.setColor(ghostRim);
                g.draw(new Ellipse2D.Double(7, 7, 10, 10));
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
