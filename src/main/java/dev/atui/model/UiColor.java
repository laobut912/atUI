package dev.atui.model;

import net.kyori.adventure.text.format.TextColor;

import java.awt.Color;
import java.util.Locale;

/**
 * Immutable ARGB color value with hex parsing and conversion helpers for Java2D and Adventure.
 */
public record UiColor(int argb) {

    public static final UiColor TRANSPARENT = new UiColor(0x00000000);
    public static final UiColor WHITE = new UiColor(0xFFFFFFFF);
    public static final UiColor BLACK = new UiColor(0xFF000000);
    public static final UiColor DARK_CARD = new UiColor(0xE00F172A);
    public static final UiColor ACCENT_BLUE = new UiColor(0xFF38BDF8);

    public int alpha() {
        return (argb >>> 24) & 0xFF;
    }

    public int red() {
        return (argb >>> 16) & 0xFF;
    }

    public int green() {
        return (argb >>> 8) & 0xFF;
    }

    public int blue() {
        return argb & 0xFF;
    }

    public int rgb() {
        return argb & 0x00FFFFFF;
    }

    public UiColor withAlpha(int newAlpha) {
        int a = Math.max(0, Math.min(255, newAlpha));
        return new UiColor((a << 24) | rgb());
    }

    public Color toAwt() {
        return new Color(red(), green(), blue(), alpha());
    }

    public TextColor toTextColor() {
        return TextColor.color(rgb());
    }

    public String toHex() {
        return String.format("#%08X", argb);
    }

    /**
     * Parses {@code #RGB}, {@code #ARGB}, {@code #RRGGBB}, {@code #AARRGGBB}, or basic color names.
     */
    public static UiColor parse(String raw, UiColor fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.equals("transparent") || s.equals("none")) {
            return TRANSPARENT;
        }
        if (s.equals("white")) {
            return WHITE;
        }
        if (s.equals("black")) {
            return BLACK;
        }
        if (s.startsWith("#")) {
            s = s.substring(1);
        } else if (s.startsWith("0x")) {
            s = s.substring(2);
        }
        try {
            return switch (s.length()) {
                case 3 -> {
                    int r = Integer.parseInt(s.substring(0, 1), 16) * 17;
                    int g = Integer.parseInt(s.substring(1, 2), 16) * 17;
                    int b = Integer.parseInt(s.substring(2, 3), 16) * 17;
                    yield new UiColor((0xFF << 24) | (r << 16) | (g << 8) | b);
                }
                case 4 -> {
                    int a = Integer.parseInt(s.substring(0, 1), 16) * 17;
                    int r = Integer.parseInt(s.substring(1, 2), 16) * 17;
                    int g = Integer.parseInt(s.substring(2, 3), 16) * 17;
                    int b = Integer.parseInt(s.substring(3, 4), 16) * 17;
                    yield new UiColor((a << 24) | (r << 16) | (g << 8) | b);
                }
                case 6 -> new UiColor(0xFF000000 | Integer.parseUnsignedInt(s, 16));
                case 8 -> new UiColor(Integer.parseUnsignedInt(s, 16));
                default -> fallback;
            };
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
