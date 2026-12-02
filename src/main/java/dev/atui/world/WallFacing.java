package dev.atui.world;

import java.util.Locale;

/**
 * Cardinal wall orientation for a 3D {@link WorldScreen}.
 */
public enum WallFacing {
    NORTH(180f, 0, -1, -1, 0),
    SOUTH(0f, 0, 1, 1, 0),
    EAST(-90f, 1, 0, 0, -1),
    WEST(90f, -1, 0, 0, 1);

    private final float displayYaw;
    private final int normalX;
    private final int normalZ;
    private final int rightX;
    private final int rightZ;

    WallFacing(float displayYaw, int normalX, int normalZ, int rightX, int rightZ) {
        this.displayYaw = displayYaw;
        this.normalX = normalX;
        this.normalZ = normalZ;
        this.rightX = rightX;
        this.rightZ = rightZ;
    }

    public float displayYaw() {
        return displayYaw;
    }

    public int normalX() {
        return normalX;
    }

    public int normalZ() {
        return normalZ;
    }

    public int rightX() {
        return rightX;
    }

    public int rightZ() {
        return rightZ;
    }

    /**
     * Returns the facing direction pointing back toward a player looking along {@code playerYaw}.
     */
    public static WallFacing facingPlayer(float playerYaw) {
        float norm = ((playerYaw % 360f) + 360f) % 360f;
        if (norm >= 45f && norm < 135f) {
            return EAST;   // Player looks WEST -> screen faces EAST
        }
        if (norm >= 135f && norm < 225f) {
            return SOUTH;  // Player looks NORTH -> screen faces SOUTH
        }
        if (norm >= 225f && norm < 315f) {
            return WEST;   // Player looks EAST -> screen faces WEST
        }
        return NORTH;      // Player looks SOUTH -> screen faces NORTH
    }

    public static WallFacing parse(String raw, WallFacing fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
