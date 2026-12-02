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
        yaml.set("canvas.width", page.canvasWidth());
        yaml.set("canvas.height", page.canvasHeight());

        List<Map<String, Object>> serializedElements = new ArrayList<>(page.elements().size());
        for (UiElement elem : page.elements()) {
            serializedElements.add(serializeElement(elem));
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

    private static Map<String, Object> serializeElement(UiElement elem) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", elem.id());
        switch (elem) {
            case UiElement.PanelElement p -> {
                map.put("type", "panel");
                putGeometry(map, p, true);
                map.put("color", p.fillColor().toHex());
                if (p.gradientEndColor() != null) {
                    map.put("gradient-end", p.gradientEndColor().toHex());
                }
                if (p.borderColor() != null) {
                    map.put("border-color", p.borderColor().toHex());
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
                map.put("color", t.color().toHex());
                map.put("bold", t.bold());
                map.put("shadow", t.shadow());
            }
            case UiElement.ProgressBarElement b -> {
                map.put("type", "progress_bar");
                putGeometry(map, b, true);
                map.put("value", b.valueExpr());
                map.put("max", b.maxExpr());
                map.put("background-color", b.backgroundColor().toHex());
                map.put("fill-color", b.fillColor().toHex());
                if (b.fillEndColor() != null) {
                    map.put("fill-end-color", b.fillEndColor().toHex());
                }
                if (b.borderColor() != null) {
                    map.put("border-color", b.borderColor().toHex());
                }
                map.put("radius", b.cornerRadius());
                map.put("steps", b.steps());
            }
            case UiElement.ButtonElement btn -> {
                map.put("type", "button");
                putGeometry(map, btn, true);
                map.put("label", btn.label());
                map.put("font", btn.font());
                map.put("size", btn.fontSize());
                map.put("label-color", btn.labelColor().toHex());
                map.put("hover-label-color", btn.hoverLabelColor().toHex());
                map.put("color", btn.fillColor().toHex());
                map.put("hover-color", btn.hoverFillColor().toHex());
                map.put("border-color", btn.borderColor().toHex());
                map.put("hover-border-color", btn.hoverBorderColor().toHex());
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
