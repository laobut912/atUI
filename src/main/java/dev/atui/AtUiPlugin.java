package dev.atui;

import dev.atui.action.ActionExecutor;
import dev.atui.action.DialogInputService;
import dev.atui.api.UiActionHandler;
import dev.atui.api.UiPlaceholderProvider;
import dev.atui.api.AtUiApi;
import dev.atui.bedrock.BedrockBridge;
import dev.atui.command.AtUiCommand;
import dev.atui.config.AtUiConfig;
import dev.atui.economy.EconomyBridge;
import dev.atui.editor.EditorTokenManager;
import dev.atui.editor.WebEditorHandler;
import dev.atui.map.MinimapSampler;
import dev.atui.map.Waypoint;
import dev.atui.map.WaypointStore;
import dev.atui.model.PageLoader;
import dev.atui.model.PageRegistry;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.ExternalPackDetector;
import dev.atui.pack.FontDownloader;
import dev.atui.pack.PackDistributor;
import dev.atui.pack.PackHttpServer;
import dev.atui.pack.ResourcePackBuilder;
import dev.atui.pack.VelocityPackPusher;
import dev.atui.render.BossBarCanvasRenderer;
import dev.atui.render.PlayerSkinCache;
import dev.atui.session.SessionManager;
import dev.atui.session.SharedSession;
import dev.atui.session.SharedSessionManager;
import dev.atui.session.UiInteractionListener;
import dev.atui.text.PlaceholderEngine;
import dev.atui.user.PlayerPrefsStore;
import dev.atui.world.WallFacing;
import dev.atui.world.WorldScreen;
import dev.atui.world.WorldScreenListener;
import dev.atui.world.WorldScreenManager;
import dev.atui.world.WorldScreenStore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Main entrypoint for atUI (UI & Canvas Manager) targeting Paper 26.1–26.3 on Java 25.
 */
public final class AtUiPlugin extends JavaPlugin implements AtUiApi {

    private static final List<String> BUNDLED_PAGES = List.of(
            "pages/hud/dynamic_island.yml",
            "pages/hud/scoreboard.yml",
            "pages/hud/status_bar.yml",
            "pages/hud/minimap.yml",
            "pages/hud/quest_tracker.yml",
            "pages/hud/boss_bar_rpg.yml",
            "pages/screens/main_menu.yml",
            "pages/screens/glass_shop.yml",
            "pages/screens/rpg_profile.yml",
            "pages/screens/tictactoe.yml"
    );

    private final PageRegistry pageRegistry = new PageRegistry();
    private final EditorTokenManager editorTokens = new EditorTokenManager();
    private final AtomicReference<AtUiConfig> configRef = new AtomicReference<>();
    private final AtomicReference<BuiltPack> packRef = new AtomicReference<>();

    private PlaceholderEngine placeholders;
    private BedrockBridge bedrockBridge;
    private SharedSessionManager sharedSessionManager;
    private FontDownloader fontDownloader;
    private DialogInputService dialogInputService;
    private ActionExecutor actionExecutor;
    private PlayerSkinCache playerSkinCache;
    private WaypointStore waypointStore;
    private MinimapSampler minimapSampler;
    private BossBarCanvasRenderer canvasRenderer;
    private ResourcePackBuilder packBuilder;
    private PackHttpServer packHttpServer;
    private PackDistributor packDistributor;
    private VelocityPackPusher velocityPackPusher;
    private PlayerPrefsStore playerPrefsStore;
    private EconomyBridge economyBridge;
    private SessionManager sessionManager;
    private WorldScreenManager worldScreenManager;
    private WebEditorHandler webEditorHandler;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        ensureDefaultDirectoriesAndPages();

        AtUiConfig initialConfig = AtUiConfig.from(getConfig());
        configRef.set(initialConfig);

        this.placeholders = new PlaceholderEngine();
        this.bedrockBridge = new BedrockBridge(this, getLogger(), placeholders, configRef::get);
        this.sharedSessionManager = new SharedSessionManager();
        this.fontDownloader = new FontDownloader(getLogger(), getDataFolder().toPath().resolve("fonts"));
        this.dialogInputService = new DialogInputService(this);
        this.dialogInputService.attachBedrockBridge(bedrockBridge);
        this.actionExecutor = new ActionExecutor(this, placeholders, dialogInputService);
        this.playerSkinCache = new PlayerSkinCache();
        this.waypointStore = new WaypointStore(getLogger(), getDataFolder().toPath().resolve("waypoints"));
        this.minimapSampler = new MinimapSampler(waypointStore);
        this.canvasRenderer = new BossBarCanvasRenderer(placeholders, playerSkinCache, minimapSampler);
        this.packBuilder = new ResourcePackBuilder(getLogger(), getDataFolder().toPath());
        this.packHttpServer = new PackHttpServer(getLogger());
        this.velocityPackPusher = new VelocityPackPusher(getLogger());
        this.webEditorHandler = new WebEditorHandler(
                getLogger(),
                getDataFolder().toPath(),
                getPluginMeta().getVersion(),
                pageRegistry,
                editorTokens,
                configRef::get,
                this::publishFromEditorAsync
        );
        this.packHttpServer.attachEditorHandler(webEditorHandler);
        this.packDistributor = new PackDistributor(getLogger(), packHttpServer);
        this.packDistributor.attachBedrockBridge(bedrockBridge);
        this.playerPrefsStore = new PlayerPrefsStore(getLogger(), getDataFolder().toPath().resolve("userdata"));
        this.economyBridge = new EconomyBridge(getLogger(), playerPrefsStore, configRef::get);
        this.placeholders.attachEconomyBridge(economyBridge);
        this.actionExecutor.attachEconomyBridge(economyBridge);
        this.sessionManager = new SessionManager(
                this,
                pageRegistry,
                placeholders,
                canvasRenderer,
                actionExecutor,
                playerPrefsStore,
                bedrockBridge,
                sharedSessionManager,
                configRef::get,
                packRef::get
        );
        this.actionExecutor.attachSessionManager(sessionManager);

        WorldScreenStore screenStore = new WorldScreenStore(getLogger(), getDataFolder().toPath().resolve("screens.yml"));
        this.worldScreenManager = new WorldScreenManager(
                this,
                pageRegistry,
                canvasRenderer,
                actionExecutor,
                screenStore,
                configRef::get,
                packRef::get
        );

        loadPagesSync();
        if (initialConfig.pack().autoBuild()) {
            buildPackSync(initialConfig);
        } else if (initialConfig.pack().selfHost().enabled()) {
            packHttpServer.startOrRebind(initialConfig.pack().selfHost(), null);
        }

        getServer().getPluginManager().registerEvents(
                new UiInteractionListener(this, sessionManager, packDistributor, configRef::get, packRef::get),
                this
        );
        getServer().getPluginManager().registerEvents(new WorldScreenListener(worldScreenManager), this);
        worldScreenManager.loadAndSpawnAll();

        PluginCommand cmd = getCommand("atui");
        if (cmd != null) {
            AtUiCommand handler = new AtUiCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        getServer().getServicesManager().register(AtUiApi.class, this, this, ServicePriority.Normal);

        // Attach HUDs to any players already online (e.g. plugin manager reload)
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(this, task -> sessionManager.onPlayerJoin(player), null);
        }

        getLogger().info("atUI v" + getPluginMeta().getVersion() + " enabled ("
                + pageRegistry.size() + " pages, Economy=" + economyBridge.activeProviderName()
                + ", PlaceholderAPI=" + placeholders.hasPlaceholderApi()
                + ", Bedrock(Floodgate)=" + bedrockBridge.isFloodgateHooked() + ").");
    }

    @Override
    public void onDisable() {
        getServer().getServicesManager().unregister(AtUiApi.class, this);
        if (sessionManager != null) {
            sessionManager.shutdownAll();
        }
        if (worldScreenManager != null) {
            worldScreenManager.shutdown();
        }
        if (packHttpServer != null) {
            packHttpServer.stop();
        }
        if (playerSkinCache != null) {
            playerSkinCache.shutdown();
        }
    }

    private void ensureDefaultDirectoriesAndPages() {
        Path root = getDataFolder().toPath();
        try {
            Files.createDirectories(root.resolve("pages"));
            Files.createDirectories(root.resolve("images"));
            Files.createDirectories(root.resolve("fonts"));
            Files.createDirectories(root.resolve("pack"));
            Files.createDirectories(root.resolve("merge-packs"));
            Files.createDirectories(root.resolve("userdata"));
            Files.createDirectories(root.resolve("waypoints"));
        } catch (IOException ex) {
            getLogger().warning("Could not create plugin folders: " + ex.getMessage());
        }

        // Only extract bundled sample pages if pages/ directory is currently empty
        try (var stream = Files.walk(root.resolve("pages"))) {
            boolean hasAnyPage = stream.anyMatch(p -> Files.isRegularFile(p)
                    && (p.toString().endsWith(".yml") || p.toString().endsWith(".yaml")));
            if (!hasAnyPage) {
                for (String resource : BUNDLED_PAGES) {
                    if (!Files.exists(root.resolve(resource))) {
                        saveResource(resource, false);
                    }
                }
            }
        } catch (IOException ex) {
            getLogger().warning("Failed to seed default pages: " + ex.getMessage());
        }
    }

    private void loadPagesSync() {
        PageLoader loader = new PageLoader(getLogger(), configRef.get());
        pageRegistry.replaceAllWithPaths(loader.loadAllWithPaths(getDataFolder().toPath().resolve("pages")));
    }

    public CompletableFuture<WebEditorHandler.PublishResult> publishFromEditorAsync() {
        CompletableFuture<WebEditorHandler.PublishResult> future = new CompletableFuture<>();
        AtUiConfig cfg = configRef.get();
        Bukkit.getAsyncScheduler().runNow(this, task -> {
            BuiltPack built = buildPackSync(cfg);
            if (built == null) {
                future.complete(new WebEditorHandler.PublishResult(false, "Resource pack build failed", pageRegistry.size(), 0, ""));
                return;
            }
            Bukkit.getGlobalRegionScheduler().run(this, mainTask -> {
                sessionManager.refreshAllOnlineAfterReload();
                if (worldScreenManager != null) {
                    worldScreenManager.reloadAll();
                }
                for (Player player : Bukkit.getOnlinePlayers()) {
                    sendPack(player);
                }
                future.complete(new WebEditorHandler.PublishResult(
                        true,
                        "Published successfully",
                        pageRegistry.size(),
                        built.zipBytes().length / 1024,
                        built.sha1Hex()
                ));
            });
        });
        return future;
    }

    public String issueEditorUrl(String actorName) {
        return issueEditorUrl(actorName, null);
    }

    public String issueEditorUrl(String actorName, String detectedHost) {
        AtUiConfig cfg = configRef.get();
        if (!cfg.editor().enabled() || !packHttpServer.isRunning()) {
            return null;
        }
        EditorTokenManager.EditorSession session = editorTokens.issueToken(
                actorName,
                Duration.ofMinutes(cfg.editor().tokenTtlMinutes())
        );
        return packHttpServer.buildEditorUrl(cfg.pack(), session.token(), detectedHost);
    }

    public EditorTokenManager editorTokens() {
        return editorTokens;
    }

    private BuiltPack buildPackSync(AtUiConfig cfg) {
        try {
            BuiltPack built = packBuilder.build(cfg, pageRegistry.all());
            packRef.set(built);
            packHttpServer.startOrRebind(cfg.pack().selfHost(), built);
            if (cfg.velocity().enabled()) {
                Bukkit.getAsyncScheduler().runNow(this, task -> velocityPackPusher.pushSync(cfg.velocity(), built));
            }
            return built;
        } catch (IOException ex) {
            getLogger().severe("Failed to build atUI resource pack: " + ex.getMessage());
            return null;
        }
    }

    public void reloadAllAsync(Runnable onComplete) {
        reloadConfig();
        AtUiConfig refreshed = AtUiConfig.from(getConfig());
        configRef.set(refreshed);
        loadPagesSync();

        Bukkit.getAsyncScheduler().runNow(this, task -> {
            BuiltPack built = refreshed.pack().autoBuild() ? buildPackSync(refreshed) : packRef.get();
            Bukkit.getGlobalRegionScheduler().run(this, mainTask -> {
                sessionManager.refreshAllOnlineAfterReload();
                if (worldScreenManager != null) {
                    worldScreenManager.reloadAll();
                }
                if (built != null) {
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        sendPack(player);
                    }
                }
                if (onComplete != null) {
                    onComplete.run();
                }
            });
        });
    }

    public void rebuildPackAsync(boolean resendToOnlinePlayers, Consumer<BuiltPack> onSuccess) {
        AtUiConfig cfg = configRef.get();
        Bukkit.getAsyncScheduler().runNow(this, task -> {
            BuiltPack built = buildPackSync(cfg);
            if (built == null) {
                return;
            }
            Bukkit.getGlobalRegionScheduler().run(this, mainTask -> {
                if (resendToOnlinePlayers) {
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        sendPack(player);
                    }
                }
                sessionManager.refreshAllOnlineAfterReload();
                if (onSuccess != null) {
                    onSuccess.accept(built);
                }
            });
        });
    }

    public AtUiConfig atUiConfig() {
        return configRef.get();
    }

    public BuiltPack currentPack() {
        return packRef.get();
    }

    public PageRegistry pageRegistry() {
        return pageRegistry;
    }

    public SessionManager sessions() {
        return sessionManager;
    }

    public PackHttpServer packHttpServer() {
        return packHttpServer;
    }

    public WorldScreenManager worldScreens() {
        return worldScreenManager;
    }

    public WaypointStore waypoints() {
        return waypointStore;
    }

    public MinimapSampler minimapSampler() {
        return minimapSampler;
    }

    public BedrockBridge bedrockBridge() {
        return bedrockBridge;
    }

    public SharedSessionManager sharedSessions() {
        return sharedSessionManager;
    }

    public FontDownloader fontDownloader() {
        return fontDownloader;
    }

    public EconomyBridge economy() {
        return economyBridge;
    }

    public void syncToVelocityAsync(Consumer<Boolean> callback) {
        AtUiConfig cfg = configRef.get();
        BuiltPack pack = packRef.get();
        Bukkit.getAsyncScheduler().runNow(this, task -> {
            boolean ok = velocityPackPusher.pushSync(cfg.velocity(), pack);
            if (callback != null) {
                Bukkit.getGlobalRegionScheduler().run(this, main -> callback.accept(ok));
            }
        });
    }

    public List<ExternalPackDetector.DetectedPack> detectExternalPacks() {
        return ExternalPackDetector.detectAll(getDataFolder().toPath(), configRef.get().packMerge());
    }

    // -------------------------------------------------------------------------
    // AtUiApi Implementation
    // -------------------------------------------------------------------------

    @Override
    public boolean openPage(Player player, String pageId) {
        return sessionManager.openPage(player, pageId);
    }

    @Override
    public boolean closeScreen(Player player) {
        return sessionManager.closeScreen(player);
    }

    @Override
    public boolean closeHud(Player player, String pageId) {
        return sessionManager.closeHud(player, pageId);
    }

    @Override
    public boolean toggleHud(Player player, String pageId) {
        return sessionManager.toggleHud(player, pageId);
    }

    @Override
    public boolean openHudEditor(Player player, String optionalHudId) {
        return sessionManager.openHudEditor(player, optionalHudId);
    }

    @Override
    public boolean setHudTheme(Player player, String hudId, String theme) {
        return sessionManager.setHudTheme(player, hudId, theme);
    }

    @Override
    public boolean setHudOffset(Player player, String hudId, int offsetX, int offsetY) {
        return sessionManager.setHudOffset(player, hudId, offsetX, offsetY);
    }

    @Override
    public void resetHudLayout(Player player, String optionalHudId) {
        sessionManager.resetHudLayout(player, optionalHudId);
    }

    @Override
    public void setVariable(Player player, String key, String value) {
        sessionManager.setVariable(player, key, value);
    }

    @Override
    public void promptTextInput(Player player, String title, String label, String initialValue, Consumer<String> onSubmit) {
        dialogInputService.promptTextInput(player, title, label, initialValue, onSubmit);
    }

    @Override
    public void promptConfirm(Player player, String title, String content, String yesLabel, String noLabel, Runnable onConfirm) {
        dialogInputService.promptConfirm(player, title, content, yesLabel, noLabel, onConfirm);
    }

    @Override
    public Optional<UiPage> getPage(String pageId) {
        return pageRegistry.get(pageId);
    }

    @Override
    public Collection<UiPage> getPages() {
        return pageRegistry.all();
    }

    @Override
    public void registerPage(UiPage page) {
        pageRegistry.register(page);
    }

    @Override
    public void registerActionHandler(String tag, UiActionHandler handler) {
        actionExecutor.registerHandler(tag, handler);
    }

    @Override
    public void unregisterActionHandler(String tag) {
        actionExecutor.unregisterHandler(tag);
    }

    @Override
    public void registerPlaceholderProvider(String prefix, UiPlaceholderProvider provider) {
        placeholders.registerProvider(prefix, provider);
    }

    @Override
    public void unregisterPlaceholderProvider(String prefix) {
        placeholders.unregisterProvider(prefix);
    }

    @Override
    public void rebuildPackAsync(boolean resendToOnlinePlayers) {
        rebuildPackAsync(resendToOnlinePlayers, null);
    }

    @Override
    public boolean sendPack(Player player) {
        return packDistributor.sendTo(player, configRef.get(), packRef.get());
    }

    @Override
    public WorldScreen placeWorldScreen(String pageId, Location center, WallFacing facing, float scale, String theme) {
        return worldScreenManager.placeScreen(pageId, center, facing, scale, theme);
    }

    @Override
    public boolean removeWorldScreen(String screenId) {
        return worldScreenManager.removeScreen(screenId);
    }

    @Override
    public Collection<WorldScreen> getWorldScreens() {
        return worldScreenManager.all();
    }

    @Override
    public void addPersonalWaypoint(Player player, Waypoint waypoint) {
        waypointStore.addPersonalWaypoint(player.getUniqueId(), waypoint);
        minimapSampler.invalidatePlayer(player.getUniqueId());
    }

    @Override
    public void addServerWaypoint(Waypoint waypoint) {
        waypointStore.addServerWaypoint(waypoint);
    }

    @Override
    public List<Waypoint> getWaypoints(Player player) {
        return waypointStore.listAllForPlayer(player.getUniqueId());
    }

    @Override
    public Optional<SharedSession> getSharedSession(Player player) {
        return sharedSessionManager.getForPlayer(player.getUniqueId());
    }

    @Override
    public boolean isBedrockPlayer(Player player) {
        return bedrockBridge != null && bedrockBridge.isBedrockPlayer(player.getUniqueId());
    }
}
