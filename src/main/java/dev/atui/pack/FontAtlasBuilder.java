package dev.atui.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.key.Key;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Generates shared bitmap font atlases (full ASCII + Vietnamese Unicode + common UI symbols)
 * via Java2D and emits lightweight multi-ascent JSON descriptors sharing the exact same PNG.
 */
public final class FontAtlasBuilder {

    /**
     * Curated glyph table: Printable ASCII + full Vietnamese precomposed Latin diacritics + UI icons.
     */
    private static final String CHARSET =
            "!\"#$%&'()*+,-./0123456789:;<=>?@"
            + "ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`"
            + "abcdefghijklmnopqrstuvwxyz{|}~"
            + "ÀÁÂÃÈÉÊÌÍÒÓÔÕÙÚÝàáâãèéêìíòóôõùúý"
            + "ĂăĐđĨĩŨũƠơƯư"
            + "ẠạẢảẤấẦầẨẩẪẫẬậẮắẰằẲẳẴẵẶặ"
            + "ẸẹẺẻẼẽẾếỀềỂểỄễỆệỈỉỊị"
            + "ỌọỎỏỐốỒồỔổỖỗỘộỚớỜờỞởỠỡỢợ"
            + "ỤụỦủỨứỪừỬửỮữỰựỲỳỴỵỶỷỸỹ"
            + "•·★☆♥♦♣♠✓✗✕✖➜➔→←↑↓▸▾◆◇■□●○⚡⚔✦°§";

    private static final int GRID_COLS = 16;
    private static final int SUPERSAMPLE = 2;

    private final Logger logger;
    private final Path fontsDir;
    private final Map<String, Font> customFonts = new HashMap<>();

    public FontAtlasBuilder(Logger logger, Path fontsDir) {
        this.logger = logger;
        this.fontsDir = fontsDir;
        loadCustomFonts();
    }

    public record BakedFontAtlas(
            String familyKey,
            int fontSize,
            String textureResourcePath,
            String textureFileInZip,
            BufferedImage atlasImage,
            String[] rows,
            int spaceAdvance,
            Map<Character, Integer> charAdvances
    ) {
        public int measure(String text) {
            if (text == null || text.isEmpty()) {
                return 0;
            }
            int total = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == ' ') {
                    total += spaceAdvance;
                } else if (VectorIconBaker.isIconChar(c)) {
                    total += fontSize + 1;
                } else {
                    total += charAdvances.getOrDefault(c, Math.max(4, fontSize / 2));
                }
            }
            return total;
        }

        public JsonObject buildVariantJson(int ascent) {
            int clampedAscent = Math.min(fontSize, ascent);

            JsonObject spaceAdvances = new JsonObject();
            spaceAdvances.addProperty(" ", spaceAdvance);
            JsonObject spaceProvider = new JsonObject();
            spaceProvider.addProperty("type", "space");
            spaceProvider.add("advances", spaceAdvances);

            JsonArray charsArray = new JsonArray();
            for (String row : rows) {
                charsArray.add(row);
            }

            JsonObject bitmapProvider = new JsonObject();
            bitmapProvider.addProperty("type", "bitmap");
            bitmapProvider.addProperty("file", textureResourcePath);
            bitmapProvider.addProperty("height", fontSize);
            bitmapProvider.addProperty("ascent", clampedAscent);
            bitmapProvider.add("chars", charsArray);

            // Embedded crisp multi-color HiDPI inline vector icons sharing the same ascent & size
            JsonArray iconChars = new JsonArray();
            for (String iconRow : VectorIconBaker.bitmapRows()) {
                iconChars.add(iconRow);
            }
            JsonObject iconProvider = new JsonObject();
            iconProvider.addProperty("type", "bitmap");
            iconProvider.addProperty("file", VectorIconBaker.ICON_TEXTURE_RES);
            iconProvider.addProperty("height", fontSize);
            iconProvider.addProperty("ascent", clampedAscent);
            iconProvider.add("chars", iconChars);

            JsonArray providers = new JsonArray();
            providers.add(spaceProvider);
            providers.add(bitmapProvider);
            providers.add(iconProvider);

            JsonObject root = new JsonObject();
            root.add("providers", providers);
            return root;
        }
    }

    public record FontVariantKey(String familyKey, int fontSize, int ascent) {
        public Key adventureFontKey() {
            String ascentTag = ascent >= 0 ? "p" + ascent : "n" + Math.abs(ascent);
            return Key.key("atui", "t_" + familyKey + "_" + fontSize + "_" + ascentTag);
        }

        public String zipEntryPath() {
            String ascentTag = ascent >= 0 ? "p" + ascent : "n" + Math.abs(ascent);
            return "assets/atui/font/t_" + familyKey + "_" + fontSize + "_" + ascentTag + ".json";
        }
    }

    private void loadCustomFonts() {
        if (!Files.exists(fontsDir)) {
            return;
        }
        try (var stream = Files.list(fontsDir)) {
            stream.filter(Files::isRegularFile).forEach(file -> {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                if (name.endsWith(".ttf") || name.endsWith(".otf")) {
                    try {
                        Font font = Font.createFont(Font.TRUETYPE_FONT, file.toFile());
                        String stem = sanitize(name.substring(0, name.lastIndexOf('.')));
                        customFonts.put(stem, font);
                    } catch (FontFormatException | IOException ex) {
                        logger.warning("Could not load custom font " + file.getFileName() + ": " + ex.getMessage());
                    }
                }
            });
        } catch (IOException ex) {
            logger.warning("Could not list fonts directory: " + ex.getMessage());
        }
    }

    public static String sanitize(String fontName) {
        if (fontName == null || fontName.isBlank()) {
            return "sansserif";
        }
        return fontName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }

    public BakedFontAtlas buildAtlas(String fontName, int fontSize) {
        String familyKey = sanitize(fontName);
        int cellH = fontSize * SUPERSAMPLE;
        int cellW = Math.max(cellH, (int) Math.ceil(fontSize * 1.35 * SUPERSAMPLE));

        int totalChars = CHARSET.length();
        int gridRows = (totalChars + GRID_COLS - 1) / GRID_COLS;
        int imgW = GRID_COLS * cellW;
        int imgH = gridRows * cellH;

        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);

        Font base = resolveFont(fontName, familyKey);
        float drawPt = Math.max(8f, cellH * 0.78f);
        Font sized = base.deriveFont(Font.PLAIN, drawPt);
        g.setFont(sized);
        g.setColor(Color.WHITE);

        FontMetrics fm = g.getFontMetrics(sized);
        int baselineY = Math.min(cellH - 2, Math.max(fm.getAscent(), (cellH - fm.getHeight()) / 2 + fm.getAscent()));

        String[] rows = new String[gridRows];
        Map<Character, Integer> advances = new LinkedHashMap<>();
        double scale = (double) fontSize / cellH;

        for (int row = 0; row < gridRows; row++) {
            StringBuilder rowBuilder = new StringBuilder(GRID_COLS);
            for (int col = 0; col < GRID_COLS; col++) {
                int idx = row * GRID_COLS + col;
                if (idx >= totalChars) {
                    rowBuilder.append('\u0000');
                    continue;
                }
                char c = CHARSET.charAt(idx);
                rowBuilder.append(c);

                int cellX = col * cellW;
                int cellY = row * cellH;
                Font glyphFont = sized.canDisplay(c)
                        ? sized
                        : new Font(Font.SANS_SERIF, Font.PLAIN, Math.round(drawPt));
                g.setFont(glyphFont);
                g.drawString(String.valueOf(c), cellX + 1, cellY + baselineY);

                int actualPixelWidth = scanActualGlyphWidth(img, cellX, cellY, cellW, cellH);
                int mcAdvance = (int) (0.5 + actualPixelWidth * scale) + 1;
                advances.put(c, Math.max(2, mcAdvance));
            }
            rows[row] = rowBuilder.toString();
        }
        g.dispose();

        int spaceAdvance = Math.max(3, (int) Math.round(fontSize * 0.42));
        String texRes = "atui:font/atlas_" + familyKey + "_" + fontSize + ".png";
        String texZip = "assets/atui/textures/font/atlas_" + familyKey + "_" + fontSize + ".png";

        return new BakedFontAtlas(familyKey, fontSize, texRes, texZip, img, rows, spaceAdvance, advances);
    }

    private Font resolveFont(String originalName, String familyKey) {
        Font custom = customFonts.get(familyKey);
        if (custom != null) {
            return custom;
        }
        if (originalName != null && !originalName.isBlank()) {
            return new Font(originalName, Font.PLAIN, 16);
        }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 16);
    }

    /**
     * Mirrors Minecraft's {@code BitmapProvider#getActualGlyphWidth}: finds the rightmost
     * column containing any pixel with non-zero alpha inside the character cell.
     */
    public static int scanActualGlyphWidth(BufferedImage img, int startX, int startY, int cellW, int cellH) {
        for (int x = cellW - 1; x >= 0; x--) {
            for (int y = 0; y < cellH; y++) {
                int argb = img.getRGB(startX + x, startY + y);
                if (((argb >>> 24) & 0xFF) != 0) {
                    return x + 1;
                }
            }
        }
        return 1;
    }

    /**
     * Sanitizes any runtime string so unsupported characters fall back gracefully to '?' or space.
     */
    public static String filterSupported(String text, Set<Character> supportedChars) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || supportedChars.contains(c) || VectorIconBaker.isIconChar(c)) {
                sb.append(c);
            } else if (c == '\t') {
                sb.append("  ");
            } else {
                sb.append('?');
            }
        }
        return sb.toString();
    }
}
