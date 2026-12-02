package dev.atui.render;

import org.bukkit.entity.Player;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asynchronously fetches and caches 8x8 player face (+ optional hat overlay) RGB matrices
 * from each player's skin texture URL so {@code player_head} elements render live at any
 * screen position or size without blocking gameplay or rebuilding the resource pack.
 */
public final class PlayerSkinCache {

    public record HeadPixels(int[] faceRgb, int[] faceWithHatRgb) {
        public int[] pixels(boolean showHat) {
            return showHat ? faceWithHatRgb : faceRgb;
        }
    }

    /** Crisp built-in Steve 8x8 fallback shown instantaneously while skin fetches async. */
    public static final HeadPixels STEVE_FALLBACK = createSteveFallback();

    private final Map<UUID, HeadPixels> cache = new ConcurrentHashMap<>();
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public HeadPixels getOrFetch(Player player) {
        if (player == null) {
            return STEVE_FALLBACK;
        }
        UUID uuid = player.getUniqueId();
        HeadPixels cached = cache.get(uuid);
        if (cached != null) {
            return cached;
        }
        if (inFlight.add(uuid)) {
            URL skinUrl = player.getPlayerProfile().getTextures().getSkin();
            if (skinUrl == null) {
                cache.put(uuid, STEVE_FALLBACK);
                inFlight.remove(uuid);
            } else {
                executor.submit(() -> fetchAsync(uuid, skinUrl));
            }
        }
        return STEVE_FALLBACK;
    }

    public void invalidate(UUID playerId) {
        cache.remove(playerId);
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    private void fetchAsync(UUID uuid, URL skinUrl) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(skinUrl.toString()))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<byte[]> res = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() == 200 && res.body().length > 0) {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(res.body()));
                if (img != null && img.getWidth() >= 64 && img.getHeight() >= 32) {
                    cache.put(uuid, extractFromSkinImage(img));
                    return;
                }
            }
            cache.put(uuid, STEVE_FALLBACK);
        } catch (Exception ignored) {
            cache.put(uuid, STEVE_FALLBACK);
        } finally {
            inFlight.remove(uuid);
        }
    }

    /**
     * Extracts both base 8x8 face {@code (8..15, 8..15)} and hat-composited {@code (40..47, 8..15)}
     * RGB matrices from a standard 64x64 or legacy 64x32 Minecraft skin texture.
     */
    public static HeadPixels extractFromSkinImage(BufferedImage skin) {
        int[] base = new int[64];
        int[] withHat = new int[64];

        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                int idx = row * 8 + col;
                int faceArgb = skin.getRGB(8 + col, 8 + row);
                int baseRgb = faceArgb & 0x00FFFFFF;
                base[idx] = baseRgb;

                int hatArgb = skin.getRGB(40 + col, 8 + row);
                int hatA = (hatArgb >>> 24) & 0xFF;
                if (hatA == 0) {
                    withHat[idx] = baseRgb;
                } else if (hatA == 255) {
                    withHat[idx] = hatArgb & 0x00FFFFFF;
                } else {
                    withHat[idx] = alphaBlend(baseRgb, hatArgb & 0x00FFFFFF, hatA);
                }
            }
        }
        return new HeadPixels(base, withHat);
    }

    private static int alphaBlend(int dstRgb, int srcRgb, int alpha) {
        int inv = 255 - alpha;
        int r = ((((srcRgb >> 16) & 0xFF) * alpha) + (((dstRgb >> 16) & 0xFF) * inv)) / 255;
        int g = ((((srcRgb >> 8) & 0xFF) * alpha) + (((dstRgb >> 8) & 0xFF) * inv)) / 255;
        int b = (((srcRgb & 0xFF) * alpha) + ((dstRgb & 0xFF) * inv)) / 255;
        return (r << 16) | (g << 8) | b;
    }

    private static HeadPixels createSteveFallback() {
        int h = 0x2F1F12; // hair
        int s = 0xC69674; // skin
        int d = 0xB07E5E; // shaded skin
        int e = 0xFFFFFF; // eye white
        int p = 0x4E3F8A; // eye pupil
        int n = 0x9E6B50; // nose
        int m = 0x6A3D29; // beard/mouth

        int[] pixels = {
                h, h, h, h, h, h, h, h,
                h, h, h, h, h, h, h, h,
                h, s, s, s, s, s, s, h,
                s, s, s, s, s, s, s, s,
                s, e, p, s, s, p, e, s,
                s, s, s, n, n, s, s, s,
                s, s, m, d, d, m, s, s,
                s, s, m, m, m, m, s, s
        };
        return new HeadPixels(pixels, pixels);
    }
}
