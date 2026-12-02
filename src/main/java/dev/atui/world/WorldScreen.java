package dev.atui.world;

/**
 * Immutable definition of a placed 3D interactive wall screen in a Minecraft world.
 */
public record WorldScreen(
        String id,
        String pageId,
        String worldName,
        double x,
        double y,
        double z,
        WallFacing facing,
        float scale,
        String theme
) {
    public WorldScreen {
        scale = Math.max(0.25f, Math.min(4.0f, scale));
        theme = (theme == null || theme.isBlank()) ? "default" : theme.toLowerCase(java.util.Locale.ROOT);
    }
}
