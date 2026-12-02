package dev.atui.model;

/**
 * Horizontal alignment for text elements inside their coordinate anchor.
 */
public enum TextAlign {
    LEFT,
    CENTER,
    RIGHT;

    public static TextAlign parse(String raw) {
        if (raw == null) {
            return LEFT;
        }
        return switch (raw.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "CENTER", "MIDDLE" -> CENTER;
            case "RIGHT", "END" -> RIGHT;
            default -> LEFT;
        };
    }
}
