package dev.atui.model;

import dev.atui.config.AtUiConfig;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Loads declarative {@code .yml} page definitions recursively from {@code plugins/atUI/pages/},
 * supporting multi-theme {@code themes:}/{@code looks:} palettes with {@code @token} color references.
 */
public final class PageLoader {

    private final Logger logger;
    private final AtUiConfig config;

    public PageLoader(Logger logger, AtUiConfig config) {
        this.logger = logger;
        this.config = config;
    }

    public List<UiPage> loadAll(Path pagesDir) {
        return new ArrayList<>(loadAllWithPaths(pagesDir).values());
    }

    public Map<Path, UiPage> loadAllWithPaths(Path pagesDir) {
        if (!Files.exists(pagesDir)) {
            return Map.of();
        }
        Map<Path, UiPage> pages = new LinkedHashMap<>();
        try (Stream<Path> stream = Files.walk(pagesDir)) {
            List<Path> files = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".yml") || name.endsWith(".yaml");
                    })
                    .sorted()
                    .toList();

            for (Path file : files) {
                try {
                    UiPage page = loadPage(pagesDir, file);
                    if (page != null) {
                        pages.put(file, page);
                    }
                } catch (Exception ex) {
                    logger.warning("Failed to load UI page " + pagesDir.relativize(file) + ": " + ex.getMessage());
                }
            }
        } catch (IOException ex) {
            logger.severe("Failed to scan pages directory " + pagesDir + ": " + ex.getMessage());
        }
        return pages;
    }

    public UiPage loadPage(Path root, Path file) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        String defaultId = deriveId(root, file);
        String id = yaml.getString("id", defaultId).trim().toLowerCase(Locale.ROOT);
        if (id.isBlank()) {
            id = defaultId;
        }

        String title = yaml.getString("title", id);
        PageMode mode = PageMode.parse(yaml.getString("mode", "HUD"));
        boolean autoOpen = yaml.getBoolean("auto-open", false);
        String permission = yaml.getString("permission", "");
        int defaultRefresh = mode == PageMode.SCREEN
                ? config.cursor().screenRefreshTicks()
                : 10;
        int refreshTicks = Math.max(1, yaml.getInt("refresh-ticks", defaultRefresh));
        int canvasWidth = Math.max(160, yaml.getInt("canvas.width", config.rendering().canvasWidth()));
        int canvasHeight = Math.max(90, yaml.getInt("canvas.height", config.rendering().canvasHeight()));
        boolean closeOnSneak = yaml.getBoolean("close-on-sneak", true);
        boolean dimBackground = yaml.getBoolean("dim-background", mode == PageMode.SCREEN);
        boolean movable = yaml.getBoolean("movable", mode == PageMode.HUD);
        int maxScroll = Math.max(0, yaml.getInt("max-scroll", 0));
        boolean shared = yaml.getBoolean("shared", false);
        int maxPlayers = clamp(yaml.getInt("max-players", 4), 2, 16);
        boolean adaptiveGlass = yaml.getBoolean("adaptive-glass", false);

        Map<String, Map<String, UiColor>> themes = parseThemes(yaml);
        Map<String, UiColor> defaultPalette = themes.getOrDefault("default", Map.of());
        Map<String, Map<String, String>> colorBindings = new LinkedHashMap<>();

        List<UiElement> elements = new ArrayList<>();
        List<Map<?, ?>> rawElements = yaml.getMapList("elements");
        int autoIndex = 0;
        for (Map<?, ?> map : rawElements) {
            autoIndex++;
            UiElement element = parseElement(id, map, autoIndex, defaultPalette, colorBindings);
            if (element != null) {
                elements.add(element);
            }
        }

        return new UiPage(
                id,
                title,
                mode,
                autoOpen,
                permission.isBlank() ? null : permission,
                refreshTicks,
                canvasWidth,
                canvasHeight,
                closeOnSneak,
                dimBackground,
                elements,
                movable,
                themes,
                colorBindings,
                maxScroll,
                shared,
                maxPlayers,
                adaptiveGlass
        );
    }

    private static Map<String, Map<String, UiColor>> parseThemes(YamlConfiguration yaml) {
        ConfigurationSection section = yaml.getConfigurationSection("themes");
        if (section == null) {
            section = yaml.getConfigurationSection("looks");
        }
        if (section == null) {
            return Map.of();
        }
        Map<String, Map<String, UiColor>> out = new LinkedHashMap<>();
        for (String themeName : section.getKeys(false)) {
            ConfigurationSection paletteSec = section.getConfigurationSection(themeName);
            if (paletteSec == null) continue;
            Map<String, UiColor> palette = new LinkedHashMap<>();
            for (String token : paletteSec.getKeys(false)) {
                UiColor color = UiColor.parse(paletteSec.getString(token), null);
                if (color != null) {
                    palette.put(token.trim().toLowerCase(Locale.ROOT), color);
                }
            }
            if (!palette.isEmpty()) {
                out.put(themeName.trim().toLowerCase(Locale.ROOT), palette);
            }
        }
        return out;
    }

    private UiElement parseElement(
            String pageId,
            Map<?, ?> map,
            int index,
            Map<String, UiColor> defaultPalette,
            Map<String, Map<String, String>> allBindings
    ) {
        String type = str(map, "type", "").trim().toLowerCase(Locale.ROOT);
        String elemId = sanitizeId(str(map, "id", "el_" + index));
        int x = intVal(map, "x", 0);
        int y = intVal(map, "y", 0);
        int z = intVal(map, "z", index);
        String visibleIf = str(map, "visible-if", "");
        if (visibleIf.isBlank()) {
            visibleIf = null;
        }
        Map<String, String> elemBindings = new LinkedHashMap<>();

        UiElement elem = switch (type) {
            case "panel", "box", "rect", "card" -> new UiElement.PanelElement(
                    elemId,
                    x,
                    y,
                    Math.max(1, intVal(map, "width", 100)),
                    Math.max(1, intVal(map, "height", 40)),
                    z,
                    visibleIf,
                    parseColor(map, "color", UiColor.DARK_CARD, defaultPalette, elemBindings),
                    map.containsKey("gradient-end")
                            ? parseColor(map, "gradient-end", null, defaultPalette, elemBindings)
                            : null,
                    map.containsKey("border-color")
                            ? parseColor(map, "border-color", null, defaultPalette, elemBindings)
                            : null,
                    Math.max(0, intVal(map, "border-width", 1)),
                    Math.max(0, intVal(map, "radius", 4)),
                    boolVal(map, "shadow", false),
                    UiStyle.parse(str(map, "style", "MODERN"))
            );
            case "image", "img", "icon" -> new UiElement.ImageElement(
                    elemId,
                    x,
                    y,
                    Math.max(1, intVal(map, "width", 32)),
                    Math.max(1, intVal(map, "height", 32)),
                    z,
                    visibleIf,
                    str(map, "source", ""),
                    Math.max(0, intVal(map, "radius", 0)),
                    clamp(intVal(map, "slice", 0), 0, 64)
            );
            case "gif", "animation", "anim" -> new UiElement.GifElement(
                    elemId,
                    x,
                    y,
                    Math.max(1, intVal(map, "width", 32)),
                    Math.max(1, intVal(map, "height", 32)),
                    z,
                    visibleIf,
                    str(map, "source", ""),
                    Math.max(0, intVal(map, "radius", 0)),
                    clamp(intVal(map, "max-frames", 32), 1, 64),
                    Math.max(0.1, Math.min(5.0, doubleVal(map, "speed", 1.0)))
            );
            case "player_head", "head", "avatar" -> {
                int rawSize = intVal(map, "size", intVal(map, "width", 16));
                int snappedSize = Math.max(8, Math.min(48, (rawSize / 8) * 8));
                yield new UiElement.PlayerHeadElement(
                        elemId,
                        x,
                        y,
                        snappedSize,
                        z,
                        visibleIf,
                        boolVal(map, "hat", true)
                );
            }
            case "minimap", "map" -> {
                int grid = clamp(intVal(map, "grid-size", 20), 8, 32);
                int rawSize = clamp(intVal(map, "size", intVal(map, "width", grid * 3)), grid * 2, 160);
                yield new UiElement.MinimapElement(
                        elemId,
                        x,
                        y,
                        rawSize,
                        grid,
                        clamp(intVal(map, "blocks-per-cell", 2), 1, 8),
                        z,
                        visibleIf,
                        boolVal(map, "rotate", true),
                        boolVal(map, "show-players", true),
                        boolVal(map, "show-waypoints", true),
                        map.containsKey("border-color")
                                ? parseColor(map, "border-color", new UiColor(0xFF334155), defaultPalette, elemBindings)
                                : new UiColor(0xFF334155),
                        clamp(intVal(map, "radius", 3), 0, 12)
                );
            }
            case "item_icon", "item" -> new UiElement.ItemIconElement(
                    elemId,
                    x,
                    y,
                    clamp(intVal(map, "size", intVal(map, "width", 20)), 8, 48),
                    z,
                    visibleIf,
                    str(map, "material", "diamond_sword").trim().toLowerCase(Locale.ROOT),
                    boolVal(map, "glint", false),
                    boolVal(map, "slot-frame", true),
                    blankToNull(str(map, "texture", "")),
                    blankToNull(str(map, "slot", "").trim().toLowerCase(Locale.ROOT))
            );
            case "radial_gauge", "gauge", "ring" -> new UiElement.RadialGaugeElement(
                    elemId,
                    x,
                    y,
                    clamp(intVal(map, "size", intVal(map, "width", 36)), 16, 96),
                    z,
                    visibleIf,
                    str(map, "value", "75"),
                    str(map, "max", "100"),
                    parseColor(map, "track-color", new UiColor(0x96142036), defaultPalette, elemBindings),
                    parseColor(map, "fill-color", new UiColor(0xFF38BDF8), defaultPalette, elemBindings),
                    map.containsKey("fill-end-color")
                            ? parseColor(map, "fill-end-color", null, defaultPalette, elemBindings)
                            : new UiColor(0xFFC084FC),
                    clamp(intVal(map, "thickness", 4), 2, 10),
                    clamp(intVal(map, "steps", 20), 8, 32),
                    boolVal(map, "glass-center", true)
            );
            case "text", "label" -> {
                int fontSize = clamp(intVal(map, "size", 8), 6, 24);
                yield new UiElement.TextElement(
                        elemId,
                        x,
                        y,
                        Math.max(0, intVal(map, "width", 0)),
                        fontSize,
                        z,
                        visibleIf,
                        str(map, "text", ""),
                        str(map, "font", config.rendering().defaultFont()),
                        fontSize,
                        TextAlign.parse(str(map, "align", "LEFT")),
                        parseColor(map, "color", UiColor.WHITE, defaultPalette, elemBindings),
                        boolVal(map, "bold", false),
                        boolVal(map, "shadow", true)
                );
            }
            case "progress_bar", "progressbar", "bar" -> new UiElement.ProgressBarElement(
                    elemId,
                    x,
                    y,
                    Math.max(4, intVal(map, "width", 80)),
                    Math.max(2, intVal(map, "height", 8)),
                    z,
                    visibleIf,
                    str(map, "value", "50"),
                    str(map, "max", "100"),
                    parseColor(map, "background-color", new UiColor(0xCC1E293B), defaultPalette, elemBindings),
                    parseColor(map, "fill-color", UiColor.ACCENT_BLUE, defaultPalette, elemBindings),
                    map.containsKey("fill-end-color")
                            ? parseColor(map, "fill-end-color", null, defaultPalette, elemBindings)
                            : null,
                    map.containsKey("border-color")
                            ? parseColor(map, "border-color", null, defaultPalette, elemBindings)
                            : null,
                    Math.max(0, intVal(map, "radius", 3)),
                    clamp(intVal(map, "steps", 20), 4, 40),
                    clamp(intVal(map, "segments", 0), 0, 40),
                    boolVal(map, "trailing", true)
            );
            case "button", "btn" -> new UiElement.ButtonElement(
                    elemId,
                    x,
                    y,
                    Math.max(8, intVal(map, "width", 90)),
                    Math.max(8, intVal(map, "height", 22)),
                    z,
                    visibleIf,
                    str(map, "label", "Button"),
                    str(map, "font", config.rendering().defaultFont()),
                    clamp(intVal(map, "size", 8), 6, 20),
                    parseColor(map, "label-color", new UiColor(0xFFE2E8F0), defaultPalette, elemBindings),
                    parseColor(map, "hover-label-color", UiColor.WHITE, defaultPalette, elemBindings),
                    parseColor(map, "color", new UiColor(0xE61E293B), defaultPalette, elemBindings),
                    parseColor(map, "hover-color", new UiColor(0xF22563EB), defaultPalette, elemBindings),
                    parseColor(map, "border-color", new UiColor(0xFF334155), defaultPalette, elemBindings),
                    parseColor(map, "hover-border-color", new UiColor(0xFF60A5FA), defaultPalette, elemBindings),
                    Math.max(0, intVal(map, "border-width", 1)),
                    Math.max(0, intVal(map, "radius", 4)),
                    blankToNull(str(map, "tooltip", "")),
                    stringList(map, "on-click"),
                    blankToNull(str(map, "sound", "")),
                    UiStyle.parse(str(map, "style", "MODERN"))
            );
            default -> {
                logger.warning("Unknown element type '" + type + "' in page '" + pageId + "' (element #" + index + ")");
                yield null;
            }
        };

        if (elem != null && !elemBindings.isEmpty()) {
            allBindings.put(elemId, elemBindings);
        }
        return elem;
    }

    private static UiColor parseColor(
            Map<?, ?> map,
            String prop,
            UiColor fallback,
            Map<String, UiColor> defaultPalette,
            Map<String, String> elemBindings
    ) {
        String raw = str(map, prop, "").trim();
        if (raw.startsWith("@") && raw.length() > 1) {
            String token = raw.substring(1).trim().toLowerCase(Locale.ROOT);
            elemBindings.put(prop, token);
            return defaultPalette.getOrDefault(token, fallback);
        }
        return UiColor.parse(raw, fallback);
    }

    private static String deriveId(Path root, Path file) {
        String fileName = file.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        return sanitizeId(stem);
    }

    private static String sanitizeId(String raw) {
        return raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private static String str(Map<?, ?> map, String key, String def) {
        Object v = map.get(key);
        return v == null ? def : String.valueOf(v);
    }

    private static int intVal(Map<?, ?> map, String key, int def) {
        Object v = map.get(key);
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v != null) {
            try {
                return (int) Math.round(Double.parseDouble(String.valueOf(v).trim()));
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    private static double doubleVal(Map<?, ?> map, String key, double def) {
        Object v = map.get(key);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v != null) {
            try {
                return Double.parseDouble(String.valueOf(v).trim().replace(',', '.'));
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    private static boolean boolVal(Map<?, ?> map, String key, boolean def) {
        Object v = map.get(key);
        if (v instanceof Boolean b) {
            return b;
        }
        if (v != null) {
            return Boolean.parseBoolean(String.valueOf(v).trim());
        }
        return def;
    }

    private static List<String> stringList(Map<?, ?> map, String key) {
        Object v = map.get(key);
        if (v instanceof List<?> list) {
            List<String> out = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return Collections.unmodifiableList(out);
        }
        if (v instanceof String s && !s.isBlank()) {
            return List.of(s);
        }
        return List.of();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
