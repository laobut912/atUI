package dev.atui.session;

import dev.atui.action.ActionExecutor;
import dev.atui.api.UiPageCloseEvent;
import dev.atui.api.UiPageOpenEvent;
import dev.atui.bedrock.BedrockBridge;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.PageRegistry;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.render.BossBarCanvasRenderer;
import dev.atui.text.PlaceholderEngine;
import dev.atui.user.PlayerPrefs;
import dev.atui.user.PlayerPrefsStore;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Coordinates per-player HUDs, persistent {@link PlayerPrefs}, interactive SCREEN sessions,
 * In-Game HUD Editor mode, client-only camera anchor seats, and Folia-safe refresh loops.
 */
public final class SessionManager {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final Plugin plugin;
    private final PageRegistry registry;
    private final PlaceholderEngine placeholders;
    private final BossBarCanvasRenderer renderer;
    private final ActionExecutor actions;
    private final PlayerPrefsStore prefsStore;
    private final BedrockBridge bedrockBridge;
    private final SharedSessionManager sharedSessions;
    private final Supplier<AtUiConfig> configSupplier;
    private final Supplier<BuiltPack> packSupplier;

    private final Map<UUID, PlayerUiSession> sessions = new ConcurrentHashMap<>();

    public SessionManager(
            Plugin plugin,
            PageRegistry registry,
            PlaceholderEngine placeholders,
            BossBarCanvasRenderer renderer,
            ActionExecutor actions,
            PlayerPrefsStore prefsStore,
            BedrockBridge bedrockBridge,
            SharedSessionManager sharedSessions,
            Supplier<AtUiConfig> configSupplier,
            Supplier<BuiltPack> packSupplier
    ) {
        this.plugin = plugin;
        this.registry = registry;
        this.placeholders = placeholders;
        this.renderer = renderer;
        this.actions = actions;
        this.prefsStore = prefsStore;
        this.bedrockBridge = bedrockBridge;
        this.sharedSessions = sharedSessions;
        this.configSupplier = configSupplier;
        this.packSupplier = packSupplier;
    }

    public PlayerUiSession getOrCreate(Player player) {
        AtUiConfig cfg = configSupplier.get();
        return sessions.computeIfAbsent(player.getUniqueId(), id -> {
            PlayerPrefs prefs = prefsStore.loadOrCreate(id, cfg.cursor().defaultSensitivity());
            return new PlayerUiSession(id, prefs, cfg.rendering().bossBarColor());
        });
    }

    public Optional<PlayerUiSession> get(UUID playerId) {
        return Optional.ofNullable(sessions.get(playerId));
    }

    public void onPlayerJoin(Player player) {
        PlayerUiSession session = getOrCreate(player);
        for (UiPage hud : registry.autoOpenHuds()) {
            if (!session.prefs().isHudDisabled(hud.id()) && hasPermission(player, hud)) {
                openPage(player, hud.id());
            }
        }
        ensureRefreshLoop(player, session);
    }

    public void onPlayerQuit(Player player) {
        sharedSessions.leave(player.getUniqueId()).ifPresent(this::renderSharedSession);
        PlayerUiSession session = sessions.remove(player.getUniqueId());
        if (session != null) {
            teardownSession(player, session);
        }
        prefsStore.unload(player.getUniqueId());
    }

    public boolean openPage(Player player, String pageId) {
        return openPage(player, pageId, false);
    }

    public boolean openPage(Player player, String pageId, boolean bypassPermission) {
        Optional<UiPage> opt = registry.get(pageId);
        if (opt.isEmpty()) {
            return false;
        }
        UiPage page = opt.get();
        if (!bypassPermission && !hasPermission(player, page)) {
            return false;
        }

        UiPageOpenEvent openEvent = new UiPageOpenEvent(player, page);
        Bukkit.getPluginManager().callEvent(openEvent);
        if (openEvent.isCancelled()) {
            return false;
        }

        PlayerUiSession session = getOrCreate(player);
        if (page.mode() == PageMode.HUD) {
            if (session.prefs().isHudDisabled(page.id())) {
                session.prefs().setHudDisabled(page.id(), false);
                savePrefsAsync(session.prefs());
            }
            session.activeHudIds().add(page.id());
        } else {
            if (session.isEditingHud()) {
                closeHudEditor(player, true);
            }
            if (page.shared()) {
                sharedSessions.getOrCreateForHost(player.getUniqueId(), player.getName(), page);
            }
            if (bedrockBridge != null && bedrockBridge.isBedrockPlayer(player.getUniqueId())) {
                Map<String, String> effVars = effectiveVars(player, session);
                if (bedrockBridge.openScreenAsForm(player, page, effVars, (p, btn) -> {
                    actions.executeAll(p, page, btn.onClick(), currentEffectiveVars(p));
                    // Re-open shared Bedrock SimpleForm smoothly unless the button explicitly closes or switches dialogs
                    if (page.shared() && !exitsOrSwitchesForm(btn.onClick())
                            && sharedSessions.getForPlayer(p.getUniqueId()).isPresent()) {
                        p.getScheduler().runDelayed(plugin, t -> {
                            if (p.isOnline() && sharedSessions.getForPlayer(p.getUniqueId()).isPresent()) {
                                openPage(p, page.id(), true);
                            }
                        }, null, 2L);
                    }
                })) {
                    return true;
                }
            }
            openScreen(player, session, page);
        }

        ensureRefreshLoop(player, session);
        renderNow(player, session);
        return true;
    }

    private UiPage effectivePage(UiPage page) {
        if (page == null) {
            return null;
        }
        return page.scaled(configSupplier.get().rendering().scaleFor(page.mode()));
    }

    private void openScreen(Player player, PlayerUiSession session, UiPage page) {
        UiPage previous = session.activeScreen();
        if (previous != null) {
            Bukkit.getPluginManager().callEvent(new UiPageCloseEvent(player, previous));
        }

        UiPage scaledPage = effectivePage(page);
        session.setActiveScreen(scaledPage);
        session.invalidateLastFrame();
        session.markScreenOpened();
        session.setLastHoveredButtonId(null);
        session.setScrollOffset(0);
        session.setCursorX(scaledPage.canvasWidth() / 2.0);
        session.setCursorY(scaledPage.canvasHeight() * 0.47);
        session.clearLastLook();

        ensureAnchorSeat(player, session);
    }

    public boolean closeScreen(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null) {
            return false;
        }
        UiPage closed = session.activeScreen();
        session.setActiveScreen(null);
        session.setLastHoveredButtonId(null);
        if (!session.isEditingHud()) {
            releaseSeat(session);
        }
        if (closed.shared()) {
            sharedSessions.leave(player.getUniqueId()).ifPresent(this::renderSharedSession);
        }

        Bukkit.getPluginManager().callEvent(new UiPageCloseEvent(player, closed));
        renderNow(player, session);
        return true;
    }

    public boolean closeHud(Player player, String pageId) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return false;
        }
        String key = pageId.toLowerCase(Locale.ROOT);
        Optional<UiPage> opt = registry.get(key);
        boolean removed = session.activeHudIds().remove(key);
        if (removed) {
            session.prefs().setHudDisabled(key, true);
            savePrefsAsync(session.prefs());
            opt.ifPresent(page -> Bukkit.getPluginManager().callEvent(new UiPageCloseEvent(player, page)));
            renderNow(player, session);
        }
        return removed;
    }

    public boolean toggleHud(Player player, String pageId) {
        PlayerUiSession session = getOrCreate(player);
        String key = pageId.toLowerCase(Locale.ROOT);
        if (session.activeHudIds().contains(key)) {
            closeHud(player, key);
            return false;
        }
        return openPage(player, key);
    }

    public void setSensitivity(Player player, double sensitivity) {
        PlayerUiSession session = getOrCreate(player);
        session.setSensitivity(sensitivity);
        savePrefsAsync(session.prefs());
    }

    public boolean setHudTheme(Player player, String hudId, String theme) {
        Optional<UiPage> opt = registry.get(hudId);
        if (opt.isEmpty() || opt.get().mode() != PageMode.HUD) {
            return false;
        }
        UiPage hud = opt.get();
        if (!hud.hasTheme(theme)) {
            return false;
        }
        PlayerUiSession session = getOrCreate(player);
        session.prefs().setTheme(hud.id(), hud.normalizeTheme(theme));
        savePrefsAsync(session.prefs());
        renderNow(player, session);
        return true;
    }

    public boolean setHudOffset(Player player, String hudId, int offsetX, int offsetY) {
        Optional<UiPage> opt = registry.get(hudId);
        if (opt.isEmpty() || opt.get().mode() != PageMode.HUD) {
            return false;
        }
        UiPage hud = opt.get();
        int clampedX = Math.max(-240, Math.min(240, offsetX));
        BuiltPack pack = packSupplier.get();
        int snappedY = pack != null ? pack.snapHudOffsetY(offsetY) : 0;

        PlayerUiSession session = getOrCreate(player);
        session.prefs().setOffset(hud.id(), clampedX, snappedY);
        savePrefsAsync(session.prefs());
        renderNow(player, session);
        return true;
    }

    public void resetHudLayout(Player player, String optionalHudId) {
        PlayerUiSession session = getOrCreate(player);
        if (optionalHudId == null || optionalHudId.isBlank()) {
            session.prefs().resetAllLayouts();
        } else {
            session.prefs().resetLayout(optionalHudId);
        }
        savePrefsAsync(session.prefs());
        renderNow(player, session);
    }

    // -------------------------------------------------------------------------
    // In-Game HUD Editor Mode
    // -------------------------------------------------------------------------

    public boolean openHudEditor(Player player, String optionalHudId) {
        List<UiPage> allHuds = registry.byMode(PageMode.HUD).stream()
                .filter(h -> hasPermission(player, h))
                .toList();
        if (allHuds.isEmpty()) {
            return false;
        }

        PlayerUiSession session = getOrCreate(player);
        if (session.activeScreen() != null) {
            closeScreen(player);
        }

        UiPage target = null;
        if (optionalHudId != null && !optionalHudId.isBlank()) {
            target = allHuds.stream()
                    .filter(h -> h.id().equalsIgnoreCase(optionalHudId))
                    .findFirst()
                    .orElse(null);
        }
        if (target == null) {
            target = allHuds.stream()
                    .filter(h -> session.activeHudIds().contains(h.id()))
                    .findFirst()
                    .orElse(allHuds.get(0));
        }

        // Ensure target HUD is visible so the player sees live changes
        session.activeHudIds().add(target.id());
        session.prefs().setHudDisabled(target.id(), false);

        PlayerPrefs.HudLayout cur = session.prefs().layoutFor(target.id());
        session.setEditingHud(target.id(), cur.offsetX(), cur.offsetY());
        ensureAnchorSeat(player, session);
        ensureRefreshLoop(player, session);
        renderNow(player, session);
        sendHudEditorActionBar(player, session, target);
        ActionExecutor.playSound(player, "minecraft:ui.button.click", 0.6f, 1.4f);
        return true;
    }

    public void closeHudEditor(Player player, boolean save) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isEditingHud()) {
            return;
        }
        session.clearEditingHud();
        if (session.activeScreen() == null) {
            releaseSeat(session);
        }
        if (save) {
            savePrefsAsync(session.prefs());
            player.sendActionBar(MINI.deserialize("<green>✓ Đã lưu bố cục & màu sắc HUD cá nhân!</green>"));
            ActionExecutor.playSound(player, "minecraft:entity.experience_orb.pickup", 0.6f, 1.3f);
        }
        renderNow(player, session);
    }

    public void handleHudEditorLeftClick(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isEditingHud() || !session.allowClickNow()) {
            return;
        }
        List<UiPage> huds = registry.byMode(PageMode.HUD).stream()
                .filter(h -> hasPermission(player, h))
                .toList();
        if (huds.isEmpty()) {
            return;
        }
        int idx = 0;
        for (int i = 0; i < huds.size(); i++) {
            if (huds.get(i).id().equalsIgnoreCase(session.editingHudId())) {
                idx = (i + 1) % huds.size();
                break;
            }
        }
        UiPage next = huds.get(idx);
        session.activeHudIds().add(next.id());
        PlayerPrefs.HudLayout cur = session.prefs().layoutFor(next.id());
        session.setEditingHud(next.id(), cur.offsetX(), cur.offsetY());
        Location loc = player.getLocation();
        session.setAnchorYaw(loc.getYaw());
        session.setAnchorPitch(loc.getPitch());
        ActionExecutor.playSound(player, "minecraft:ui.button.click", 0.6f, 1.5f);
        sendHudEditorActionBar(player, session, next);
        renderNow(player, session);
    }

    public void handleHudEditorRightClick(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isEditingHud() || !session.allowClickNow()) {
            return;
        }
        Optional<UiPage> opt = registry.get(session.editingHudId());
        if (opt.isEmpty()) {
            return;
        }
        UiPage hud = opt.get();
        List<String> themes = hud.themeNames();
        if (themes.size() <= 1) {
            player.sendActionBar(MINI.deserialize("<yellow>HUD '" + hud.id() + "' chỉ có 1 theme (default).</yellow>"));
            return;
        }
        String current = hud.normalizeTheme(session.prefs().layoutFor(hud.id()).theme());
        int nextIdx = (themes.indexOf(current) + 1) % themes.size();
        String nextTheme = themes.get(nextIdx);
        session.prefs().setTheme(hud.id(), nextTheme);
        ActionExecutor.playSound(player, "minecraft:block.amethyst_block.chime", 0.7f, 1.2f);
        sendHudEditorActionBar(player, session, hud);
        renderNow(player, session);
    }

    public void handleHudEditorReset(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isEditingHud()) {
            return;
        }
        String hudId = session.editingHudId();
        session.prefs().resetLayout(hudId);
        session.setEditingHud(hudId, 0, 0);
        Location loc = player.getLocation();
        session.setAnchorYaw(loc.getYaw());
        session.setAnchorPitch(loc.getPitch());
        ActionExecutor.playSound(player, "minecraft:ui.button.click", 0.6f, 0.9f);
        registry.get(hudId).ifPresent(hud -> sendHudEditorActionBar(player, session, hud));
        renderNow(player, session);
    }

    public void handleHudEditorToggle(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isEditingHud()) {
            return;
        }
        String hudId = session.editingHudId();
        toggleHud(player, hudId);
        ActionExecutor.playSound(player, "minecraft:ui.button.click", 0.6f, 1.0f);
        registry.get(hudId).ifPresent(hud -> sendHudEditorActionBar(player, session, hud));
    }

    private void updateHudEditorDrag(Player player, PlayerUiSession session, float newYaw, float newPitch) {
        Optional<UiPage> opt = registry.get(session.editingHudId());
        if (opt.isEmpty()) {
            return;
        }
        UiPage hud = opt.get();
        if (!hud.movable()) {
            return;
        }
        AtUiConfig.CursorConfig cursorCfg = configSupplier.get().cursor();
        double dYaw = normalizeAngle(newYaw - session.anchorYaw());
        double dPitch = newPitch - session.anchorPitch();

        double sens = session.sensitivity();
        int deltaX = (int) Math.round((dYaw / Math.max(8.0, cursorCfg.yawSpanDegrees() / sens)) * hud.canvasWidth());
        int deltaY = (int) Math.round((dPitch / Math.max(6.0, cursorCfg.pitchSpanDegrees() / sens)) * hud.canvasHeight());

        int newX = Math.max(-240, Math.min(240, session.editBaseOffsetX() + deltaX));
        BuiltPack pack = packSupplier.get();
        int newY = pack != null ? pack.snapHudOffsetY(session.editBaseOffsetY() + deltaY) : 0;

        PlayerPrefs.HudLayout cur = session.prefs().layoutFor(hud.id());
        if (cur.offsetX() != newX || cur.offsetY() != newY) {
            session.prefs().setOffset(hud.id(), newX, newY);
            sendHudEditorActionBar(player, session, hud);
            renderNow(player, session);
        }
    }

    private void sendHudEditorActionBar(Player player, PlayerUiSession session, UiPage hud) {
        PlayerPrefs.HudLayout l = session.prefs().layoutFor(hud.id());
        boolean visible = session.activeHudIds().contains(hud.id());
        String visTag = visible ? "<green>BẬT</green>" : "<red>TẮT</red>";
        String text = "<aqua><bold>HUD Editor</bold></aqua> <white>" + hud.id() + "</white> (" + visTag + ")"
                + " <dark_gray>|</dark_gray> <gray>Theme:</gray> <yellow>" + hud.normalizeTheme(l.theme()) + "</yellow>"
                + " <dark_gray>|</dark_gray> <gray>XY:</gray> <aqua>" + l.offsetX() + "," + l.offsetY() + "</aqua>"
                + " <dark_gray>|</dark_gray> <gray>L-Click:HUD R-Click:Theme Q:Ẩn/Hiện F:Reset Shift:Lưu</gray>";
        player.sendActionBar(MINI.deserialize(text));
    }

    // -------------------------------------------------------------------------
    // Cursor, Variables & Lifecycle
    // -------------------------------------------------------------------------

    public void setVariable(Player player, String key, String value) {
        PlayerUiSession session = getOrCreate(player);
        session.variables().put(key, value);
        renderNow(player, session);
    }

    public void setSharedVariable(Player player, String key, String value) {
        Optional<SharedSession> shared = sharedSessions.getForPlayer(player.getUniqueId());
        if (shared.isPresent()) {
            shared.get().setVar(key, value);
            renderSharedSession(shared.get());
        } else {
            setVariable(player, key, value);
        }
    }

    public void incrementVariable(Player player, String key, int delta) {
        Optional<SharedSession> shared = sharedSessions.getForPlayer(player.getUniqueId());
        if (shared.isPresent()) {
            shared.get().incrementVar(key, delta);
            renderSharedSession(shared.get());
        } else {
            PlayerUiSession session = getOrCreate(player);
            int cur = 0;
            try {
                cur = Integer.parseInt(session.variables().getOrDefault(key, "0").trim());
            } catch (NumberFormatException ignored) {
                cur = 0;
            }
            session.variables().put(key, String.valueOf(cur + delta));
            renderNow(player, session);
        }
    }

    public void advanceSharedTurn(Player player) {
        sharedSessions.getForPlayer(player.getUniqueId()).ifPresent(s -> {
            s.advanceTurn();
            renderSharedSession(s);
        });
    }

    public void resetSharedSession(Player player) {
        sharedSessions.getForPlayer(player.getUniqueId()).ifPresent(s -> {
            s.resetState();
            renderSharedSession(s);
        });
    }

    public void broadcastSharedMessage(Player sender, Component message) {
        Optional<SharedSession> shared = sharedSessions.getForPlayer(sender.getUniqueId());
        if (shared.isEmpty()) {
            sender.sendMessage(message);
            return;
        }
        for (UUID memberId : shared.get().participantIds()) {
            Player member = Bukkit.getPlayer(memberId);
            if (member != null && member.isOnline()) {
                member.sendMessage(message);
            }
        }
    }

    public void renderSharedSession(SharedSession shared) {
        for (UUID memberId : shared.participantIds()) {
            Player member = Bukkit.getPlayer(memberId);
            if (member != null && member.isOnline()) {
                member.getScheduler().run(plugin, task -> {
                    PlayerUiSession s = sessions.get(memberId);
                    if (s != null) {
                        renderNow(member, s);
                    }
                }, null);
            }
        }
    }

    public Map<String, String> currentEffectiveVars(Player player) {
        return effectiveVars(player, getOrCreate(player));
    }

    private static boolean exitsOrSwitchesForm(List<String> clickActions) {
        if (clickActions == null) return false;
        for (String a : clickActions) {
            if (a == null) continue;
            String low = a.trim().toLowerCase(Locale.ROOT);
            if (low.startsWith("[close]") || low.startsWith("[open]")
                    || low.startsWith("[input]") || low.startsWith("[confirm]")) {
                return true;
            }
        }
        return false;
    }

    public Map<String, String> effectiveVars(Player player, PlayerUiSession session) {
        Optional<SharedSession> shared = sharedSessions.getForPlayer(player.getUniqueId());
        if (shared.isPresent()) {
            return shared.get().buildEffectiveVars(player.getUniqueId(), session.variables());
        }
        return session.variables();
    }

    public void scrollScreen(Player player, int delta) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null) {
            return;
        }
        setScreenScroll(player, session.scrollOffset() + delta);
    }

    public void setScreenScroll(Player player, int value) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null) {
            return;
        }
        int max = Math.max(0, session.activeScreen().maxScroll());
        int clamped = Math.max(0, Math.min(max, value));
        if (clamped != session.scrollOffset()) {
            session.setScrollOffset(clamped);
            ActionExecutor.playSound(player, "minecraft:ui.button.click", 0.35f, 1.65f);
            renderNow(player, session);
        }
    }

    public void handleLookMove(Player player, float newYaw, float newPitch) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.isCapturingLook()) {
            return;
        }
        if (session.isEditingHud()) {
            updateHudEditorDrag(player, session, newYaw, newPitch);
            return;
        }
        if (updateCursor(player, session, newYaw, newPitch)) {
            long elapsedNs = System.nanoTime() - session.lastRenderNanos();
            if (elapsedNs >= 16_000_000L) {
                renderNow(player, session);
            }
        }
    }

    private boolean updateCursor(Player player, PlayerUiSession session, float newYaw, float newPitch) {
        UiPage screen = session.activeScreen();
        if (screen == null) {
            return false;
        }
        if (!session.hasLastLook()) {
            session.setLastLook(newYaw, newPitch);
            return false;
        }
        double dYaw = normalizeAngle(newYaw - session.lastYaw());
        double dPitch = newPitch - session.lastPitch();
        session.setLastLook(newYaw, newPitch);

        if (Math.abs(dYaw) < 1e-4 && Math.abs(dPitch) < 1e-4) {
            return false;
        }

        AtUiConfig.CursorConfig cursorCfg = configSupplier.get().cursor();
        double effectiveYawSpan = Math.max(8.0, cursorCfg.yawSpanDegrees() / session.sensitivity());
        double effectivePitchSpan = Math.max(6.0, cursorCfg.pitchSpanDegrees() / session.sensitivity());

        double prevX = session.cursorX();
        double prevY = session.cursorY();
        double cx = Math.max(0.0, Math.min(screen.canvasWidth() - 1.0,
                prevX + (dYaw / effectiveYawSpan) * screen.canvasWidth()));
        double cy = Math.max(0.0, Math.min(screen.canvasHeight() - 1.0,
                prevY + (dPitch / effectivePitchSpan) * screen.canvasHeight()));

        session.setCursorX(cx);
        session.setCursorY(cy);

        int yStep = Math.max(1, configSupplier.get().rendering().cursorYStep());
        boolean pixelMoved = Math.round(cx) != Math.round(prevX)
                || (Math.round(cy / yStep) != Math.round(prevY / yStep));

        Map<String, String> vars = effectiveVars(player, session);
        UiElement.ButtonElement hovered = session.findHoveredButton(el ->
                placeholders.evaluateCondition(el.visibleIf(), player, vars)
        );
        String newHoverId = hovered != null ? hovered.id() : null;
        boolean hoverChanged = !java.util.Objects.equals(newHoverId, session.lastHoveredButtonId());
        if (newHoverId != null && hoverChanged) {
            ActionExecutor.playSound(player, cursorCfg.hoverSound(), 0.45f, cursorCfg.hoverSoundPitch());
        }
        session.setLastHoveredButtonId(newHoverId);
        return pixelMoved || hoverChanged;
    }

    public void handleScreenClick(Player player) {
        PlayerUiSession session = sessions.get(player.getUniqueId());
        if (session == null || session.activeScreen() == null || !session.allowClickNow()) {
            return;
        }
        UiPage screen = session.activeScreen();
        Map<String, String> vars = effectiveVars(player, session);
        UiElement.ButtonElement hovered = session.findHoveredButton(el ->
                placeholders.evaluateCondition(el.visibleIf(), player, vars)
        );
        if (hovered == null) {
            return;
        }

        AtUiConfig cfg = configSupplier.get();
        String sound = hovered.clickSound() != null ? hovered.clickSound() : cfg.cursor().clickSound();
        ActionExecutor.playSound(player, sound, 0.7f, cfg.cursor().clickSoundPitch());
        session.recordButtonClick(hovered.id());

        if (cfg.debug().logInteractions()) {
            plugin.getLogger().info("[Interaction] " + player.getName()
                    + " clicked '" + hovered.id() + "' on '" + screen.id() + "'");
        }

        actions.executeAll(player, screen, hovered.onClick(), vars);
        renderNow(player, session);
    }

    public void refreshAllOnlineAfterReload() {
        AtUiConfig cfg = configSupplier.get();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(plugin, task -> {
                PlayerUiSession session = getOrCreate(player);
                session.setBossBarColor(cfg.rendering().bossBarColor());
                session.invalidateLastFrame();

                session.activeHudIds().removeIf(id -> registry.get(id).isEmpty());
                if (session.activeScreen() != null) {
                    Optional<UiPage> reloaded = registry.get(session.activeScreen().id());
                    if (reloaded.isPresent() && reloaded.get().mode() == PageMode.SCREEN) {
                        session.setActiveScreen(effectivePage(reloaded.get()));
                    } else {
                        closeScreen(player);
                    }
                }
                for (UiPage hud : registry.autoOpenHuds()) {
                    if (!session.prefs().isHudDisabled(hud.id()) && hasPermission(player, hud)) {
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
        if (sharedSessions != null) {
            sharedSessions.clearAll();
        }
        prefsStore.saveAllSync();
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
                        .map(this::effectivePage)
                        .ifPresent(activeHuds::add);
            }
        }

        Map<String, String> vars = effectiveVars(player, session);

        // Bedrock HUD fallback: send crisp text summary to ActionBar instead of Java PUA BossBar glyphs
        if (bedrockBridge != null && bedrockBridge.isBedrockPlayer(player.getUniqueId())) {
            if (configSupplier.get().bedrock().hudActionbarFallback() && !activeHuds.isEmpty()) {
                String summary = bedrockBridge.buildHudFallbackSummary(player, activeHuds, vars);
                if (!summary.isEmpty()) {
                    player.sendActionBar(Component.text(summary));
                }
            }
            return;
        }

        UiElement.ButtonElement hovered = session.activeScreen() != null
                ? session.findHoveredButton(el ->
                        placeholders.evaluateCondition(el.visibleIf(), player, vars))
                : null;

        Component frame = renderer.renderComposite(
                player,
                configSupplier.get(),
                pack,
                session.prefs(),
                activeHuds,
                session.activeScreen(),
                session.cursorX(),
                session.cursorY(),
                hovered,
                vars,
                session.motion(),
                session.screenOpenedAtMs(),
                session.activeClickedButtonId(System.currentTimeMillis()),
                session.scrollOffset(),
                session
        );

        session.markRenderedNow();
        session.updateBossBarIfChanged(frame);
        if (!session.isBossBarShown()) {
            player.showBossBar(session.bossBar());
            session.setBossBarShown(true);
        }
    }

    private void ensureAnchorSeat(Player player, PlayerUiSession session) {
        Location loc = player.getLocation();
        session.setAnchorYaw(loc.getYaw());
        session.setAnchorPitch(loc.getPitch());
        session.setLastLook(loc.getYaw(), loc.getPitch());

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

    private void ensureRefreshLoop(Player player, PlayerUiSession session) {
        if (session.refreshTask() != null && !session.refreshTask().isCancelled()) {
            return;
        }
        ScheduledTask task = player.getScheduler().runAtFixedRate(plugin, scheduled -> {
            if (!player.isOnline()) {
                scheduled.cancel();
                return;
            }
            if (!session.hasAnythingVisible() && !session.isEditingHud()) {
                return;
            }
            boolean cursorChangedThisTick = false;
            if (session.isEditingHud()) {
                Location loc = player.getLocation();
                updateHudEditorDrag(player, session, loc.getYaw(), loc.getPitch());
            } else if (session.activeScreen() != null) {
                Location loc = player.getLocation();
                cursorChangedThisTick = updateCursor(player, session, loc.getYaw(), loc.getPitch());
            }
            int tick = session.nextTick();
            if (session.activeScreen() != null) {
                long nowMs = System.currentTimeMillis();
                boolean animating = (nowMs - session.screenOpenedAtMs() <= 260L)
                        || session.activeClickedButtonId(nowMs) != null;
                boolean duePeriodic = (tick % 5 == 0);
                if (cursorChangedThisTick || animating || duePeriodic) {
                    if (System.nanoTime() - session.lastRenderNanos() >= 12_000_000L || cursorChangedThisTick) {
                        renderNow(player, session);
                    }
                }
            } else {
                int interval = computeRefreshInterval(session);
                if (tick % interval == 0) {
                    renderNow(player, session);
                    if (session.isEditingHud() && tick % 20 == 0) {
                        registry.get(session.editingHudId()).ifPresent(hud -> sendHudEditorActionBar(player, session, hud));
                    }
                }
            }
        }, () -> releaseSeat(session), 2L, 1L);
        session.setRefreshTask(task);
    }

    private int computeRefreshInterval(PlayerUiSession session) {
        if (session.activeScreen() != null || session.isEditingHud()) {
            return 1;
        }
        if (session.motion().hasActiveAnimations()) {
            return 2;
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

    private void savePrefsAsync(PlayerPrefs prefs) {
        Bukkit.getAsyncScheduler().runNow(plugin, task -> prefsStore.saveSync(prefs));
    }

    private void teardownSession(Player player, PlayerUiSession session) {
        if (session.refreshTask() != null) {
            session.refreshTask().cancel();
            session.setRefreshTask(null);
        }
        session.clearEditingHud();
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
