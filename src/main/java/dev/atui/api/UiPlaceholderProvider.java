package dev.atui.api;

import org.bukkit.entity.Player;

/**
 * Custom dynamic placeholder provider registered through {@link AtUiApi}.
 */
@FunctionalInterface
public interface UiPlaceholderProvider {
    String resolve(Player player, String key);
}
