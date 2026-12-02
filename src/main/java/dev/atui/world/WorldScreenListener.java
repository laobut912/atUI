package dev.atui.world;

import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * Handles direct left-click and right-click interactions on 3D {@link WorldScreen} button hitboxes.
 */
public final class WorldScreenListener implements Listener {

    private final WorldScreenManager manager;

    public WorldScreenListener(WorldScreenManager manager) {
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRightClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (!(event.getRightClicked() instanceof Interaction interaction)) {
            return;
        }
        manager.resolveHitbox(interaction).ifPresent(target -> {
            event.setCancelled(true);
            manager.handleButtonClick(event.getPlayer(), target);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLeftClick(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Interaction interaction)) {
            return;
        }
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        manager.resolveHitbox(interaction).ifPresent(target -> {
            event.setCancelled(true);
            manager.handleButtonClick(player, target);
        });
    }
}
