package dev.atui.model;

/**
 * Display mode of a {@link UiPage}.
 */
public enum PageMode {
    /** Persistent overlay displayed during normal gameplay without capturing movement. */
    HUD,
    /** Interactive screen menu with cursor aiming, hover states, and click actions. */
    SCREEN;

    public static PageMode parse(String raw) {
        if (raw == null) {
            return HUD;
        }
        return switch (raw.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "SCREEN", "MENU", "GUI" -> SCREEN;
            default -> HUD;
        };
    }
}
