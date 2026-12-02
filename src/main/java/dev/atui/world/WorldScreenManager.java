package dev.atui.world;

import dev.atui.action.ActionExecutor;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageRegistry;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.render.BossBarCanvasRenderer;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Manages placed 3D interactive {@link WorldScreen}s in Minecraft worlds using Paper's
 * native {@link TextDisplay} and {@link Interaction} entities with Folia-safe region scheduling.
 */
public final class WorldScreenManager {

    /** At userScale=1.0, 480px canvas spans 3.0 blocks wide (0.00625 blocks/pixel). */
    private static final float BASE_DISPLAY_SCALE = 0.25f;
    private static final double BASE_BLOCKS_PER_PIXEL = 0.025 * BASE_DISPLAY_SCALE;

    public record ButtonHitTarget(String screenId, String buttonId) {}

    private static final class ActiveEntities {
        TextDisplay display;
        final List<Interaction> hitboxes = new ArrayList<>();
    }

    private final Plugin plugin;
    private final PageRegistry registry;
    private final BossBarCanvasRenderer renderer;
    private final ActionExecutor actions;
    private final WorldScreenStore store;
    private final Supplier<AtUiConfig> configSupplier;
    private final Supplier<BuiltPack> packSupplier;
    private final NamespacedKey screenKey;
    private final NamespacedKey buttonKey;

    private final Map<String, WorldScreen> screens = new ConcurrentHashMap<>();
    private final Map<String, ActiveEntities> spawned = new ConcurrentHashMap<>();
    private final Map<UUID, ButtonHitTarget> hitboxLookup = new ConcurrentHashMap<>();
    private final Map<UUID, Long> clickCooldowns = new ConcurrentHashMap<>();
    private ScheduledTask refreshTask;

    public WorldScreenManager(
            Plugin plugin,
            PageRegistry registry,
            BossBarCanvasRenderer renderer,
            ActionExecutor actions,
            WorldScreenStore store,
            Supplier<AtUiConfig> configSupplier,
            Supplier<BuiltPack> packSupplier
    ) {
        this.plugin = plugin;
        this.registry = registry;
        this.renderer = renderer;
        this.actions = actions;
        this.store = store;
        this.configSupplier = configSupplier;
        this.packSupplier = packSupplier;
        this.screenKey = new NamespacedKey(plugin, "world_screen_id");
        this.buttonKey = new NamespacedKey(plugin, "world_button_id");
    }

    public void loadAndSpawnAll() {
        despawnAll();
        screens.clear();
        for (WorldScreen ws : store.loadAll()) {
            screens.put(ws.id().toLowerCase(Locale.ROOT), ws);
            spawnScreen(ws);
        }
        startRefreshLoop();
    }

    public WorldScreen placeScreen(String pageId, Location centerLocation, WallFacing facing, float scale, String theme) {
        String id = generateUniqueId(pageId);
        WorldScreen ws = new WorldScreen(
                id,
                pageId.toLowerCase(Locale.ROOT),
                centerLocation.getWorld().getName(),
                centerLocation.getX(),
                centerLocation.getY(),
                centerLocation.getZ(),
                facing,
                scale,
                theme
        );
        screens.put(id, ws);
        persistAsync();
        spawnScreen(ws);
        startRefreshLoop();
        return ws;
    }

    public boolean removeScreen(String id) {
        if (id == null) return false;
        String key = id.toLowerCase(Locale.ROOT);
        WorldScreen removed = screens.remove(key);
        if (removed == null) {
            return false;
        }
        despawnScreen(key);
        persistAsync();
        return true;
    }

    public void reloadAll() {
        despawnAll();
        for (WorldScreen ws : screens.values()) {
            spawnScreen(ws);
        }
        startRefreshLoop();
    }

    public Collection<WorldScreen> all() {
        Map<String, WorldScreen> sorted = new LinkedHashMap<>();
        screens.keySet().stream().sorted().forEach(k -> sorted.put(k, screens.get(k)));
        return Collections.unmodifiableCollection(sorted.values());
    }

    public Optional<WorldScreen> get(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(screens.get(id.toLowerCase(Locale.ROOT)));
    }

    public Optional<ButtonHitTarget> resolveHitbox(Interaction interaction) {
        if (interaction == null) {
            return Optional.empty();
        }
        ButtonHitTarget direct = hitboxLookup.get(interaction.getUniqueId());
        if (direct != null) {
            return Optional.of(direct);
        }
        String sid = interaction.getPersistentDataContainer().get(screenKey, PersistentDataType.STRING);
        String bid = interaction.getPersistentDataContainer().get(buttonKey, PersistentDataType.STRING);
        if (sid != null && bid != null) {
            return Optional.of(new ButtonHitTarget(sid, bid));
        }
        return Optional.empty();
    }

    public void handleButtonClick(Player player, ButtonHitTarget target) {
        long now = System.currentTimeMillis();
        Long last = clickCooldowns.get(player.getUniqueId());
        if (last != null && now - last < 160L) {
            return;
        }
        clickCooldowns.put(player.getUniqueId(), now);

        WorldScreen ws = screens.get(target.screenId().toLowerCase(Locale.ROOT));
        if (ws == null) {
            return;
        }
        Optional<UiPage> pageOpt = registry.get(ws.pageId());
        if (pageOpt.isEmpty()) {
            return;
        }
        UiPage page = pageOpt.get();
        Optional<UiElement.ButtonElement> btnOpt = page.buttons().stream()
                .filter(b -> b.id().equals(target.buttonId()))
                .findFirst();
        if (btnOpt.isEmpty()) {
            return;
        }
        UiElement.ButtonElement btn = btnOpt.get();
        AtUiConfig cfg = configSupplier.get();
        String sound = btn.clickSound() != null ? btn.clickSound() : cfg.cursor().clickSound();
        ActionExecutor.playSound(player, sound, 0.7f, cfg.cursor().clickSoundPitch());
        actions.executeAll(player, page, btn.onClick(), Map.of());
    }

    public void shutdown() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
        despawnAll();
        store.saveAll(screens.values());
    }

    private void spawnScreen(WorldScreen ws) {
        World world = Bukkit.getWorld(ws.worldName());
        if (world == null) {
            return;
        }
        Optional<UiPage> pageOpt = registry.get(ws.pageId());
        if (pageOpt.isEmpty()) {
            return;
        }
        UiPage page = pageOpt.get();
        Location centerLoc = new Location(world, ws.x(), ws.y(), ws.z());

        Bukkit.getRegionScheduler().run(plugin, centerLoc, task -> {
            despawnEntitiesNow(ws.id());
            BuiltPack pack = packSupplier.get();
            if (pack == null) {
                return;
            }

            AtUiConfig cfg = configSupplier.get();
            double blocksPerPx = BASE_BLOCKS_PER_PIXEL * ws.scale();
            double heightBlocks = page.canvasHeight() * blocksPerPx;
            Location topCenter = centerLoc.clone().add(0, heightBlocks / 2.0, 0);
            topCenter.setYaw(ws.facing().displayYaw());
            topCenter.setPitch(0f);

            float dispScale = BASE_DISPLAY_SCALE * ws.scale();
            Component initialFrame = renderer.renderWorldPage(page, pack, ws.theme());

            ActiveEntities active = new ActiveEntities();
            TextDisplay display = world.spawn(topCenter, TextDisplay.class, td -> {
                td.text(initialFrame);
                td.setBillboard(Display.Billboard.FIXED);
                td.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                td.setDefaultBackground(false);
                td.setLineWidth(4096);
                td.setSeeThrough(false);
                td.setShadowed(false);
                td.setViewRange(cfg.worldScreens().viewRange());
                td.setBrightness(new Display.Brightness(15, 15));
                td.setPersistent(false);
                td.setTransformation(new Transformation(
                        new Vector3f(0f, 0f, 0f),
                        new AxisAngle4f(0f, 0f, 1f, 0f),
                        new Vector3f(dispScale, dispScale, dispScale),
                        new AxisAngle4f(0f, 0f, 1f, 0f)
                ));
                td.getPersistentDataContainer().set(screenKey, PersistentDataType.STRING, ws.id());
            });
            active.display = display;

            int anchorY = cfg.rendering().anchorYOffset();
            WallFacing f = ws.facing();

            for (UiElement.ButtonElement btn : page.buttons()) {
                double cxPx = (btn.x() + btn.width() / 2.0) - (page.canvasWidth() / 2.0);
                double bottomYPx = (btn.y() + btn.height()) - anchorY;

                double hx = topCenter.getX() + (f.rightX() * cxPx * blocksPerPx) + (f.normalX() * 0.04);
                double hy = topCenter.getY() - (bottomYPx * blocksPerPx);
                double hz = topCenter.getZ() + (f.rightZ() * cxPx * blocksPerPx) + (f.normalZ() * 0.04);

                float hw = (float) Math.max(0.18, btn.width() * blocksPerPx);
                float hh = (float) Math.max(0.18, btn.height() * blocksPerPx);

                Location hitLoc = new Location(world, hx, hy, hz);
                Interaction box = world.spawn(hitLoc, Interaction.class, inter -> {
                    inter.setInteractionWidth(hw);
                    inter.setInteractionHeight(hh);
                    inter.setResponsive(true);
                    inter.setPersistent(false);
                    inter.getPersistentDataContainer().set(screenKey, PersistentDataType.STRING, ws.id());
                    inter.getPersistentDataContainer().set(buttonKey, PersistentDataType.STRING, btn.id());
                });
                active.hitboxes.add(box);
                hitboxLookup.put(box.getUniqueId(), new ButtonHitTarget(ws.id(), btn.id()));
            }

            spawned.put(ws.id().toLowerCase(Locale.ROOT), active);
        });
    }

    private void startRefreshLoop() {
        if (refreshTask != null && !refreshTask.isCancelled()) {
            return;
        }
        int period = Math.max(2, configSupplier.get().worldScreens().refreshTicks());
        refreshTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            BuiltPack pack = packSupplier.get();
            if (pack == null || screens.isEmpty()) {
                return;
            }
            for (WorldScreen ws : screens.values()) {
                ActiveEntities active = spawned.get(ws.id().toLowerCase(Locale.ROOT));
                if (active == null || active.display == null) {
                    continue;
                }
                Optional<UiPage> pageOpt = registry.get(ws.pageId());
                if (pageOpt.isEmpty()) {
                    continue;
                }
                TextDisplay td = active.display;
                UiPage page = pageOpt.get();
                td.getScheduler().run(plugin, entityTask -> {
                    if (td.isValid()) {
                        td.text(renderer.renderWorldPage(page, pack, ws.theme()));
                    }
                }, null);
            }
        }, period, period);
    }

    private void despawnScreen(String idKey) {
        ActiveEntities active = spawned.remove(idKey);
        if (active == null) {
            return;
        }
        if (active.display != null) {
            TextDisplay td = active.display;
            td.getScheduler().run(plugin, t -> {
                if (td.isValid()) td.remove();
            }, null);
        }
        for (Interaction box : active.hitboxes) {
            hitboxLookup.remove(box.getUniqueId());
            box.getScheduler().run(plugin, t -> {
                if (box.isValid()) box.remove();
            }, null);
        }
    }

    private void despawnEntitiesNow(String idKey) {
        ActiveEntities active = spawned.remove(idKey.toLowerCase(Locale.ROOT));
        if (active == null) {
            return;
        }
        if (active.display != null && active.display.isValid()) {
            active.display.remove();
        }
        for (Interaction box : active.hitboxes) {
            hitboxLookup.remove(box.getUniqueId());
            if (box.isValid()) {
                box.remove();
            }
        }
    }

    private void despawnAll() {
        for (String key : new ArrayList<>(spawned.keySet())) {
            despawnScreen(key);
        }
        hitboxLookup.clear();
    }

    private void persistAsync() {
        List<WorldScreen> snapshot = new ArrayList<>(screens.values());
        Bukkit.getAsyncScheduler().runNow(plugin, task -> store.saveAll(snapshot));
    }

    private String generateUniqueId(String pageId) {
        String base = pageId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        int n = 1;
        while (screens.containsKey(base + "_" + n)) {
            n++;
        }
        return base + "_" + n;
    }
}
