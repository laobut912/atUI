package dev.atui.api;

import dev.atui.model.UiPage;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * Fired after a {@link UiPage} is closed for a player.
 */
public final class UiPageCloseEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UiPage page;

    public UiPageCloseEvent(Player player, UiPage page) {
        super(player);
        this.page = page;
    }

    public UiPage getPage() {
        return page;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
