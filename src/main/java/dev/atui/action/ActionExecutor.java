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

import java.util.ArrayList;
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
        Map<String, String> currentVars = vars;
        for (String raw : actions) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            if (sessionManager != null && player != null) {
                currentVars = sessionManager.currentEffectiveVars(player);
            }
            boolean shouldStop = executeOne(player, page, raw.trim(), currentVars);
            if (shouldStop) {
                break;
            }
        }
    }

    /**
     * Executes a single action line.
     *
     * @return {@code true} if a {@code [stop_if]} guard triggered and halted remaining actions.
     */
    private boolean executeOne(Player player, UiPage page, String raw, Map<String, String> vars) {
        String tag;
        String arg;
        if (raw.startsWith("[")) {
            int close = raw.indexOf(']');
            if (close <= 1) {
                return false;
            }
            tag = raw.substring(1, close).trim().toLowerCase(Locale.ROOT);
            arg = raw.substring(close + 1).trim();
        } else {
            tag = "player";
            arg = raw;
        }

        // Control-flow & deferred dialog actions parse raw args first so nested actions resolve fresh vars
        if (tag.equals("if")) {
            return handleIfAction(player, page, arg, vars);
        }
        if (tag.equals("stop_if")) {
            return handleStopIfAction(player, page, arg, vars);
        }
        if (tag.equals("input")) {
            handleInputAction(player, page, arg, vars);
            return false;
        }
        if (tag.equals("confirm")) {
            handleConfirmAction(player, page, arg, vars);
            return false;
        }

        String resolved = placeholders.resolve(arg, player, vars);

        UiActionHandler custom = customHandlers.get(tag);
        if (custom != null) {
            custom.execute(player, page, resolved);
            return false;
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
            case "message", "msg" -> {
                if (!resolved.isEmpty()) {
                    player.sendMessage(MINI.deserialize(resolved));
                }
            }
            case "sound" -> playSoundArg(player, resolved);
            default -> logger.warning("Unknown atUI action tag '[" + tag + "]' in page '" + page.id() + "'");
        }
        return false;
    }

    /**
     * Syntax: {@code [if] <condition> | <thenAction> [| <elseAction>]}
     * Note: splits on single {@code |} (not {@code ||}) so logical OR works inside conditions!
     */
    private boolean handleIfAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        List<String> parts = splitSinglePipe(rawArg, 3);
        if (parts.size() < 2) {
            return false;
        }
        String condition = parts.get(0).trim();
        boolean matched = placeholders.evaluateCondition(condition, player, vars);
        String chosen = matched ? parts.get(1).trim() : (parts.size() >= 3 ? parts.get(2).trim() : "");
        if (!chosen.isEmpty()) {
            return executeOne(player, page, chosen, vars);
        }
        return false;
    }

    /**
     * Syntax: {@code [stop_if] <condition> [| <actionOnStop>]}
     */
    private boolean handleStopIfAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        List<String> parts = splitSinglePipe(rawArg, 2);
        if (parts.isEmpty()) {
            return false;
        }
        String condition = parts.get(0).trim();
        if (!placeholders.evaluateCondition(condition, player, vars)) {
            return false;
        }
        if (parts.size() >= 2 && !parts.get(1).trim().isEmpty()) {
            executeOne(player, page, parts.get(1).trim(), vars);
        }
        return true;
    }

    /**
     * Syntax: {@code [confirm] <title> | <content> | <yesLabel> | <noLabel> | <yesAction>}
     */
    private void handleConfirmAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        if (dialogInputs == null || rawArg.isBlank()) {
            return;
        }
        List<String> parts = splitSinglePipe(rawArg, 5);
        String title = placeholders.resolve(parts.get(0).trim(), player, vars);
        String content = parts.size() >= 2 ? placeholders.resolve(parts.get(1).trim(), player, vars) : "";
        String yesLabel = parts.size() >= 3 ? placeholders.resolve(parts.get(2).trim(), player, vars) : "<green><bold>Đồng ý</bold></green>";
        String noLabel = parts.size() >= 4 ? placeholders.resolve(parts.get(3).trim(), player, vars) : "<gray>Hủy</gray>";
        String yesAction = parts.size() >= 5 ? parts.get(4).trim() : "";

        dialogInputs.promptConfirm(player, title, content, yesLabel, noLabel, () -> {
            if (!yesAction.isEmpty()) {
                Map<String, String> freshVars = sessionManager != null
                        ? sessionManager.currentEffectiveVars(player)
                        : vars;
                executeOne(player, page, yesAction, freshVars);
            }
        });
    }

    /**
     * Splits {@code raw} on single {@code |} separators while leaving {@code ||} logical OR operators intact.
     */
    public static List<String> splitSinglePipe(String raw, int maxParts) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        int start = 0;
        for (int i = 0; i < raw.length(); i++) {
            if (result.size() >= maxParts - 1) {
                break;
            }
            if (raw.charAt(i) == '|') {
                boolean prevPipe = i > 0 && raw.charAt(i - 1) == '|';
                boolean nextPipe = i + 1 < raw.length() && raw.charAt(i + 1) == '|';
                if (!prevPipe && !nextPipe) {
                    result.add(raw.substring(start, i));
                    start = i + 1;
                }
            }
        }
        result.add(raw.substring(start));
        return result;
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
    private void handleInputAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        if (dialogInputs == null || rawArg.isBlank()) {
            return;
        }
        List<String> parts = splitSinglePipe(rawArg, 5);
        String varName = placeholders.resolve(parts.get(0).trim(), player, vars);
        if (varName.isEmpty()) {
            return;
        }
        String title = parts.size() >= 2 ? placeholders.resolve(parts.get(1).trim(), player, vars) : "<aqua>Nhập giá trị</aqua>";
        String label = parts.size() >= 3 ? placeholders.resolve(parts.get(2).trim(), player, vars) : "<gray>" + varName + ":</gray>";
        String initial = parts.size() >= 4 ? placeholders.resolve(parts.get(3).trim(), player, vars) : "";
        String followUp = parts.size() >= 5 ? parts.get(4).trim() : "";

        dialogInputs.promptTextInput(player, title, label, initial, submitted -> {
            if (sessionManager != null) {
                sessionManager.setVariable(player, varName, submitted);
            }
            if (!followUp.isEmpty()) {
                Map<String, String> freshVars = sessionManager != null
                        ? sessionManager.currentEffectiveVars(player)
                        : vars;
                executeOne(player, page, followUp, freshVars);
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
