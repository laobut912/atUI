package dev.atui.map;

import dev.atui.model.UiElement;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fast, chunk-safe live terrain sampler for {@link UiElement.MinimapElement}.
 * Only samples already-loaded chunks (never triggers chunk loads), applies topographic
 * elevation shading using vanilla {@code BlockData#getMapColor()}, and overlays nearby
 * players and edge-clamped waypoints.
 */
public final class MinimapSampler {

    private static final int UNLOADED_RGB = 0x1E293B;
    private static final int SELF_MARKER_RGB = 0x38BDF8;
    private static final int OTHER_PLAYER_RGB = 0x4ADE80;
    private static final long CACHE_TTL_MS = 450L;

    private record CachedFrame(int centerX, int centerZ, float yaw, long timestampMs, int[] rgb) {}

    private final WaypointStore waypointStore;
    private final Map<String, CachedFrame> cache = new ConcurrentHashMap<>();

    public MinimapSampler(WaypointStore waypointStore) {
        this.waypointStore = waypointStore;
    }

    public int[] sample(Player player, UiElement.MinimapElement elem) {
        int grid = elem.gridSize();
        int[] fallback = new int[grid * grid];
        if (player == null || player.getWorld() == null) {
            java.util.Arrays.fill(fallback, UNLOADED_RGB);
            return fallback;
        }

        Location loc = player.getLocation();
        int px = loc.getBlockX();
        int pz = loc.getBlockZ();
        float yaw = loc.getYaw();
        long now = System.currentTimeMillis();

        String cacheKey = player.getUniqueId() + ":" + elem.id();
        CachedFrame cached = cache.get(cacheKey);
        if (cached != null
                && cached.rgb().length == grid * grid
                && now - cached.timestampMs() < CACHE_TTL_MS
                && cached.centerX() == px
                && cached.centerZ() == pz
                && (!elem.rotate() || Math.abs(yaw - cached.yaw()) < 6f)) {
            return cached.rgb();
        }

        World world = loc.getWorld();
        int stride = elem.blocksPerCell();
        int half = grid / 2;

        // Rotation basis: forward unit vector (fx, fz) & right unit vector (rx, rz)
        double rad = elem.rotate() ? Math.toRadians(yaw) : Math.PI; // yaw=180 -> North-up
        double forwardX = -Math.sin(rad);
        double forwardZ = Math.cos(rad);
        double rightX = -forwardZ;
        double rightZ = forwardX;

        int[] pixels = new int[grid * grid];
        int[] heights = new int[grid * grid];

        for (int row = 0; row < grid; row++) {
            double upSteps = (half - row) * stride;
            for (int col = 0; col < grid; col++) {
                double rightSteps = (col - half) * stride;
                int bx = (int) Math.floor(px + rightSteps * rightX + upSteps * forwardX);
                int bz = (int) Math.floor(pz + rightSteps * rightZ + upSteps * forwardZ);

                int idx = row * grid + col;
                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                    pixels[idx] = UNLOADED_RGB;
                    heights[idx] = 64;
                    continue;
                }

                Block top = world.getHighestBlockAt(bx, bz);
                heights[idx] = top.getY();
                Color mapColor = top.getBlockData().getMapColor();
                int rgb = (mapColor.getRed() << 16) | (mapColor.getGreen() << 8) | mapColor.getBlue();
                if (rgb == 0) {
                    rgb = UNLOADED_RGB;
                }
                pixels[idx] = rgb;
            }
        }

        // Apply subtle topographic height shading compared to row above
        applyElevationShading(pixels, heights, grid);

        // Overlay nearby visible players
        if (elem.showPlayers()) {
            double maxDistSq = Math.pow((half + 1) * stride, 2.0);
            for (Player other : world.getPlayers()) {
                if (other.getUniqueId().equals(player.getUniqueId()) || !player.canSee(other)) {
                    continue;
                }
                Location oLoc = other.getLocation();
                double dx = oLoc.getX() - px;
                double dz = oLoc.getZ() - pz;
                if (dx * dx + dz * dz <= maxDistSq) {
                    int[] cell = projectToCell(dx, dz, rightX, rightZ, forwardX, forwardZ, stride, grid, false);
                    if (cell != null) {
                        pixels[cell[1] * grid + cell[0]] = OTHER_PLAYER_RGB;
                    }
                }
            }
        }

        // Overlay personal & server waypoints (clamped to map border if outside radius)
        if (elem.showWaypoints() && waypointStore != null) {
            List<Waypoint> wps = waypointStore.listInWorld(player.getUniqueId(), world.getName());
            for (Waypoint wp : wps) {
                double dx = wp.x() - px;
                double dz = wp.z() - pz;
                int[] cell = projectToCell(dx, dz, rightX, rightZ, forwardX, forwardZ, stride, grid, true);
                if (cell != null) {
                    pixels[cell[1] * grid + cell[0]] = wp.color().rgb();
                }
            }
        }

        // Center player arrow/dot
        pixels[half * grid + half] = SELF_MARKER_RGB;
        if (half > 0) {
            pixels[(half - 1) * grid + half] = 0xFFFFFF;
        }

        cache.put(cacheKey, new CachedFrame(px, pz, yaw, now, pixels));
        return pixels;
    }

    public void invalidatePlayer(UUID playerId) {
        String prefix = playerId + ":";
        cache.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static void applyElevationShading(int[] pixels, int[] heights, int grid) {
        for (int row = 1; row < grid; row++) {
            for (int col = 0; col < grid; col++) {
                int idx = row * grid + col;
                int delta = heights[idx] - heights[(row - 1) * grid + col];
                if (delta > 0) {
                    pixels[idx] = shadeRgb(pixels[idx], 1.12f);
                } else if (delta < 0) {
                    pixels[idx] = shadeRgb(pixels[idx], 0.88f);
                }
            }
        }
    }

    /**
     * Projects world delta {@code (dx, dz)} into minimap grid {@code [col, row]}.
     * If {@code clampToEdge} is true, markers beyond map radius pin cleanly to the map border.
     */
    public static int[] projectToCell(
            double dx,
            double dz,
            double rightX,
            double rightZ,
            double forwardX,
            double forwardZ,
            int stride,
            int grid,
            boolean clampToEdge
    ) {
        double localRight = (dx * rightX + dz * rightZ) / stride;
        double localForward = (dx * forwardX + dz * forwardZ) / stride;
        int half = grid / 2;

        if (clampToEdge) {
            double maxSpan = half - 0.5;
            double maxAxis = Math.max(Math.abs(localRight), Math.abs(localForward));
            if (maxAxis > maxSpan && maxAxis > 0.0001) {
                double scale = maxSpan / maxAxis;
                localRight *= scale;
                localForward *= scale;
            }
        }

        int col = (int) Math.round(half + localRight);
        int row = (int) Math.round(half - localForward);
        if (col < 0 || col >= grid || row < 0 || row >= grid) {
            if (!clampToEdge) return null;
            col = Math.max(0, Math.min(grid - 1, col));
            row = Math.max(0, Math.min(grid - 1, row));
        }
        return new int[]{ col, row };
    }

    private static int shadeRgb(int rgb, float factor) {
        int r = Math.min(255, Math.max(0, Math.round(((rgb >> 16) & 0xFF) * factor)));
        int g = Math.min(255, Math.max(0, Math.round(((rgb >> 8) & 0xFF) * factor)));
        int b = Math.min(255, Math.max(0, Math.round((rgb & 0xFF) * factor)));
        return (r << 16) | (g << 8) | b;
    }
}
