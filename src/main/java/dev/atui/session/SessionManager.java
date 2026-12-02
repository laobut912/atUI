package dev.atui.session;

import dev.atui.action.ActionExecutor;
import dev.atui.api.UiPageCloseEvent;
import dev.atui.api.UiPageOpenEvent;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.PageRegistry;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.render.BossBarCanvasRenderer;
import dev.atui.text.PlaceholderEngine;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Coordinates per-player HUDs, interactive SCREEN sessions, client-only camera anchor seats,
 * real-time cursor tracking, click handling, and Folia-safe per-player refresh loops.
 */
public final class SessionManager {

    private final Plugin plugin;
    private final PageRegistry registry;
    private final PlaceholderEngine placeholders;
    private final BossBarCanvasRenderer renderer;
    private final ActionExecutor actions;
    private final Supplier<AtUiConfig> configSupplier;
    private final Supplier<BuiltPack> packSupplier;

    private final Map<UUID, PlayerUiSession> sessions = new ConcurrentHashMap<>();

    public SessionManager(
            Plugin plugin,
            PageRegistry registry,
            PlaceholderEngine placeholders,
            BossBarCanvasRenderer renderer,
            ActionExecutor actions,
            Supplier<AtUiConfig> configSupplier,
            Supplier<BuiltPack> packSupplier
    ) {
        this.plugin = plugin;
        this.registry = registry;
        this.placeholders = placeholders;
        this.renderer = renderer;
        this.actions = actions;
        this.configSupplier = configSupplier;
        this.packSupplier = packSupplier;
    }

    public PlayerUiSession getOrCreate(Player player) {
        AtUiConfig cfg = configSupplier.get();
        return sessions.computeIfAbsent(
                player.getUniqueId(),
                id -> new PlayerUiSession(id, cfg.cursor().defaultSensitivity(), cfg.rendering().bossBarColor())
        );
    }

    public Optional<PlayerUiSession> get(UUID playerId) {
        return Optional.ofNullable(sessions.get(playerId));
    }

    public void onPlayerJoin(Player player) {
        PlayerUiSession session = getOrCreate(player);
        for (UiPage hud : registry.autoOpenHuds()) {
            if (!session.suppressedHudIds().contains(hud.id()) && hasPermission(player, hud)) {
                openPage(player, hud.id());
            }
        }
        ensureRefreshLoop(player, session);
    }

    public void onPlayerQuit(Player player) {
        PlayerUiSession session = sessions.remove(player.getUniqueId());
        if (session != null) {
            teardownSession(player, session);
        }
    }

    public boolean openPage(Player player, String pageId) {
        Optional<UiPage> opt = registry.get(pageId);
        if (opt.isEmpty()) {
            return false;
        }
        UiPage page = opt.get();
        if (!hasPermission(player, page)) {
            return false;
        }

        UiPageOpenEvent openEvent = new UiPageOpenEvent(player, page);
        Bukkit.getPluginManager().callEvent(openEvent);
        if (openEvent.isCancelled()) {
            return false;
        }

        PlayerUiSession session = getOrCreate(player);
        if (page.mode() == PageMode.HUD) {
            session.suppressedHudIds().remove(page.id());
            session.activeHudIds().add(page.id());
        } else {
            openScreen(player, session, page);
        }

        ensureRefreshLoop(player, session);
        renderNow(player, session);
        return true;
    }

    private void openScreen(Player player, PlayerUiSession session, UiPage page) {
        UiPage previous = session.activeScreen();
        if (previous != null) {
            Bukkit.getPluginManager().callEvent(new UiPageCloseEvent(player, previous));
        }

        session.setActiveScreen(page);
        session.setLastHoveredButtonId(null);
        session.setCursorX(page.canvasWidth() / 2.0);
        session.setCursorY(page.canvasHeight() / 2.0);

        Location loc = player.getLocation();
        session.setAnchorYaw(loc.getYaw());
        session.setAnchorPitch(loc.getPitch());

        // Spawn an invisible, player-private marker ArmorStand seat to lock walking
        // while keeping client head-aiming silky smooth with zero camera rubber-banding.
        if (session.anchorSeat() == null || !session.anchorSeat().isValid()) {
            ArmorStand seat = loc.getWorld().spawn(loc, ArmorStand.class, stand -> {
                stand.setInvisible(true);
                stand.setGravity(false);
                stand.setMarker(true);
                stand.setInvulnerable(true);
                stand.setSilent(true);
                stand.setPersistent(false);
                stand.setVisibleByDefault(false);
            });
            player.showEntity(plugin, seat);
            seat.addPassenger(player);
            session.setAnchorSeat(seat);
        }
    }

    public boolean closeScreen(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null) {
            return false;
        }
        UiPage closed = session.activeScreen();
        session.setActiveScreen(null);
        session.setLastHoveredButtonId(null);
        releaseSeat(session);

        Bukkit.getPluginManager().callEvent(new UiPageCloseEvent(player, closed));
        renderNow(player, session);
        return true;
    }

    public boolean closeHud(Player player, String pageId) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return false;
        }
        Optional<UiPage> opt = registry.get(pageId);
        boolean removed = session.activeHudIds().remove(pageId.toLowerCase());
        if (removed) {
            session.suppressedHudIds().add(pageId.toLowerCase());
            opt.ifPresent(page -> Bukkit.getPluginManager().callEvent(new UiPageCloseEvent(player, page)));
            renderNow(player, session);
        }
        return removed;
    }

    public boolean toggleHud(Player player, String pageId) {
        PlayerUiSession session = getOrCreate(player);
        String key = pageId.toLowerCase();
        if (session.activeHudIds().contains(key)) {
            closeHud(player, key);
            return false;
        }
        return openPage(player, key);
    }

    public void setVariable(Player player, String key, String value) {
        PlayerUiSession session = getOrCreate(player);
        session.variables().put(key, value);
        renderNow(player, session);
    }

    public void handleLookMove(Player player, float newYaw, float newPitch) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null) {
            return;
        }
        if (updateCursor(player, session, newYaw, newPitch)) {
            renderNow(player, session);
        }
    }

    private boolean updateCursor(Player player, PlayerUiSession session, float newYaw, float newPitch) {
        UiPage screen = session.activeScreen();
        if (screen == null) {
            return false;
        }
        AtUiConfig.CursorConfig cursorCfg = configSupplier.get().cursor();

        double dYaw = normalizeAngle(newYaw - session.anchorYaw());
        double dPitch = newPitch - session.anchorPitch();

        double effectiveYawSpan = Math.max(8.0, cursorCfg.yawSpanDegrees() / session.sensitivity());
        double effectivePitchSpan = Math.max(6.0, cursorCfg.pitchSpanDegrees() / session.sensitivity());

        double nx = 0.5 + (dYaw / effectiveYawSpan);
        double ny = 0.5 + (dPitch / effectivePitchSpan);

        double cx = Math.max(0.0, Math.min(screen.canvasWidth() - 1.0, nx * screen.canvasWidth()));
        double cy = Math.max(0.0, Math.min(screen.canvasHeight() - 1.0, ny * screen.canvasHeight()));

        boolean moved = Math.abs(cx - session.cursorX()) >= 0.5 || Math.abs(cy - session.cursorY()) >= 0.5;
        session.setCursorX(cx);
        session.setCursorY(cy);

        UiElement.ButtonElement hovered = session.findHoveredButton(el ->
                placeholders.evaluateCondition(el.visibleIf(), player, session.variables())
        );
        String newHoverId = hovered != null ? hovered.id() : null;
        if (newHoverId != null && !newHoverId.equals(session.lastHoveredButtonId())) {
            ActionExecutor.playSound(player, cursorCfg.hoverSound(), 0.45f, cursorCfg.hoverSoundPitch());
        }
        session.setLastHoveredButtonId(newHoverId);
        return moved;
    }

    public void handleScreenClick(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null || !session.allowClickNow()) {
            return;
        }
        UiPage screen = session.activeScreen();
        UiElement.ButtonElement hovered = session.findHoveredButton(el ->
                placeholders.evaluateCondition(el.visibleIf(), player, session.variables())
        );
        if (hovered == null) {
            return;
        }

        AtUiConfig cfg = configSupplier.get();
        String sound = hovered.clickSound() != null ? hovered.clickSound() : cfg.cursor().clickSound();
        ActionExecutor.playSound(player, sound, 0.7f, cfg.cursor().clickSoundPitch());

        if (cfg.debug().logInteractions()) {
            plugin.getLogger().info("[Interaction] " + player.getName()
                    + " clicked '" + hovered.id() + "' on '" + screen.id() + "'");
        }

        actions.executeAll(player, screen, hovered.onClick(), session.variables());
        renderNow(player, session);
    }

    public void refreshAllOnlineAfterReload() {
        AtUiConfig cfg = configSupplier.get();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(plugin, task -> {
                PlayerUiSession session = getOrCreate(player);
                session.setBossBarColor(cfg.rendering().bossBarColor());

                // Drop removed pages, rebind active SCREEN if still loaded
                session.activeHudIds().removeIf(id -> registry.get(id).isEmpty());
                if (session.activeScreen() != null) {
                    Optional<UiPage> reloaded = registry.get(session.activeScreen().id());
                    if (reloaded.isPresent() && reloaded.get().mode() == PageMode.SCREEN) {
                        session.setActiveScreen(reloaded.get());
                    } else {
                        closeScreen(player);
                    }
                }
                for (UiPage hud : registry.autoOpenHuds()) {
                    if (!session.suppressedHudIds().contains(hud.id()) && hasPermission(player, hud)) {
                        session.activeHudIds().add(hud.id());
                    }
                }
                ensureRefreshLoop(player, session);
                renderNow(player, session);
            }, null);
        }
    }

    public void shutdownAll() {
        for (Map.Entry<UUID, PlayerUiSession> entry : sessions.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            teardownSession(player, entry.getValue());
        }
        sessions.clear();
    }

    public void renderNow(Player player, PlayerUiSession session) {
        if (!player.isOnline()) {
            return;
        }
        if (!session.hasAnythingVisible()) {
            if (session.isBossBarShown()) {
                player.hideBossBar(session.bossBar());
                session.setBossBarShown(false);
            }
            return;
        }

        BuiltPack pack = packSupplier.get();
        if (pack == null) {
            return;
        }

        List<UiPage> activeHuds = new ArrayList<>();
        synchronized (session.activeHudIds()) {
            for (String hudId : session.activeHudIds()) {
                registry.get(hudId)
                        .filter(p -> p.mode() == PageMode.HUD)
                        .ifPresent(activeHuds::add);
            }
        }

        UiElement.ButtonElement hovered = session.activeScreen() != null
                ? session.findHoveredButton(el ->
                        placeholders.evaluateCondition(el.visibleIf(), player, session.variables()))
                : null;

        Component frame = renderer.renderComposite(
                player,
                configSupplier.get(),
                pack,
                activeHuds,
                session.activeScreen(),
                session.cursorX(),
                session.cursorY(),
                hovered,
                session.variables()
        );

        session.bossBar().name(frame);
        if (!session.isBossBarShown()) {
            player.showBossBar(session.bossBar());
            session.setBossBarShown(true);
        }
    }

    private void ensureRefreshLoop(Player player, PlayerUiSession session) {
        if (session.refreshTask() != null && !session.refreshTask().isCancelled()) {
            return;
        }
        ScheduledTask task = player.getScheduler().runAtFixedRate(plugin, scheduled -> {
            if (!player.isOnline()) {
                scheduled.cancel();
                return;
            }
            if (!session.hasAnythingVisible()) {
                return;
            }
            if (session.activeScreen() != null) {
                Location loc = player.getLocation();
                updateCursor(player, session, loc.getYaw(), loc.getPitch());
            }
            int tick = session.nextTick();
            int interval = computeRefreshInterval(session);
            if (tick % interval == 0) {
                renderNow(player, session);
            }
        }, () -> releaseSeat(session), 2L, 1L);
        session.setRefreshTask(task);
    }

    private int computeRefreshInterval(PlayerUiSession session) {
        if (session.activeScreen() != null) {
            return Math.max(1, session.activeScreen().refreshTicks());
        }
        int minTicks = 10;
        synchronized (session.activeHudIds()) {
            for (String id : session.activeHudIds()) {
                Optional<UiPage> page = registry.get(id);
                if (page.isPresent()) {
                    minTicks = Math.min(minTicks, page.get().refreshTicks());
                }
            }
        }
        return Math.max(1, minTicks);
    }

    private void teardownSession(Player player, PlayerUiSession session) {
        if (session.refreshTask() != null) {
            session.refreshTask().cancel();
            session.setRefreshTask(null);
        }
        releaseSeat(session);
        if (player != null && session.isBossBarShown()) {
            player.hideBossBar(session.bossBar());
            session.setBossBarShown(false);
        }
    }

    private static void releaseSeat(PlayerUiSession session) {
        ArmorStand seat = session.anchorSeat();
        session.setAnchorSeat(null);
        if (seat != null && seat.isValid()) {
            seat.eject();
            seat.remove();
        }
    }

    private static boolean hasPermission(Player player, UiPage page) {
        return page.permission() == null || page.permission().isBlank() || player.hasPermission(page.permission());
    }

    private static double normalizeAngle(double angle) {
        double a = angle % 360.0;
        if (a > 180.0) a -= 360.0;
        if (a < -180.0) a += 360.0;
        return a;
    }
}
