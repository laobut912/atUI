package dev.atui.action;

import dev.atui.api.UiActionHandler;
import dev.atui.economy.EconomyBridge;
import dev.atui.model.UiPage;
import dev.atui.session.SessionManager;
import dev.atui.text.PlaceholderEngine;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Executes declarative button click actions ({@code [player]}, {@code [console]},
 * {@code [open]}, {@code [close]}, {@code [message]}, {@code [sound]},
 * {@code [toggle_hud]}, {@code [set_var]}, {@code [take_money]}, {@code [give_money]},
 * {@code [take_points]}, {@code [give_points]}, {@code [give_item]}, {@code [take_item]},
 * and custom API handlers).
 */
public final class ActionExecutor {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    public record ParsedItemSpec(Material material, int amount, Map<String, Integer> enchantments, String displayName) {}

    private final Plugin plugin;
    private final Logger logger;
    private final PlaceholderEngine placeholders;
    private final DialogInputService dialogInputs;
    private final Map<String, UiActionHandler> customHandlers = new ConcurrentHashMap<>();
    private SessionManager sessionManager;
    private EconomyBridge economyBridge;

    public ActionExecutor(Plugin plugin, PlaceholderEngine placeholders, DialogInputService dialogInputs) {
        this.plugin = plugin;
        this.logger = plugin != null ? plugin.getLogger() : Logger.getAnonymousLogger();
        this.placeholders = placeholders;
        this.dialogInputs = dialogInputs;
    }

    public void attachSessionManager(SessionManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    public void attachEconomyBridge(EconomyBridge economyBridge) {
        this.economyBridge = economyBridge;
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
            boolean shouldStop = executeChain(player, page, raw.trim(), currentVars);
            if (shouldStop) {
                break;
            }
        }
    }

    /**
     * Executes one or multiple {@code ;}-separated sub-actions on a single line.
     */
    private boolean executeChain(Player player, UiPage page, String chain, Map<String, String> vars) {
        if (chain == null || chain.isBlank()) {
            return false;
        }
        // Control-flow actions with pipe branches manage their own inner chains
        String trimmed = chain.trim();
        if (startsWithControlTag(trimmed)) {
            return executeOne(player, page, trimmed, vars);
        }
        List<String> steps = splitSemicolonSteps(trimmed);
        for (String step : steps) {
            if (step.isBlank()) continue;
            Map<String, String> effective = (sessionManager != null && player != null)
                    ? sessionManager.currentEffectiveVars(player)
                    : vars;
            if (executeOne(player, page, step.trim(), effective)) {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWithControlTag(String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        return lower.startsWith("[if]") || lower.startsWith("[stop_if]")
                || lower.startsWith("[confirm]") || lower.startsWith("[input]")
                || lower.startsWith("[take_money]") || lower.startsWith("[take_points]")
                || lower.startsWith("[take_item]");
    }

    /**
     * Splits a command chain on unquoted {@code ;} only when followed by {@code [} (an atUI action tag),
     * so normal text/MiniMessage containing semicolons never breaks accidentally.
     */
    public static List<String> splitSemicolonSteps(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        int start = 0;
        char quote = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                continue;
            }
            if (c == ';') {
                int j = i + 1;
                while (j < raw.length() && Character.isWhitespace(raw.charAt(j))) j++;
                if (j < raw.length() && raw.charAt(j) == '[') {
                    out.add(raw.substring(start, i).trim());
                    start = j;
                    i = j - 1;
                }
            }
        }
        out.add(raw.substring(start).trim());
        return out;
    }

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

        // Control-flow & transactional actions parse raw pipe branches first
        switch (tag) {
            case "if" -> {
                return handleIfAction(player, page, arg, vars);
            }
            case "stop_if" -> {
                return handleStopIfAction(player, page, arg, vars);
            }
            case "input" -> {
                handleInputAction(player, page, arg, vars);
                return false;
            }
            case "confirm" -> {
                handleConfirmAction(player, page, arg, vars);
                return false;
            }
            case "take_money" -> {
                return handleTakeMoneyAction(player, page, arg, vars);
            }
            case "take_points" -> {
                return handleTakePointsAction(player, page, arg, vars);
            }
            case "take_item" -> {
                return handleTakeItemAction(player, page, arg, vars);
            }
            default -> {
                // Continue to standard actions
            }
        }

        String resolved = placeholders.resolve(arg, player, vars);

        UiActionHandler custom = customHandlers.get(tag);
        if (custom != null) {
            custom.execute(player, page, resolved);
            return false;
        }

        switch (tag) {
            case "player" -> {
                if (player != null && !resolved.isEmpty()) {
                    player.performCommand(stripLeadingSlash(resolved));
                }
            }
            case "console" -> {
                if (!resolved.isEmpty() && plugin != null) {
                    String cmd = stripLeadingSlash(resolved);
                    Bukkit.getGlobalRegionScheduler().run(plugin, task ->
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd)
                    );
                }
            }
            case "open" -> {
                if (sessionManager != null && player != null && !resolved.isEmpty()) {
                    sessionManager.openPage(player, resolved);
                }
            }
            case "close" -> {
                if (sessionManager != null && player != null) {
                    sessionManager.closeScreen(player);
                }
            }
            case "toggle_hud" -> {
                if (sessionManager != null && player != null && !resolved.isEmpty()) {
                    sessionManager.toggleHud(player, resolved);
                }
            }
            case "set_var" -> {
                int sp = resolved.indexOf(' ');
                if (sp > 0 && sessionManager != null && player != null) {
                    String key = resolved.substring(0, sp).trim();
                    String val = resolved.substring(sp + 1).trim();
                    sessionManager.setVariable(player, key, val);
                }
            }
            case "shared_var" -> {
                int sp = resolved.indexOf(' ');
                if (sp > 0 && sessionManager != null && player != null) {
                    String key = resolved.substring(0, sp).trim();
                    String val = resolved.substring(sp + 1).trim();
                    sessionManager.setSharedVariable(player, key, val);
                }
            }
            case "inc_var" -> {
                if (sessionManager != null && player != null && !resolved.isBlank()) {
                    String[] parts = resolved.split("\\s+");
                    String key = parts[0];
                    int delta = parts.length >= 2 ? parseInt(parts[1], 1) : 1;
                    sessionManager.incrementVariable(player, key, delta);
                }
            }
            case "next_turn" -> {
                if (sessionManager != null && player != null) {
                    sessionManager.advanceSharedTurn(player);
                }
            }
            case "reset_shared" -> {
                if (sessionManager != null && player != null) {
                    sessionManager.resetSharedSession(player);
                }
            }
            case "broadcast" -> {
                if (sessionManager != null && player != null && !resolved.isEmpty()) {
                    sessionManager.broadcastSharedMessage(player, MINI.deserialize(resolved));
                }
            }
            case "scroll" -> handleScrollAction(player, resolved);
            case "give_money" -> {
                if (economyBridge != null && player != null) {
                    double amt = parseDouble(resolved, 0.0);
                    if (amt > 0.0) {
                        economyBridge.deposit(player, amt);
                    }
                }
            }
            case "give_points" -> {
                if (economyBridge != null && player != null) {
                    int pts = parseInt(resolved, 0);
                    if (pts > 0) {
                        economyBridge.givePoints(player.getUniqueId(), pts);
                    }
                }
            }
            case "give_item" -> handleGiveItemAction(player, resolved);
            case "message", "msg" -> {
                if (player != null && !resolved.isEmpty()) {
                    player.sendMessage(MINI.deserialize(resolved));
                }
            }
            case "sound" -> {
                if (player != null) {
                    playSoundArg(player, resolved);
                }
            }
            default -> logger.warning("Unknown atUI action tag '[" + tag + "]' in page '" + (page != null ? page.id() : "?") + "'");
        }
        return false;
    }

    /**
     * Syntax: {@code [take_money] <amount> [| <onSuccessChain> [| <onFailChain>]]}
     */
    private boolean handleTakeMoneyAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        List<String> parts = splitSinglePipe(rawArg, 3);
        if (parts.isEmpty() || economyBridge == null || player == null) {
            return true;
        }
        double cost = parseDouble(placeholders.resolve(parts.get(0).trim(), player, vars), -1.0);
        if (cost < 0.0) {
            return true;
        }
        boolean ok = economyBridge.withdraw(player, cost);
        if (ok) {
            if (parts.size() >= 2 && !parts.get(1).trim().isEmpty()) {
                return executeChain(player, page, parts.get(1).trim(), vars);
            }
            return false;
        } else {
            if (parts.size() >= 3 && !parts.get(2).trim().isEmpty()) {
                executeChain(player, page, parts.get(2).trim(), vars);
            }
            return parts.size() < 2; // Halt remaining top-level lines when used as a guard
        }
    }

    /**
     * Syntax: {@code [take_points] <points> [| <onSuccessChain> [| <onFailChain>]]}
     */
    private boolean handleTakePointsAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        List<String> parts = splitSinglePipe(rawArg, 3);
        if (parts.isEmpty() || economyBridge == null || player == null) {
            return true;
        }
        int pts = parseInt(placeholders.resolve(parts.get(0).trim(), player, vars), -1);
        if (pts < 0) {
            return true;
        }
        boolean ok = economyBridge.takePoints(player.getUniqueId(), pts);
        if (ok) {
            if (parts.size() >= 2 && !parts.get(1).trim().isEmpty()) {
                return executeChain(player, page, parts.get(1).trim(), vars);
            }
            return false;
        } else {
            if (parts.size() >= 3 && !parts.get(2).trim().isEmpty()) {
                executeChain(player, page, parts.get(2).trim(), vars);
            }
            return parts.size() < 2;
        }
    }

    /**
     * Syntax: {@code [take_item] <material> <amount> [| <onSuccessChain> [| <onFailChain>]]}
     */
    private boolean handleTakeItemAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        List<String> parts = splitSinglePipe(rawArg, 3);
        if (parts.isEmpty() || player == null) {
            return true;
        }
        String head = placeholders.resolve(parts.get(0).trim(), player, vars);
        String[] tokens = head.split("\\s+");
        Material mat = tokens.length >= 1 ? Material.matchMaterial(tokens[0]) : null;
        int amount = tokens.length >= 2 ? Math.max(1, parseInt(tokens[1], 1)) : 1;
        if (mat == null || mat == Material.AIR) {
            return true;
        }

        boolean removed = removeMatchingMaterial(player.getInventory(), mat, amount);
        if (removed) {
            if (parts.size() >= 2 && !parts.get(1).trim().isEmpty()) {
                return executeChain(player, page, parts.get(1).trim(), vars);
            }
            return false;
        } else {
            if (parts.size() >= 3 && !parts.get(2).trim().isEmpty()) {
                executeChain(player, page, parts.get(2).trim(), vars);
            }
            return parts.size() < 2;
        }
    }

    private static boolean removeMatchingMaterial(PlayerInventory inv, Material mat, int needed) {
        ItemStack[] contents = inv.getStorageContents();
        int available = 0;
        for (ItemStack it : contents) {
            if (it != null && it.getType() == mat) {
                available += it.getAmount();
            }
        }
        if (available < needed) {
            return false;
        }
        int rem = needed;
        for (int i = 0; i < contents.length && rem > 0; i++) {
            ItemStack it = contents[i];
            if (it == null || it.getType() != mat) continue;
            int take = Math.min(rem, it.getAmount());
            rem -= take;
            if (take >= it.getAmount()) {
                contents[i] = null;
            } else {
                it.setAmount(it.getAmount() - take);
            }
        }
        inv.setStorageContents(contents);
        return true;
    }

    /**
     * Syntax: {@code [give_item] <material> [amount] [ench:<enchant>:<lvl>,...] [name:<MiniMessage>]}
     */
    private void handleGiveItemAction(Player player, String specStr) {
        if (player == null || specStr == null || specStr.isBlank()) {
            return;
        }
        ParsedItemSpec spec = parseItemSpec(specStr);
        if (spec == null) {
            logger.warning("Invalid [give_item] material in '" + specStr + "'");
            return;
        }
        ItemStack stack = new ItemStack(spec.material(), spec.amount());
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (spec.displayName() != null && !spec.displayName().isBlank()) {
                meta.displayName(MINI.deserialize(spec.displayName()).decoration(TextDecoration.ITALIC, false));
            }
            if (!spec.enchantments().isEmpty()) {
                var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
                for (Map.Entry<String, Integer> e : spec.enchantments().entrySet()) {
                    NamespacedKey key = e.getKey().contains(":")
                            ? NamespacedKey.fromString(e.getKey())
                            : NamespacedKey.minecraft(e.getKey());
                    if (key != null) {
                        Enchantment ench = registry.get(key);
                        if (ench != null) {
                            meta.addEnchant(ench, e.getValue(), true);
                        }
                    }
                }
            }
            stack.setItemMeta(meta);
        }
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
        for (ItemStack leftover : overflow.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), leftover);
        }
    }

    public static ParsedItemSpec parseItemSpec(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        String displayName = null;
        int nameIdx = trimmed.indexOf("name:");
        if (nameIdx >= 0) {
            displayName = trimmed.substring(nameIdx + 5).trim();
            trimmed = trimmed.substring(0, nameIdx).trim();
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return null;
        Material mat = Material.matchMaterial(parts[0]);
        if (mat == null || mat == Material.AIR) return null;

        int amount = 1;
        Map<String, Integer> enchants = new LinkedHashMap<>();
        for (int i = 1; i < parts.length; i++) {
            String tok = parts[i];
            if (tok.toLowerCase(Locale.ROOT).startsWith("ench:")) {
                String list = tok.substring(5);
                for (String pair : list.split(",")) {
                    int colon = pair.lastIndexOf(':');
                    if (colon > 0) {
                        String eName = pair.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                        int lvl = Math.max(1, parseInt(pair.substring(colon + 1), 1));
                        enchants.put(eName, lvl);
                    } else if (!pair.isBlank()) {
                        enchants.put(pair.trim().toLowerCase(Locale.ROOT), 1);
                    }
                }
            } else {
                amount = Math.max(1, Math.min(2304, parseInt(tok, amount)));
            }
        }
        return new ParsedItemSpec(mat, amount, enchants, displayName);
    }

    private boolean handleIfAction(Player player, UiPage page, String rawArg, Map<String, String> vars) {
        List<String> parts = splitSinglePipe(rawArg, 3);
        if (parts.size() < 2) {
            return false;
        }
        String condition = parts.get(0).trim();
        boolean matched = placeholders.evaluateCondition(condition, player, vars);
        String chosen = matched ? parts.get(1).trim() : (parts.size() >= 3 ? parts.get(2).trim() : "");
        if (!chosen.isEmpty()) {
            return executeChain(player, page, chosen, vars);
        }
        return false;
    }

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
            executeChain(player, page, parts.get(1).trim(), vars);
        }
        return true;
    }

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
                executeChain(player, page, yesAction, freshVars);
            }
        });
    }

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
        if (sessionManager == null || player == null || arg.isBlank()) {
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
                executeChain(player, page, followUp, freshVars);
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

    private static double parseDouble(String s, double def) {
        try {
            return Double.parseDouble(s.trim().replace(",", ""));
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
