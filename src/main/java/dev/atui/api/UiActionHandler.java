package dev.atui.api;

import dev.atui.model.UiPage;
import org.bukkit.entity.Player;

/**
 * Custom click action handler registered through {@link AtUiApi}.
 */
@FunctionalInterface
public interface UiActionHandler {
    void execute(Player player, UiPage page, String argument);
}
