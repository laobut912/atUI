package dev.atui.model;

/**
 * Signature Liquid Glass rendering surface rendered at HiDPI 2x by {@code AssetBaker}.
 * All panels, buttons, tooltip pills, and item slots share the unified Liquid Glass aesthetic
 * (frosted micro-grain, Fresnel top rim refraction, soft multi-layer ambient shadow, and hover shimmer).
 */
public enum UiStyle {
    /** Unified HiDPI Liquid Glass surface. */
    GLASS;

    public static UiStyle parse(String raw) {
        return GLASS;
    }

    public static UiStyle forTheme(String themeName, UiStyle baseStyle) {
        return GLASS;
    }
}
