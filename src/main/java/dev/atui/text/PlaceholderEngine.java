package dev.atui.text;

import dev.atui.api.UiPlaceholderProvider;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves built-in server/player/session placeholders, custom API providers,
 * optional PlaceholderAPI expressions (via reflection), and simple {@code visible-if} conditions.
 */
public final class PlaceholderEngine {

    private static final Pattern TOKEN = Pattern.compile("%([a-zA-Z0-9_.:-]+)%");

    private final Map<String, UiPlaceholderProvider> customProviders = new ConcurrentHashMap<>();
    private final Method papiMethod;

    public PlaceholderEngine() {
        this.papiMethod = detectPlaceholderApi();
    }

    public void registerProvider(String prefix, UiPlaceholderProvider provider) {
        customProviders.put(prefix.toLowerCase(Locale.ROOT), provider);
    }

    public void unregisterProvider(String prefix) {
        customProviders.remove(prefix.toLowerCase(Locale.ROOT));
    }

    public boolean hasPlaceholderApi() {
        return papiMethod != null;
    }

    public String resolve(String template, Player player, Map<String, String> sessionVars) {
        if (template == null || template.isEmpty() || !template.contains("%")) {
            return template == null ? "" : template;
        }

        Matcher matcher = TOKEN.matcher(template);
        StringBuilder sb = new StringBuilder(template.length() + 16);
        boolean anyUnresolved = false;

        while (matcher.find()) {
            String token = matcher.group(1);
            String replacement = resolveSingle(token, player, sessionVars);
            if (replacement != null) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            } else {
                anyUnresolved = true;
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
            }
        }
        matcher.appendTail(sb);
        String result = sb.toString();

        if (anyUnresolved && papiMethod != null && player != null) {
            try {
                Object out = papiMethod.invoke(null, player, result);
                if (out instanceof String s) {
                    return s;
                }
            } catch (Throwable ignored) {
                // Fall back silently if PlaceholderAPI fails at runtime
            }
        }
        return result;
    }

    public boolean evaluateCondition(String condition, Player player, Map<String, String> sessionVars) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        String resolved = resolve(condition, player, sessionVars).trim();
        if (resolved.isEmpty()) {
            return false;
        }

        String[] ops = { "==", "!=", ">=", "<=", ">", "<" };
        for (String op : ops) {
            int idx = resolved.indexOf(op);
            if (idx > 0) {
                String left = stripQuotes(resolved.substring(0, idx).trim());
                String right = stripQuotes(resolved.substring(idx + op.length()).trim());
                return compare(left, right, op);
            }
        }

        return !resolved.equalsIgnoreCase("false") && !resolved.equals("0");
    }

    public double evaluateNumber(String expr, Player player, Map<String, String> sessionVars, double fallback) {
        if (expr == null || expr.isBlank()) {
            return fallback;
        }
        String resolved = resolve(expr, player, sessionVars).trim().replace(',', '.');
        try {
            return Double.parseDouble(resolved);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private String resolveSingle(String key, Player player, Map<String, String> vars) {
        String lower = key.toLowerCase(Locale.ROOT);

        // Session variable lookup: %var_<name>%, %scroll%, %scroll_page%
        if (lower.equals("scroll")) {
            return vars != null ? vars.getOrDefault("_scroll", "0") : "0";
        }
        if (lower.equals("scroll_page")) {
            int s = 0;
            if (vars != null) {
                try {
                    s = Integer.parseInt(vars.getOrDefault("_scroll", "0"));
                } catch (NumberFormatException ignored) {
                    s = 0;
                }
            }
            return String.valueOf(s + 1);
        }
        if (lower.startsWith("var_")) {
            String varName = key.substring(4);
            return vars != null ? vars.getOrDefault(varName, "") : "";
        }
        if (lower.startsWith("shared_")) {
            String sub = lower.substring(7);
            if (sub.startsWith("var_")) {
                String varName = key.substring(11);
                return vars != null ? vars.getOrDefault(varName, "") : "";
            }
            return vars != null ? vars.getOrDefault("_shared_" + sub, "") : "";
        }

        // Custom API provider lookup: %<prefix>_<subkey>%
        int sep = lower.indexOf('_');
        if (sep > 0) {
            String prefix = lower.substring(0, sep);
            UiPlaceholderProvider provider = customProviders.get(prefix);
            if (provider != null) {
                String val = provider.resolve(player, key.substring(sep + 1));
                if (val != null) {
                    return val;
                }
            }
        }

        // Built-in server placeholders
        switch (lower) {
            case "server_online" -> {
                return String.valueOf(Bukkit.getOnlinePlayers().size());
            }
            case "server_max" -> {
                return String.valueOf(Bukkit.getMaxPlayers());
            }
            case "server_tps" -> {
                double[] tps = Bukkit.getServer().getTPS();
                return String.format(Locale.US, "%.1f", Math.min(20.0, tps.length > 0 ? tps[0] : 20.0));
            }
            case "server_mspt" -> {
                return String.format(Locale.US, "%.1f", Bukkit.getServer().getAverageTickTime());
            }
            default -> {
                // Check player placeholders below
            }
        }

        if (player == null) {
            return null;
        }

        Location loc = player.getLocation();
        return switch (lower) {
            case "player_name" -> player.getName();
            case "player_ping" -> String.valueOf(player.getPing());
            case "player_health" -> String.format(Locale.US, "%.1f", player.getHealth());
            case "player_max_health" -> {
                AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
                double max = attr != null ? attr.getValue() : 20.0;
                yield String.format(Locale.US, "%.1f", max);
            }
            case "player_food" -> String.valueOf(player.getFoodLevel());
            case "player_level" -> String.valueOf(player.getLevel());
            case "player_exp_pct" -> String.valueOf(Math.round(player.getExp() * 100f));
            case "player_x" -> String.valueOf(loc.getBlockX());
            case "player_y" -> String.valueOf(loc.getBlockY());
            case "player_z" -> String.valueOf(loc.getBlockZ());
            case "player_world" -> loc.getWorld() != null ? loc.getWorld().getName() : "unknown";
            case "player_biome" -> loc.getWorld() != null
                    ? formatBiome(loc.getBlock().getBiome().key().value())
                    : "Unknown";
            case "player_facing" -> cardinalFacing(loc.getYaw());
            case "player_gamemode" -> player.getGameMode().name();
            default -> null;
        };
    }

    private static boolean compare(String left, String right, String op) {
        if (op.equals("==")) {
            return left.equalsIgnoreCase(right);
        }
        if (op.equals("!=")) {
            return !left.equalsIgnoreCase(right);
        }
        try {
            double a = Double.parseDouble(left.replace(',', '.'));
            double b = Double.parseDouble(right.replace(',', '.'));
            return switch (op) {
                case ">=" -> a >= b;
                case "<=" -> a <= b;
                case ">" -> a > b;
                case "<" -> a < b;
                default -> false;
            };
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static String cardinalFacing(float yaw) {
        float norm = ((yaw % 360f) + 360f) % 360f;
        String[] dirs = { "S", "SW", "W", "NW", "N", "NE", "E", "SE" };
        int idx = Math.round(norm / 45f) % 8;
        return dirs[idx];
    }

    private static String formatBiome(String key) {
        String[] parts = key.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    private static Method detectPlaceholderApi() {
        try {
            if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null) {
                return null;
            }
            Class<?> cls = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            return cls.getMethod("setPlaceholders", OfflinePlayer.class, String.class);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
