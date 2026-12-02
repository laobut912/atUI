package dev.atui.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.player.ResourcePackInfo;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Velocity 4.x entrypoint packaged in the same universal {@code atUI.jar}:
 * receives backend atUI resource packs, merges them into one unified network pack,
 * and delivers it to players on join.
 */
public final class AtUiVelocityPlugin {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDir;

    private VelocityPackHub hub;
    private boolean sendOnJoin = true;
    private boolean required = false;
    private String prompt = "<aqua><bold>atUI</bold></aqua> <gray>Network Resource Pack</gray>";

    @Inject
    public AtUiVelocityPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDir) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDir = dataDir;
    }

    @Subscribe
    public void onProxyInit(ProxyInitializeEvent event) {
        try {
            Files.createDirectories(dataDir);
            Properties props = loadOrCreateProperties(dataDir.resolve("velocity.properties"));

            String bind = props.getProperty("bind-address", "0.0.0.0").trim();
            int port = Integer.parseInt(props.getProperty("port", "8195").trim());
            String publicHost = props.getProperty("public-host", "127.0.0.1").trim();
            String urlOverride = props.getProperty("public-url-override", "").trim();
            String secret = props.getProperty("secret", "change-me-atui-secret").trim();
            this.sendOnJoin = Boolean.parseBoolean(props.getProperty("send-on-join", "true").trim());
            this.required = Boolean.parseBoolean(props.getProperty("required", "false").trim());
            this.prompt = props.getProperty("prompt", this.prompt);

            String baseUrl = urlOverride.isBlank() ? ("http://" + publicHost + ":" + port) : urlOverride;

            this.hub = new VelocityPackHub(dataDir, bind, port, baseUrl, secret, this::broadcastNetworkPack);
            this.hub.start();
            logger.info("atUI Velocity Pack Hub listening on {}:{} (public URL: {})", bind, port, baseUrl);
        } catch (Exception ex) {
            logger.error("Failed to start atUI Velocity Pack Hub: {}", ex.getMessage(), ex);
        }

        CommandMeta meta = proxy.getCommandManager().metaBuilder("atuiv")
                .aliases("atuivelocity")
                .plugin(this)
                .build();
        proxy.getCommandManager().register(meta, new VelocityAdminCommand());
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (hub != null) {
            hub.stop();
        }
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        // Only send once on initial network join (not on every backend switch)
        if (!sendOnJoin || event.getPreviousServer() != null || hub == null) {
            return;
        }
        VelocityPackHub.NetworkPack pack = hub.currentPack();
        if (pack != null) {
            sendPackTo(event.getPlayer(), pack);
        }
    }

    private void broadcastNetworkPack(VelocityPackHub.NetworkPack pack) {
        logger.info("Merged network resource pack ({} backends, {} KB, sha1={})",
                pack.backendCount(), pack.zipBytes().length / 1024, pack.sha1Hex().substring(0, 10));
        for (Player player : proxy.getAllPlayers()) {
            sendPackTo(player, pack);
        }
    }

    private void sendPackTo(Player player, VelocityPackHub.NetworkPack pack) {
        String url = hub.downloadUrl(pack);
        if (url == null) return;
        ResourcePackInfo offer = proxy.createResourcePackBuilder(url)
                .setId(pack.packUuid())
                .setHash(pack.sha1Bytes())
                .setShouldForce(required)
                .setPrompt(MINI.deserialize(prompt))
                .build();
        player.sendResourcePackOffer(offer);
    }

    private static Properties loadOrCreateProperties(Path file) throws IOException {
        Properties props = new Properties();
        if (!Files.isRegularFile(file)) {
            props.setProperty("bind-address", "0.0.0.0");
            props.setProperty("port", "8195");
            props.setProperty("public-host", "127.0.0.1");
            props.setProperty("public-url-override", "");
            props.setProperty("secret", "change-me-atui-secret");
            props.setProperty("send-on-join", "true");
            props.setProperty("required", "false");
            props.setProperty("prompt", "<aqua><bold>atUI</bold></aqua> <gray>Network Resource Pack</gray>");
            try (OutputStream os = Files.newOutputStream(file)) {
                props.store(os, "atUI Velocity Pack Sync Configuration");
            }
        } else {
            try (InputStream is = Files.newInputStream(file)) {
                props.load(is);
            }
        }
        return props;
    }

    private final class VelocityAdminCommand implements SimpleCommand {

        @Override
        public void execute(Invocation invocation) {
            String[] args = invocation.arguments();
            String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "info";
            switch (sub) {
                case "merge" -> {
                    if (hub == null) return;
                    try {
                        VelocityPackHub.NetworkPack pack = hub.mergeAllBackends();
                        if (pack == null) {
                            invocation.source().sendMessage(MINI.deserialize("<yellow>Chưa có backend pack nào được đẩy lên Velocity.</yellow>"));
                        } else {
                            broadcastNetworkPack(pack);
                            invocation.source().sendMessage(MINI.deserialize("<green>Đã gộp " + pack.backendCount()
                                    + " backend pack (" + (pack.zipBytes().length / 1024) + " KB) và gửi toàn mạng!</green>"));
                        }
                    } catch (IOException ex) {
                        invocation.source().sendMessage(MINI.deserialize("<red>Lỗi khi gộp pack: " + ex.getMessage() + "</red>"));
                    }
                }
                case "send" -> {
                    VelocityPackHub.NetworkPack pack = hub != null ? hub.currentPack() : null;
                    if (pack == null) {
                        invocation.source().sendMessage(MINI.deserialize("<red>Chưa có network pack nào sẵn sàng.</red>"));
                        return;
                    }
                    broadcastNetworkPack(pack);
                    invocation.source().sendMessage(MINI.deserialize("<green>Đã gửi network pack tới " + proxy.getPlayerCount() + " người chơi.</green>"));
                }
                default -> {
                    VelocityPackHub.NetworkPack pack = hub != null ? hub.currentPack() : null;
                    if (pack == null) {
                        invocation.source().sendMessage(MINI.deserialize("<aqua>atUI Velocity Hub:</aqua> <yellow>Đang chờ backend đẩy pack lên...</yellow>"));
                    } else {
                        invocation.source().sendMessage(MINI.deserialize("<aqua>atUI Velocity Hub:</aqua> <green>" + pack.backendCount()
                                + " backends</green>, <white>" + (pack.zipBytes().length / 1024) + " KB</white>, sha1=<gray>"
                                + pack.sha1Hex().substring(0, 10) + "</gray>, url=<white>" + hub.downloadUrl(pack) + "</white>"));
                    }
                }
            }
        }

        @Override
        public boolean hasPermission(Invocation invocation) {
            return invocation.source().hasPermission("atui.velocity.admin");
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            return List.of("info", "merge", "send");
        }
    }
}
