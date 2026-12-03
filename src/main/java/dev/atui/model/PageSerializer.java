package dev.atui.model;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Serializes a {@link UiPage} cleanly back to human-readable YAML format
 * compatible with {@link PageLoader}.
 */
public final class PageSerializer {

    private PageSerializer() {}

    public static String toYamlString(UiPage page) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("id", page.id());
        yaml.set("title", page.title());
        yaml.set("mode", page.mode().name());
        yaml.set("auto-open", page.autoOpen());
        if (page.permission() != null && !page.permission().isBlank()) {
            yaml.set("permission", page.permission());
        }
        yaml.set("refresh-ticks", page.refreshTicks());
        yaml.set("close-on-sneak", page.closeOnSneak());
        yaml.set("dim-background", page.dimBackground());
        yaml.set("movable", page.movable());
        if (page.adaptiveGlass()) {
            yaml.set("adaptive-glass", true);
        }
        if (page.maxScroll() > 0) {
            yaml.set("max-scroll", page.maxScroll());
        }
        if (page.shared()) {
            yaml.set("shared", true);
            yaml.set("max-players", page.maxPlayers());
        }
        yaml.set("canvas.width", page.canvasWidth());
        yaml.set("canvas.height", page.canvasHeight());

        if (!page.themes().isEmpty()) {
            for (Map.Entry<String, Map<String, UiColor>> themeEntry : page.themes().entrySet()) {
                for (Map.Entry<String, UiColor> colorEntry : themeEntry.getValue().entrySet()) {
                    yaml.set("themes." + themeEntry.getKey() + "." + colorEntry.getKey(), colorEntry.getValue().toHex());
                }
            }
        }

        List<Map<String, Object>> serializedElements = new ArrayList<>(page.elements().size());
        for (UiElement elem : page.elements()) {
            Map<String, String> bindings = page.colorBindings().getOrDefault(elem.id(), Map.of());
            serializedElements.add(serializeElement(elem, bindings));
        }
        yaml.set("elements", serializedElements);

        return "# Saved by atUI Web Visual Editor\n" + yaml.saveToString();
    }

    public static Path saveToDisk(Path pagesRoot, Path existingPath, UiPage page) throws IOException {
        Path target = existingPath;
        if (target == null) {
            String subDir = page.mode() == PageMode.SCREEN ? "screens" : "hud";
            target = pagesRoot.resolve(subDir).resolve(page.id() + ".yml").normalize();
        }
        Path normalizedRoot = pagesRoot.toAbsolutePath().normalize();
        Path normalizedTarget = target.toAbsolutePath().normalize();
        if (!normalizedTarget.startsWith(normalizedRoot)) {
            throw new IllegalArgumentException("Refusing to write page outside pages directory: " + target);
        }
        Files.createDirectories(normalizedTarget.getParent());
        Files.writeString(normalizedTarget, toYamlString(page), StandardCharsets.UTF_8);
        return normalizedTarget;
    }

    private static Map<String, Object> serializeElement(UiElement elem, Map<String, String> bindings) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", elem.id());
        switch (elem) {
            case UiElement.PanelElement p -> {
                map.put("type", "panel");
                putGeometry(map, p, true);
                map.put("color", colorOrToken(bindings, "color", p.fillColor()));
                if (p.gradientEndColor() != null || bindings.containsKey("gradient-end")) {
                    map.put("gradient-end", colorOrToken(bindings, "gradient-end", p.gradientEndColor()));
                }
                if (p.borderColor() != null || bindings.containsKey("border-color")) {
                    map.put("border-color", colorOrToken(bindings, "border-color", p.borderColor()));
                    map.put("border-width", p.borderWidth());
                }
                map.put("radius", p.cornerRadius());
                map.put("shadow", p.shadow());
            }
            case UiElement.ImageElement img -> {
                map.put("type", "image");
                putGeometry(map, img, true);
                map.put("source", img.source());
                map.put("radius", img.cornerRadius());
                if (img.slice() > 0) {
                    map.put("slice", img.slice());
                }
            }
            case UiElement.GifElement gif -> {
                map.put("type", "gif");
                putGeometry(map, gif, true);
                map.put("source", gif.source());
                map.put("radius", gif.cornerRadius());
                map.put("max-frames", gif.maxFrames());
                map.put("speed", gif.speed());
            }
            case UiElement.PlayerHeadElement head -> {
                map.put("type", "player_head");
                map.put("x", head.x());
                map.put("y", head.y());
                map.put("size", head.size());
                map.put("z", head.zIndex());
                if (head.visibleIf() != null && !head.visibleIf().isBlank()) {
                    map.put("visible-if", head.visibleIf());
                }
                map.put("hat", head.showHat());
            }
            case UiElement.MinimapElement mm -> {
                map.put("type", "minimap");
                map.put("x", mm.x());
                map.put("y", mm.y());
                map.put("size", mm.size());
                map.put("grid-size", mm.gridSize());
                map.put("blocks-per-cell", mm.blocksPerCell());
                map.put("z", mm.zIndex());
                if (mm.visibleIf() != null && !mm.visibleIf().isBlank()) {
                    map.put("visible-if", mm.visibleIf());
                }
                map.put("rotate", mm.rotate());
                map.put("show-players", mm.showPlayers());
                map.put("show-waypoints", mm.showWaypoints());
                map.put("border-color", colorOrToken(bindings, "border-color", mm.borderColor()));
                map.put("radius", mm.cornerRadius());
            }
            case UiElement.ItemIconElement item -> {
                map.put("type", "item_icon");
                map.put("x", item.x());
                map.put("y", item.y());
                map.put("size", item.size());
                map.put("z", item.zIndex());
                if (item.visibleIf() != null && !item.visibleIf().isBlank()) {
                    map.put("visible-if", item.visibleIf());
                }
                map.put("material", item.material());
                if (item.hasLiveSlot()) {
                    map.put("slot", item.liveSlot());
                }
                map.put("glint", item.glint());
                map.put("slot-frame", item.slotFrame());
                if (item.customTexture() != null && !item.customTexture().isBlank()) {
                    map.put("texture", item.customTexture());
                }
            }
            case UiElement.RadialGaugeElement rg -> {
                map.put("type", "radial_gauge");
                map.put("x", rg.x());
                map.put("y", rg.y());
                map.put("size", rg.size());
                map.put("z", rg.zIndex());
                if (rg.visibleIf() != null && !rg.visibleIf().isBlank()) {
                    map.put("visible-if", rg.visibleIf());
                }
                map.put("value", rg.valueExpr());
                map.put("max", rg.maxExpr());
                map.put("track-color", colorOrToken(bindings, "track-color", rg.trackColor()));
                map.put("fill-color", colorOrToken(bindings, "fill-color", rg.fillColor()));
                if (rg.fillEndColor() != null || bindings.containsKey("fill-end-color")) {
                    map.put("fill-end-color", colorOrToken(bindings, "fill-end-color", rg.fillEndColor()));
                }
                map.put("thickness", rg.thickness());
                map.put("steps", rg.steps());
                map.put("glass-center", rg.glassCenter());
            }
            case UiElement.TextElement t -> {
                map.put("type", "text");
                map.put("x", t.x());
                map.put("y", t.y());
                if (t.width() > 0) {
                    map.put("width", t.width());
                }
                map.put("z", t.zIndex());
                if (t.visibleIf() != null && !t.visibleIf().isBlank()) {
                    map.put("visible-if", t.visibleIf());
                }
                map.put("text", t.text());
                map.put("font", t.font());
                map.put("size", t.fontSize());
                map.put("align", t.align().name());
                map.put("color", colorOrToken(bindings, "color", t.color()));
                map.put("bold", t.bold());
                map.put("shadow", t.shadow());
            }
            case UiElement.ProgressBarElement b -> {
                map.put("type", "progress_bar");
                putGeometry(map, b, true);
                map.put("value", b.valueExpr());
                map.put("max", b.maxExpr());
                map.put("background-color", colorOrToken(bindings, "background-color", b.backgroundColor()));
                map.put("fill-color", colorOrToken(bindings, "fill-color", b.fillColor()));
                if (b.fillEndColor() != null || bindings.containsKey("fill-end-color")) {
                    map.put("fill-end-color", colorOrToken(bindings, "fill-end-color", b.fillEndColor()));
                }
                if (b.borderColor() != null || bindings.containsKey("border-color")) {
                    map.put("border-color", colorOrToken(bindings, "border-color", b.borderColor()));
                }
                map.put("radius", b.cornerRadius());
                map.put("steps", b.steps());
                if (b.segments() > 0) {
                    map.put("segments", b.segments());
                }
                if (!b.trailing()) {
                    map.put("trailing", false);
                }
            }
            case UiElement.ButtonElement btn -> {
                map.put("type", "button");
                putGeometry(map, btn, true);
                map.put("label", btn.label());
                map.put("font", btn.font());
                map.put("size", btn.fontSize());
                map.put("label-color", colorOrToken(bindings, "label-color", btn.labelColor()));
                map.put("hover-label-color", colorOrToken(bindings, "hover-label-color", btn.hoverLabelColor()));
                map.put("color", colorOrToken(bindings, "color", btn.fillColor()));
                map.put("hover-color", colorOrToken(bindings, "hover-color", btn.hoverFillColor()));
                map.put("border-color", colorOrToken(bindings, "border-color", btn.borderColor()));
                map.put("hover-border-color", colorOrToken(bindings, "hover-border-color", btn.hoverBorderColor()));
                map.put("border-width", btn.borderWidth());
                map.put("radius", btn.cornerRadius());
                if (btn.tooltip() != null && !btn.tooltip().isBlank()) {
                    map.put("tooltip", btn.tooltip());
                }
                if (btn.clickSound() != null && !btn.clickSound().isBlank()) {
                    map.put("sound", btn.clickSound());
                }
                map.put("on-click", new ArrayList<>(btn.onClick()));
            }
        }
        return map;
    }

    private static String colorOrToken(Map<String, String> bindings, String prop, UiColor fallback) {
        String token = bindings.get(prop);
        if (token != null && !token.isBlank()) {
            return "@" + token;
        }
        return fallback != null ? fallback.toHex() : "#FFFFFFFF";
    }

    private static void putGeometry(Map<String, Object> map, UiElement elem, boolean includeSize) {
        map.put("x", elem.x());
        map.put("y", elem.y());
        if (includeSize) {
            map.put("width", elem.width());
            map.put("height", elem.height());
        }
        map.put("z", elem.zIndex());
        if (elem.visibleIf() != null && !elem.visibleIf().isBlank()) {
            map.put("visible-if", elem.visibleIf());
        }
    }
}
