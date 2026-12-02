package dev.atui.model;

import java.util.Locale;

/**
 * Procedural surface & border aesthetic presets rendered at HiDPI 2x by {@code AssetBaker}.
 */
public enum UiStyle {
    /** Clean dark/gradient card with subtle top inner sheen and soft drop shadow. */
    MODERN,
    /** Translucent frosted glass with diagonal upper sheen and bright top rim highlight. */
    GLASS,
    /** Cyberpunk / synthwave frame with multi-ring outer & inner neon bloom glow. */
    NEON,
    /** Medieval / fantasy RPG bevelled metallic double border with ornate 4-corner accents. */
    RPG,
    /** Crisp non-antialiased Minecraft pixel-art notched frame with 2-tone bevel lighting. */
    PIXEL;

    public static UiStyle parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return MODERN;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "GLASS", "FROST", "GLASSMORPHISM" -> GLASS;
            case "NEON", "GLOW", "CYBER" -> NEON;
            case "RPG", "FANTASY", "GOLD", "BEVEL" -> RPG;
            case "PIXEL", "MINECRAFT", "RETRO" -> PIXEL;
            default -> MODERN;
        };
    }

    /**
     * When a player switches a HUD to a theme explicitly named after a visual style
     * ({@code glass}, {@code neon}, {@code rpg}, {@code pixel}), automatically elevates
     * the element's surface style to match that theme's aesthetic.
     */
    public static UiStyle forTheme(String themeName, UiStyle baseStyle) {
        if (themeName == null || themeName.isBlank()) {
            return baseStyle == null ? MODERN : baseStyle;
        }
        return switch (themeName.trim().toLowerCase(Locale.ROOT)) {
            case "glass" -> GLASS;
            case "neon" -> NEON;
            case "rpg" -> RPG;
            case "pixel" -> PIXEL;
            default -> baseStyle == null ? MODERN : baseStyle;
        };
    }
}
