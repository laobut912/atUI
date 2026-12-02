package dev.atui.map;

import dev.atui.model.UiColor;

import java.util.Locale;

/**
 * Immutable personal or server-wide minimap waypoint.
 */
public record Waypoint(
        String name,
        String worldName,
        int x,
        int y,
        int z,
        UiColor color,
        boolean serverWide
) {
    public Waypoint {
        name = name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        color = color != null ? color : new UiColor(0xFFEF4444);
    }

    public int distance2D(int px, int pz) {
        double dx = x - px;
        double dz = z - pz;
        return (int) Math.round(Math.hypot(dx, dz));
    }
}
