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
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;

import java.util.function.Supplier;

/**
 * Listens to player join/quit, look movement, clicks, and dismount/key actions to drive
 * HUD lifecycles and zero-jitter interactive SCREEN menus.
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
        sessions.onPlayerQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (session.activeScreen() == null) {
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
            if (session.activeScreen() == null) {
                return;
            }
            if (event.getHand() != null && event.getHand() != EquipmentSlot.HAND) {
                event.setCancelled(true);
                return;
            }
            Action action = event.getAction();
            if (action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK
                    || action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) {
                event.setCancelled(true);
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
            if (session.activeScreen() != null) {
                event.setCancelled(true);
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
            if (session.activeScreen() == null) {
                return;
            }
            if (session.anchorSeat() != null && event.getDismounted().equals(session.anchorSeat())) {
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
            if (session.activeScreen() != null) {
                event.setCancelled(true);
                sessions.closeScreen(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDropItem(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        sessions.get(player.getUniqueId()).ifPresent(session -> {
            if (session.activeScreen() != null) {
                event.setCancelled(true);
            }
        });
    }
}
