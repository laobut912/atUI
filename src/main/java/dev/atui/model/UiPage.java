package dev.atui.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable definition of a HUD overlay or interactive Screen UI page, including optional
 * per-player repositioning ({@code movable}) and multi-theme color palettes ({@code themes}).
 */
public record UiPage(
        String id,
        String title,
        PageMode mode,
        boolean autoOpen,
        String permission,
        int refreshTicks,
        int canvasWidth,
        int canvasHeight,
        boolean closeOnSneak,
        boolean dimBackground,
        List<UiElement> elements,
        boolean movable,
        Map<String, Map<String, UiColor>> themes,
        Map<String, Map<String, String>> colorBindings,
        int maxScroll,
        boolean shared,
        int maxPlayers,
        boolean adaptiveGlass
) {

    public UiPage(
            String id,
            String title,
            PageMode mode,
            boolean autoOpen,
            String permission,
            int refreshTicks,
            int canvasWidth,
            int canvasHeight,
            boolean closeOnSneak,
            boolean dimBackground,
            List<UiElement> elements
    ) {
        this(id, title, mode, autoOpen, permission, refreshTicks, canvasWidth, canvasHeight,
                closeOnSneak, dimBackground, elements, mode == PageMode.HUD, Map.of(), Map.of(), 0, false, 4, false);
    }

    public UiPage(
            String id,
            String title,
            PageMode mode,
            boolean autoOpen,
            String permission,
            int refreshTicks,
            int canvasWidth,
            int canvasHeight,
            boolean closeOnSneak,
            boolean dimBackground,
            List<UiElement> elements,
            boolean movable,
            Map<String, Map<String, UiColor>> themes,
            Map<String, Map<String, String>> colorBindings
    ) {
        this(id, title, mode, autoOpen, permission, refreshTicks, canvasWidth, canvasHeight,
                closeOnSneak, dimBackground, elements, movable, themes, colorBindings, 0, false, 4, false);
    }

    public UiPage(
            String id,
            String title,
            PageMode mode,
            boolean autoOpen,
            String permission,
            int refreshTicks,
            int canvasWidth,
            int canvasHeight,
            boolean closeOnSneak,
            boolean dimBackground,
            List<UiElement> elements,
            boolean movable,
            Map<String, Map<String, UiColor>> themes,
            Map<String, Map<String, String>> colorBindings,
            int maxScroll
    ) {
        this(id, title, mode, autoOpen, permission, refreshTicks, canvasWidth, canvasHeight,
                closeOnSneak, dimBackground, elements, movable, themes, colorBindings, maxScroll, false, 4, false);
    }

    public UiPage(
            String id,
            String title,
            PageMode mode,
            boolean autoOpen,
            String permission,
            int refreshTicks,
            int canvasWidth,
            int canvasHeight,
            boolean closeOnSneak,
            boolean dimBackground,
            List<UiElement> elements,
            boolean movable,
            Map<String, Map<String, UiColor>> themes,
            Map<String, Map<String, String>> colorBindings,
            int maxScroll,
            boolean shared,
            int maxPlayers
    ) {
        this(id, title, mode, autoOpen, permission, refreshTicks, canvasWidth, canvasHeight,
                closeOnSneak, dimBackground, elements, movable, themes, colorBindings, maxScroll, shared, maxPlayers, false);
    }

    public UiPage {
        elements = elements.stream()
                .sorted(Comparator.comparingInt(UiElement::zIndex))
                .toList();
        themes = themes == null ? Map.of() : deepCopyThemes(themes);
        colorBindings = colorBindings == null ? Map.of() : deepCopyBindings(colorBindings);
    }

    public List<UiElement.ButtonElement> buttons() {
        return elements.stream()
                .filter(UiElement.ButtonElement.class::isInstance)
                .map(UiElement.ButtonElement.class::cast)
                .toList();
    }

    public List<String> themeNames() {
        List<String> names = new ArrayList<>();
        names.add("default");
        for (String key : themes.keySet()) {
            if (!"default".equals(key)) {
                names.add(key);
            }
        }
        return Collections.unmodifiableList(names);
    }

    public boolean hasTheme(String themeName) {
        if (themeName == null) return false;
        String lower = themeName.toLowerCase(Locale.ROOT);
        return "default".equals(lower) || themes.containsKey(lower);
    }

    public String normalizeTheme(String requested) {
        if (requested == null || requested.isBlank()) {
            return "default";
        }
        String lower = requested.trim().toLowerCase(Locale.ROOT);
        return themes.containsKey(lower) ? lower : "default";
    }

    /**
     * Resolves an element's concrete colors for a given {@code themeName}, falling back
     * smoothly to the default theme or element's own literal colors when unbound.
     */
    public UiElement resolveElementForTheme(UiElement elem, String themeName) {
        String resolvedTheme = normalizeTheme(themeName);
        if ("default".equals(resolvedTheme) || colorBindings.isEmpty()) {
            return elem;
        }
        Map<String, String> bindings = colorBindings.get(elem.id());
        if (bindings == null || bindings.isEmpty()) {
            return elem;
        }
        Map<String, UiColor> palette = themes.getOrDefault(resolvedTheme, Map.of());
        if (palette.isEmpty()) {
            return elem;
        }

        return switch (elem) {
            case UiElement.PanelElement p -> new UiElement.PanelElement(
                    p.id(), p.x(), p.y(), p.width(), p.height(), p.zIndex(), p.visibleIf(),
                    pick(palette, bindings, "color", p.fillColor()),
                    pick(palette, bindings, "gradient-end", p.gradientEndColor()),
                    pick(palette, bindings, "border-color", p.borderColor()),
                    p.borderWidth(), p.cornerRadius(), p.shadow(),
                    UiStyle.forTheme(resolvedTheme, p.style())
            );
            case UiElement.TextElement t -> new UiElement.TextElement(
                    t.id(), t.x(), t.y(), t.width(), t.height(), t.zIndex(), t.visibleIf(),
                    t.text(), t.font(), t.fontSize(), t.align(),
                    pick(palette, bindings, "color", t.color()),
                    t.bold(), t.shadow()
            );
            case UiElement.ProgressBarElement b -> new UiElement.ProgressBarElement(
                    b.id(), b.x(), b.y(), b.width(), b.height(), b.zIndex(), b.visibleIf(),
                    b.valueExpr(), b.maxExpr(),
                    pick(palette, bindings, "background-color", b.backgroundColor()),
                    pick(palette, bindings, "fill-color", b.fillColor()),
                    pick(palette, bindings, "fill-end-color", b.fillEndColor()),
                    pick(palette, bindings, "border-color", b.borderColor()),
                    b.cornerRadius(), b.steps(), b.segments(), b.trailing()
            );
            case UiElement.ButtonElement btn -> new UiElement.ButtonElement(
                    btn.id(), btn.x(), btn.y(), btn.width(), btn.height(), btn.zIndex(), btn.visibleIf(),
                    btn.label(), btn.font(), btn.fontSize(),
                    pick(palette, bindings, "label-color", btn.labelColor()),
                    pick(palette, bindings, "hover-label-color", btn.hoverLabelColor()),
                    pick(palette, bindings, "color", btn.fillColor()),
                    pick(palette, bindings, "hover-color", btn.hoverFillColor()),
                    pick(palette, bindings, "border-color", btn.borderColor()),
                    pick(palette, bindings, "hover-border-color", btn.hoverBorderColor()),
                    btn.borderWidth(), btn.cornerRadius(), btn.tooltip(), btn.onClick(), btn.clickSound(),
                    UiStyle.GLASS
            );
            case UiElement.ImageElement img -> img;
            case UiElement.GifElement gif -> gif;
            case UiElement.PlayerHeadElement head -> head;
            case UiElement.ItemIconElement item -> item;
            case UiElement.RadialGaugeElement rg -> new UiElement.RadialGaugeElement(
                    rg.id(), rg.x(), rg.y(), rg.size(), rg.zIndex(), rg.visibleIf(),
                    rg.valueExpr(), rg.maxExpr(),
                    pick(palette, bindings, "track-color", rg.trackColor()),
                    pick(palette, bindings, "fill-color", rg.fillColor()),
                    pick(palette, bindings, "fill-end-color", rg.fillEndColor()),
                    rg.thickness(), rg.steps(), rg.glassCenter()
            );
            case UiElement.MinimapElement mm -> new UiElement.MinimapElement(
                    mm.id(), mm.x(), mm.y(), mm.size(), mm.gridSize(), mm.blocksPerCell(),
                    mm.zIndex(), mm.visibleIf(), mm.rotate(), mm.showPlayers(), mm.showWaypoints(),
                    pick(palette, bindings, "border-color", mm.borderColor()), mm.cornerRadius()
            );
        };
    }

    private static UiColor pick(Map<String, UiColor> palette, Map<String, String> bindings, String prop, UiColor fallback) {
        String token = bindings.get(prop);
        if (token == null) {
            return fallback;
        }
        return palette.getOrDefault(token, fallback);
    }

    private static Map<String, Map<String, UiColor>> deepCopyThemes(Map<String, Map<String, UiColor>> src) {
        Map<String, Map<String, UiColor>> out = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, UiColor>> entry : src.entrySet()) {
            out.put(entry.getKey().toLowerCase(Locale.ROOT), Map.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Map<String, String>> deepCopyBindings(Map<String, Map<String, String>> src) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> entry : src.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                out.put(entry.getKey(), Map.copyOf(entry.getValue()));
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
