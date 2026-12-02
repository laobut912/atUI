package dev.atui.model;

import dev.atui.config.AtUiConfig;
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
 * Loads declarative {@code .yml} page definitions recursively from {@code plugins/atUI/pages/}.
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

        List<UiElement> elements = new ArrayList<>();
        List<Map<?, ?>> rawElements = yaml.getMapList("elements");
        int autoIndex = 0;
        for (Map<?, ?> map : rawElements) {
            autoIndex++;
            UiElement element = parseElement(id, map, autoIndex);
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
                elements
        );
    }

    private UiElement parseElement(String pageId, Map<?, ?> map, int index) {
        String type = str(map, "type", "").trim().toLowerCase(Locale.ROOT);
        String elemId = sanitizeId(str(map, "id", "el_" + index));
        int x = intVal(map, "x", 0);
        int y = intVal(map, "y", 0);
        int z = intVal(map, "z", index);
        String visibleIf = str(map, "visible-if", "");
        if (visibleIf.isBlank()) {
            visibleIf = null;
        }

        return switch (type) {
            case "panel", "box", "rect", "card" -> new UiElement.PanelElement(
                    elemId,
                    x,
                    y,
                    Math.max(1, intVal(map, "width", 100)),
                    Math.max(1, intVal(map, "height", 40)),
                    z,
                    visibleIf,
                    UiColor.parse(str(map, "color", "#D80F172A"), UiColor.DARK_CARD),
                    map.containsKey("gradient-end")
                            ? UiColor.parse(str(map, "gradient-end", ""), null)
                            : null,
                    map.containsKey("border-color")
                            ? UiColor.parse(str(map, "border-color", ""), null)
                            : null,
                    Math.max(0, intVal(map, "border-width", 1)),
                    Math.max(0, intVal(map, "radius", 4)),
                    boolVal(map, "shadow", false)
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
                    Math.max(0, intVal(map, "radius", 0))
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
                        UiColor.parse(str(map, "color", "#FFFFFF"), UiColor.WHITE),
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
                    UiColor.parse(str(map, "background-color", "#CC1E293B"), new UiColor(0xCC1E293B)),
                    UiColor.parse(str(map, "fill-color", "#FF38BDF8"), UiColor.ACCENT_BLUE),
                    map.containsKey("fill-end-color")
                            ? UiColor.parse(str(map, "fill-end-color", ""), null)
                            : null,
                    map.containsKey("border-color")
                            ? UiColor.parse(str(map, "border-color", ""), null)
                            : null,
                    Math.max(0, intVal(map, "radius", 3)),
                    clamp(intVal(map, "steps", 20), 4, 40)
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
                    UiColor.parse(str(map, "label-color", "#E2E8F0"), new UiColor(0xFFE2E8F0)),
                    UiColor.parse(str(map, "hover-label-color", "#FFFFFF"), UiColor.WHITE),
                    UiColor.parse(str(map, "color", "#E61E293B"), new UiColor(0xE61E293B)),
                    UiColor.parse(str(map, "hover-color", "#F22563EB"), new UiColor(0xF22563EB)),
                    UiColor.parse(str(map, "border-color", "#FF334155"), new UiColor(0xFF334155)),
                    UiColor.parse(str(map, "hover-border-color", "#FF60A5FA"), new UiColor(0xFF60A5FA)),
                    Math.max(0, intVal(map, "border-width", 1)),
                    Math.max(0, intVal(map, "radius", 4)),
                    blankToNull(str(map, "tooltip", "")),
                    stringList(map, "on-click"),
                    blankToNull(str(map, "sound", ""))
            );
            default -> {
                logger.warning("Unknown element type '" + type + "' in page '" + pageId + "' (element #" + index + ")");
                yield null;
            }
        };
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
