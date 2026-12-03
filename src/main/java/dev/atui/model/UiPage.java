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

    /**
     * Returns a proportionally scaled copy of this page for comfortable sizing across
     * different Minecraft GUI scales without modifying the canonical YAML definition.
     * For {@link PageMode#SCREEN}, scales around the visual screen center {@code (W/2, H*0.47)}
     * so menus float cleanly above the hotbar. For {@link PageMode#HUD}, scales around the
     * HUD's own nearest edge/corner anchor so corner-pinned HUDs stay flush with screen borders.
     */
    public UiPage scaled(double scale) {
        if (!Double.isFinite(scale) || Math.abs(scale - 1.0) < 0.005 || elements.isEmpty()) {
            return this;
        }
        double clamped = Math.max(0.45, Math.min(1.25, scale));
        double anchorX;
        double anchorY;
        if (mode == PageMode.SCREEN) {
            anchorX = canvasWidth / 2.0;
            anchorY = canvasHeight * 0.47;
        } else {
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
            int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            for (UiElement e : elements) {
                minX = Math.min(minX, e.x());
                maxX = Math.max(maxX, e.x() + Math.max(1, e.width()));
                minY = Math.min(minY, e.y());
                maxY = Math.max(maxY, e.y() + Math.max(1, e.height()));
            }
            double midX = (minX + maxX) / 2.0;
            double midY = (minY + maxY) / 2.0;
            anchorX = midX > canvasWidth * 0.62 ? maxX : (midX < canvasWidth * 0.38 ? minX : canvasWidth / 2.0);
            anchorY = midY > canvasHeight * 0.62 ? maxY : (midY < canvasHeight * 0.38 ? minY : midY);
        }

        double fontScale = clamped < 1.0 ? Math.max(0.80, clamped) : clamped;
        List<UiElement> scaledElems = new ArrayList<>(elements.size());
        for (UiElement elem : elements) {
            scaledElems.add(scaleElement(elem, anchorX, anchorY, clamped, fontScale));
        }

        return new UiPage(
                id, title, mode, autoOpen, permission, refreshTicks,
                canvasWidth, canvasHeight, closeOnSneak, dimBackground,
                scaledElems, movable, themes, colorBindings,
                maxScroll, shared, maxPlayers, adaptiveGlass
        );
    }

    private static UiElement scaleElement(UiElement elem, double ax, double ay, double s, double fontScale) {
        int sx = (int) Math.round(ax + (elem.x() - ax) * s);
        int sy = (int) Math.round(ay + (elem.y() - ay) * s);
        return switch (elem) {
            case UiElement.PanelElement p -> {
                int sw = p.width() <= 2 ? p.width() : Math.max(2, (int) Math.round(p.width() * s));
                int sh = p.height() <= 2 ? p.height() : Math.max(2, (int) Math.round(p.height() * s));
                int sr = p.cornerRadius() <= 0 ? 0 : Math.max(1, (int) Math.round(p.cornerRadius() * s));
                yield new UiElement.PanelElement(
                        p.id(), sx, sy, sw, sh, p.zIndex(), p.visibleIf(),
                        p.fillColor(), p.gradientEndColor(), p.borderColor(),
                        p.borderWidth(), sr, p.shadow(), p.style()
                );
            }
            case UiElement.TextElement t -> {
                int sw = t.width() <= 0 ? 0 : Math.max(4, (int) Math.round(t.width() * s));
                int sh = t.height() <= 0 ? 0 : Math.max(4, (int) Math.round(t.height() * s));
                int sf = Math.max(6, (int) Math.round(t.fontSize() * fontScale));
                yield new UiElement.TextElement(
                        t.id(), sx, sy, sw, sh, t.zIndex(), t.visibleIf(),
                        t.text(), t.font(), sf, t.align(), t.color(), t.bold(), t.shadow()
                );
            }
            case UiElement.ProgressBarElement b -> new UiElement.ProgressBarElement(
                    b.id(), sx, sy,
                    Math.max(8, (int) Math.round(b.width() * s)),
                    Math.max(3, (int) Math.round(b.height() * s)),
                    b.zIndex(), b.visibleIf(), b.valueExpr(), b.maxExpr(),
                    b.backgroundColor(), b.fillColor(), b.fillEndColor(), b.borderColor(),
                    b.cornerRadius() <= 0 ? 0 : Math.max(1, (int) Math.round(b.cornerRadius() * s)),
                    b.steps(), b.segments(), b.trailing()
            );
            case UiElement.ButtonElement btn -> new UiElement.ButtonElement(
                    btn.id(), sx, sy,
                    Math.max(10, (int) Math.round(btn.width() * s)),
                    Math.max(10, (int) Math.round(btn.height() * s)),
                    btn.zIndex(), btn.visibleIf(), btn.label(), btn.font(),
                    Math.max(6, (int) Math.round(btn.fontSize() * fontScale)),
                    btn.labelColor(), btn.hoverLabelColor(), btn.fillColor(), btn.hoverFillColor(),
                    btn.borderColor(), btn.hoverBorderColor(), btn.borderWidth(),
                    btn.cornerRadius() <= 0 ? 0 : Math.max(1, (int) Math.round(btn.cornerRadius() * s)),
                    btn.tooltip(), btn.onClick(), btn.clickSound(), btn.style()
            );
            case UiElement.ImageElement img -> new UiElement.ImageElement(
                    img.id(), sx, sy,
                    Math.max(2, (int) Math.round(img.width() * s)),
                    Math.max(2, (int) Math.round(img.height() * s)),
                    img.zIndex(), img.visibleIf(), img.source(),
                    img.cornerRadius() <= 0 ? 0 : Math.max(1, (int) Math.round(img.cornerRadius() * s)),
                    img.slice()
            );
            case UiElement.GifElement gif -> new UiElement.GifElement(
                    gif.id(), sx, sy,
                    Math.max(2, (int) Math.round(gif.width() * s)),
                    Math.max(2, (int) Math.round(gif.height() * s)),
                    gif.zIndex(), gif.visibleIf(), gif.source(),
                    gif.cornerRadius() <= 0 ? 0 : Math.max(1, (int) Math.round(gif.cornerRadius() * s)),
                    gif.maxFrames(), gif.speed()
            );
            case UiElement.PlayerHeadElement head -> {
                int headSz = Math.max(8, ((int) Math.round(head.size() * s) / 8) * 8);
                yield new UiElement.PlayerHeadElement(
                        head.id(), sx, sy, headSz, head.zIndex(), head.visibleIf(), head.showHat()
                );
            }
            case UiElement.ItemIconElement item -> new UiElement.ItemIconElement(
                    item.id(), sx, sy,
                    Math.max(10, (int) Math.round(item.size() * s)),
                    item.zIndex(), item.visibleIf(), item.material(),
                    item.glint(), item.slotFrame(), item.customTexture(), item.liveSlot()
            );
            case UiElement.RadialGaugeElement rg -> new UiElement.RadialGaugeElement(
                    rg.id(), sx, sy,
                    Math.max(12, (int) Math.round(rg.size() * s)),
                    rg.zIndex(), rg.visibleIf(), rg.valueExpr(), rg.maxExpr(),
                    rg.trackColor(), rg.fillColor(), rg.fillEndColor(),
                    Math.max(2, (int) Math.round(rg.thickness() * s)),
                    rg.steps(), rg.glassCenter()
            );
            case UiElement.MinimapElement mm -> new UiElement.MinimapElement(
                    mm.id(), sx, sy,
                    Math.max(16, (int) Math.round(mm.size() * s)),
                    mm.gridSize(), mm.blocksPerCell(),
                    mm.zIndex(), mm.visibleIf(), mm.rotate(), mm.showPlayers(), mm.showWaypoints(),
                    mm.borderColor(),
                    mm.cornerRadius() <= 0 ? 0 : Math.max(1, (int) Math.round(mm.cornerRadius() * s))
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
