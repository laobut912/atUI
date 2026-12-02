package dev.atui.pack;

import dev.atui.config.AtUiConfig;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.logging.Logger;

/**
 * Pushes a backend server's built {@code atui-pack.zip} over HTTP to an atUI Velocity proxy hub.
 */
public final class VelocityPackPusher {

    private final Logger logger;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public VelocityPackPusher(Logger logger) {
        this.logger = logger;
    }

    public boolean pushSync(AtUiConfig.VelocityConfig cfg, BuiltPack pack) {
        if (cfg == null || !cfg.enabled() || pack == null) {
            return false;
        }
        String base = cfg.normalizedProxyUrl();
        if (base.isBlank() || cfg.secret().isBlank()) {
            logger.warning("Velocity sync enabled but proxy-url or secret is empty in config.yml");
            return false;
        }
        try {
            String serverParam = URLEncoder.encode(cfg.serverName(), StandardCharsets.UTF_8);
            URI uri = URI.create(base + "/api/velocity/upload?server=" + serverParam);
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(15))
                    .header("X-AtUi-Secret", cfg.secret())
                    .header("Content-Type", "application/zip")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(pack.zipBytes()))
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                logger.info("Synced atUI pack to Velocity proxy (" + cfg.serverName() + ", "
                        + (pack.zipBytes().length / 1024) + " KB)");
                return true;
            }
            logger.warning("Velocity proxy rejected pack sync (HTTP " + res.statusCode() + "): " + res.body());
            return false;
        } catch (Exception ex) {
            logger.warning("Failed to push pack to Velocity proxy at " + base + ": " + ex.getMessage());
            return false;
        }
    }
}
