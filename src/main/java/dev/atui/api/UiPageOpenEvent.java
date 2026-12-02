package dev.atui.api;

import dev.atui.model.UiPage;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * Fired when a {@link UiPage} (HUD or SCREEN) is about to open for a player.
 */
public final class UiPageOpenEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UiPage page;
    private boolean cancelled;

    public UiPageOpenEvent(Player player, UiPage page) {
        super(player);
        this.page = page;
    }

    public UiPage getPage() {
        return page;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
