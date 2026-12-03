package dev.atui.pack;

import dev.atui.bedrock.BedrockBridge;
import dev.atui.config.AtUiConfig;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Distributes the generated atUI resource pack to Java Edition players using Paper's
 * Adventure ResourcePack API while automatically skipping Bedrock players when configured.
 */
public final class PackDistributor {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final Logger logger;
    private final PackHttpServer httpServer;
    private final Map<UUID, String> lastSentUrls = new ConcurrentHashMap<>();
    private BedrockBridge bedrockBridge;

    public PackDistributor(Logger logger, PackHttpServer httpServer) {
        this.logger = logger;
        this.httpServer = httpServer;
    }

    public void attachBedrockBridge(BedrockBridge bedrockBridge) {
        this.bedrockBridge = bedrockBridge;
    }

    public String lastSentUrl(UUID playerId) {
        return lastSentUrls.get(playerId);
    }

    public void clearPlayer(UUID playerId) {
        lastSentUrls.remove(playerId);
    }

    public static String extractVirtualHost(Player player) {
        if (player == null) {
            return null;
        }
        InetSocketAddress vhost = player.getVirtualHost();
        if (vhost == null) {
            return null;
        }
        return AtUiConfig.SelfHostConfig.sanitizeDetectedHost(vhost.getHostString());
    }

    public boolean sendTo(Player player, AtUiConfig config, BuiltPack pack) {
        if (pack == null) {
            return false;
        }
        if (bedrockBridge != null && config.bedrock().skipJavaPack()
                && bedrockBridge.isBedrockPlayer(player.getUniqueId())) {
            return false;
        }
        String detectedHost = extractVirtualHost(player);
        String url = httpServer.buildDownloadUrl(config.pack(), pack, detectedHost);
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            ResourcePackInfo info = ResourcePackInfo.resourcePackInfo()
                    .id(pack.packUuid())
                    .uri(URI.create(url))
                    .hash(pack.sha1Hex())
                    .build();

            Component prompt = MINI.deserialize(config.pack().prompt());
            ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                    .packs(info)
                    .required(config.pack().required())
                    .replace(false)
                    .prompt(prompt)
                    .build();

            lastSentUrls.put(player.getUniqueId(), url);
            player.sendResourcePacks(request);
            return true;
        } catch (IllegalArgumentException ex) {
            logger.warning("Invalid resource pack URL '" + url + "': " + ex.getMessage());
            return false;
        }
    }
}
