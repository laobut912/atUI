package dev.atui.session;

import dev.atui.config.AtUiConfig;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.PackDistributor;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.function.Supplier;

/**
 * Listens to player join/quit, look movement, clicks, and key actions to drive
 * HUD lifecycles, In-Game HUD Editor dragging, and zero-jitter interactive SCREEN menus.
 */
public final class UiInteractionListener implements Listener {

    private final Plugin plugin;
    private final SessionManager sessions;
    private final PackDistributor distributor;
    private final Supplier<AtUiConfig> configSupplier;
    private final Supplier<BuiltPack> packSupplier;

    public UiInteractionListener(
            Plugin plugin,
            SessionManager sessions,
            PackDistributor distributor,
            Supplier<AtUiConfig> configSupplier,
            Supplier<BuiltPack> packSupplier
    ) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.distributor = distributor;
        this.configSupplier = configSupplier;
        this.packSupplier = packSupplier;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        AtUiConfig cfg = configSupplier.get();
        BuiltPack pack = packSupplier.get();

        if (cfg.pack().sendOnJoin() && pack != null) {
            player.getScheduler().runDelayed(plugin, task -> {
                if (player.isOnline()) {
                    distributor.sendTo(player, configSupplier.get(), packSupplier.get());
                }
            }, null, 10L);
        }

        player.getScheduler().runDelayed(plugin, task -> {
            if (player.isOnline()) {
                sessions.onPlayerJoin(player);
            }
        }, null, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        distributor.clearPlayer(event.getPlayer().getUniqueId());
        sessions.onPlayerQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        BuiltPack pack = packSupplier.get();
        if (pack == null || !pack.packUuid().equals(event.getID())) {
            return;
        }
        Player player = event.getPlayer();
        PlayerResourcePackStatusEvent.Status status = event.getStatus();
        String url = distributor.lastSentUrl(player.getUniqueId());
        if (status == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD
                || status == PlayerResourcePackStatusEvent.Status.INVALID_URL
                || status == PlayerResourcePackStatusEvent.Status.FAILED_RELOAD) {
            int port = configSupplier.get().pack().selfHost().port();
            plugin.getLogger().warning("[Pack] Player " + player.getName() + " reported " + status
                    + " for URL: " + url + " — Nếu chạy trên VPS/Hosting (Pterodactyl), hãy mở cổng phụ TCP "
                    + port + " trong mục Network/Firewall hoặc cấu hình resource-pack.external-url trong config.yml.");
            if (player.hasPermission("atui.admin")) {
                player.sendMessage(MiniMessage.miniMessage().deserialize(
                        "<gold><bold>atUI</bold></gold> <dark_gray>»</dark_gray> <red>Không thể tải/nạp Resource Pack (</red><yellow>"
                                + status.name() + "</yellow><red>) từ:</red> <white>" + (url != null ? url : "N/A") + "</white>\n"
                                + "<gray>→ Kiểm tra đã mở cổng TCP </gray><aqua>" + port
                                + "</aqua><gray> trên Firewall / Hosting Panel (Network → Extra Port) hoặc dán link trực tiếp vào </gray>"
                                + "<white>external-url</white><gray> trong </gray><white>plugins/atUI/config.yml</white><gray>.</gray>"
                ));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (!session.isCapturingLook()) {
                return;
            }
            if (event.hasChangedOrientation()) {
                sessions.handleLookMove(player, event.getTo().getYaw(), event.getTo().getPitch());
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (!session.isCapturingLook()) {
                return;
            }
            if (event.getHand() != null && event.getHand() != EquipmentSlot.HAND) {
                event.setCancelled(true);
                return;
            }
            Action action = event.getAction();
            boolean isLeft = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
            boolean isRight = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
            if (!isLeft && !isRight) {
                return;
            }
            event.setCancelled(true);
            if (session.isEditingHud()) {
                if (isLeft) {
                    sessions.handleHudEditorLeftClick(player);
                } else {
                    sessions.handleHudEditorRightClick(player);
                }
            } else if (session.activeScreen() != null) {
                sessions.handleScreenClick(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArmSwing(PlayerArmSwingEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (!session.isCapturingLook()) {
                return;
            }
            event.setCancelled(true);
            if (session.isEditingHud()) {
                sessions.handleHudEditorLeftClick(player);
            } else if (session.activeScreen() != null) {
                sessions.handleScreenClick(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDismount(EntityDismountEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (session.anchorSeat() == null || !event.getDismounted().equals(session.anchorSeat())) {
                return;
            }
            if (session.isEditingHud()) {
                player.getScheduler().run(plugin, task -> sessions.closeHudEditor(player, true), null);
            } else if (session.activeScreen() != null) {
                if (session.activeScreen().closeOnSneak()) {
                    player.getScheduler().run(plugin, task -> sessions.closeScreen(player), null);
                } else {
                    event.setCancelled(true);
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (session.isEditingHud()) {
                event.setCancelled(true);
                sessions.handleHudEditorReset(player);
            } else if (session.activeScreen() != null) {
                event.setCancelled(true);
                sessions.closeScreen(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDropItem(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (session.isEditingHud()) {
                event.setCancelled(true);
                sessions.handleHudEditorToggle(player);
            } else if (session.activeScreen() != null) {
                event.setCancelled(true);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHotbarScroll(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (session.activeScreen() == null || session.activeScreen().maxScroll() <= 0) {
                return;
            }
            int diff = event.getNewSlot() - event.getPreviousSlot();
            if (diff == 0) {
                return;
            }
            if (diff > 4) diff -= 9;
            if (diff < -4) diff += 9;
            event.setCancelled(true);
            sessions.scrollScreen(player, diff > 0 ? 1 : -1);
        });
    }
}
