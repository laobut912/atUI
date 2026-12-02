package dev.atui.action;

import dev.atui.api.UiActionHandler;
import dev.atui.model.UiPage;
import dev.atui.session.SessionManager;
import dev.atui.text.PlaceholderEngine;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Executes declarative button click actions ({@code [player]}, {@code [console]},
 * {@code [open]}, {@code [close]}, {@code [message]}, {@code [sound]},
 * {@code [toggle_hud]}, {@code [set_var]}, and custom API handlers).
 */
public final class ActionExecutor {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final Plugin plugin;
    private final Logger logger;
    private final PlaceholderEngine placeholders;
    private final DialogInputService dialogInputs;
    private final Map<String, UiActionHandler> customHandlers = new ConcurrentHashMap<>();
    private SessionManager sessionManager;

    public ActionExecutor(Plugin plugin, PlaceholderEngine placeholders, DialogInputService dialogInputs) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
        this.placeholders = placeholders;
        this.dialogInputs = dialogInputs;
    }

    public void attachSessionManager(SessionManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    public void registerHandler(String tag, UiActionHandler handler) {
        customHandlers.put(tag.toLowerCase(Locale.ROOT), handler);
    }

    public void unregisterHandler(String tag) {
        customHandlers.remove(tag.toLowerCase(Locale.ROOT));
    }

    public void executeAll(Player player, UiPage page, List<String> actions, Map<String, String> vars) {
        if (actions == null || actions.isEmpty()) {
            return;
        }
        for (String raw : actions) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            executeOne(player, page, raw.trim(), vars);
        }
    }

    private void executeOne(Player player, UiPage page, String raw, Map<String, String> vars) {
        String tag;
        String arg;
        if (raw.startsWith("[")) {
            int close = raw.indexOf(']');
            if (close <= 1) {
                return;
            }
            tag = raw.substring(1, close).trim().toLowerCase(Locale.ROOT);
            arg = raw.substring(close + 1).trim();
        } else {
            tag = "player";
            arg = raw;
        }

        String resolved = placeholders.resolve(arg, player, vars);

        UiActionHandler custom = customHandlers.get(tag);
        if (custom != null) {
            custom.execute(player, page, resolved);
            return;
        }

        switch (tag) {
            case "player" -> {
                if (!resolved.isEmpty()) {
                    player.performCommand(stripLeadingSlash(resolved));
                }
            }
            case "console" -> {
                if (!resolved.isEmpty()) {
                    String cmd = stripLeadingSlash(resolved);
                    Bukkit.getGlobalRegionScheduler().run(plugin, task ->
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd)
                    );
                }
            }
            case "open" -> {
                if (sessionManager != null && !resolved.isEmpty()) {
                    sessionManager.openPage(player, resolved);
                }
            }
            case "close" -> {
                if (sessionManager != null) {
                    sessionManager.closeScreen(player);
                }
            }
            case "toggle_hud" -> {
                if (sessionManager != null && !resolved.isEmpty()) {
                    sessionManager.toggleHud(player, resolved);
                }
            }
            case "set_var" -> {
                int sp = resolved.indexOf(' ');
                if (sp > 0 && sessionManager != null) {
                    String key = resolved.substring(0, sp).trim();
                    String val = resolved.substring(sp + 1).trim();
                    sessionManager.setVariable(player, key, val);
                }
            }
            case "shared_var" -> {
                int sp = resolved.indexOf(' ');
                if (sp > 0 && sessionManager != null) {
                    String key = resolved.substring(0, sp).trim();
                    String val = resolved.substring(sp + 1).trim();
                    sessionManager.setSharedVariable(player, key, val);
                }
            }
            case "inc_var" -> {
                if (sessionManager != null && !resolved.isBlank()) {
                    String[] parts = resolved.split("\\s+");
                    String key = parts[0];
                    int delta = parts.length >= 2 ? parseInt(parts[1], 1) : 1;
                    sessionManager.incrementVariable(player, key, delta);
                }
            }
            case "next_turn" -> {
                if (sessionManager != null) {
                    sessionManager.advanceSharedTurn(player);
                }
            }
            case "reset_shared" -> {
                if (sessionManager != null) {
                    sessionManager.resetSharedSession(player);
                }
            }
            case "broadcast" -> {
                if (sessionManager != null && !resolved.isEmpty()) {
                    sessionManager.broadcastSharedMessage(player, MINI.deserialize(resolved));
                }
            }
            case "scroll" -> handleScrollAction(player, resolved);
            case "input" -> handleInputAction(player, page, resolved, vars);
            case "message", "msg" -> {
                if (!resolved.isEmpty()) {
                    player.sendMessage(MINI.deserialize(resolved));
                }
            }
            case "sound" -> playSoundArg(player, resolved);
            default -> logger.warning("Unknown atUI action tag '[" + tag + "]' in page '" + page.id() + "'");
        }
    }

    private void handleScrollAction(Player player, String arg) {
        if (sessionManager == null || arg.isBlank()) {
            return;
        }
        String trimmed = arg.trim();
        try {
            if (trimmed.startsWith("+") || trimmed.startsWith("-")) {
                int delta = Integer.parseInt(trimmed);
                sessionManager.scrollScreen(player, delta);
            } else {
                int abs = Integer.parseInt(trimmed);
                sessionManager.setScreenScroll(player, abs);
            }
        } catch (NumberFormatException ignored) {
            // Ignore malformed scroll offset
        }
    }

    /**
     * Syntax: {@code [input] <varName> | <title> | <label> | [initial] | [followUpAction]}
     */
    private void handleInputAction(Player player, UiPage page, String arg, Map<String, String> vars) {
        if (dialogInputs == null || arg.isBlank()) {
            return;
        }
        String[] parts = arg.split("\\|", 5);
        String varName = parts[0].trim();
        if (varName.isEmpty()) {
            return;
        }
        String title = parts.length >= 2 ? parts[1].trim() : "<aqua>Nhập giá trị</aqua>";
        String label = parts.length >= 3 ? parts[2].trim() : "<gray>" + varName + ":</gray>";
        String initial = parts.length >= 4 ? parts[3].trim() : "";
        String followUp = parts.length >= 5 ? parts[4].trim() : "";

        dialogInputs.promptTextInput(player, title, label, initial, submitted -> {
            if (sessionManager != null) {
                sessionManager.setVariable(player, varName, submitted);
            }
            if (!followUp.isEmpty()) {
                executeOne(player, page, followUp, sessionManager != null
                        ? sessionManager.getOrCreate(player).variables()
                        : vars);
            }
        });
    }

    public static void playSound(Player player, String soundKey, float volume, float pitch) {
        if (soundKey == null || soundKey.isBlank()) {
            return;
        }
        try {
            Key key = soundKey.contains(":") ? Key.key(soundKey) : Key.key("minecraft", soundKey);
            player.playSound(Sound.sound(key, Sound.Source.MASTER, volume, pitch));
        } catch (IllegalArgumentException ignored) {
            // Ignore malformed sound key
        }
    }

    private static void playSoundArg(Player player, String arg) {
        if (arg.isEmpty()) {
            return;
        }
        String[] parts = arg.split("\\s+");
        String key = parts[0];
        float volume = parts.length >= 2 ? parseFloat(parts[1], 0.8f) : 0.8f;
        float pitch = parts.length >= 3 ? parseFloat(parts[2], 1.0f) : 1.0f;
        playSound(player, key, volume, pitch);
    }

    private static float parseFloat(String s, float def) {
        try {
            return Float.parseFloat(s);
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    private static String stripLeadingSlash(String cmd) {
        return cmd.startsWith("/") ? cmd.substring(1) : cmd;
    }
}
