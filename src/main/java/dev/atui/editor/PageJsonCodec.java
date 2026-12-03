package dev.atui.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.model.UiStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Bidirectional JSON codec between {@link UiPage}/{@link UiElement} and the Web Visual Editor API.
 */
public final class PageJsonCodec {

    public static final Pattern VALID_ID = Pattern.compile("^[a-z0-9_-]{1,48}$");

    private PageJsonCodec() {}

    public static JsonObject encodePage(UiPage page) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", page.id());
        obj.addProperty("title", page.title());
        obj.addProperty("mode", page.mode().name());
        obj.addProperty("autoOpen", page.autoOpen());
        obj.addProperty("permission", page.permission() == null ? "" : page.permission());
        obj.addProperty("refreshTicks", page.refreshTicks());
        obj.addProperty("canvasWidth", page.canvasWidth());
        obj.addProperty("canvasHeight", page.canvasHeight());
        obj.addProperty("closeOnSneak", page.closeOnSneak());
        obj.addProperty("dimBackground", page.dimBackground());
        obj.addProperty("maxScroll", page.maxScroll());
        obj.addProperty("shared", page.shared());
        obj.addProperty("maxPlayers", page.maxPlayers());
        obj.addProperty("adaptiveGlass", page.adaptiveGlass());

        JsonArray elems = new JsonArray();
        for (UiElement elem : page.elements()) {
            elems.add(encodeElement(elem));
        }
        obj.add("elements", elems);
        return obj;
    }

    public static JsonObject encodeElement(UiElement elem) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", elem.id());
        obj.addProperty("x", elem.x());
        obj.addProperty("y", elem.y());
        obj.addProperty("width", elem.width());
        obj.addProperty("height", elem.height());
        obj.addProperty("zIndex", elem.zIndex());
        obj.addProperty("visibleIf", elem.visibleIf() == null ? "" : elem.visibleIf());

        switch (elem) {
            case UiElement.PanelElement p -> {
                obj.addProperty("type", "panel");
                obj.addProperty("fillColor", p.fillColor().toHex());
                obj.addProperty("gradientEndColor", p.gradientEndColor() == null ? "" : p.gradientEndColor().toHex());
                obj.addProperty("borderColor", p.borderColor() == null ? "" : p.borderColor().toHex());
                obj.addProperty("borderWidth", p.borderWidth());
                obj.addProperty("cornerRadius", p.cornerRadius());
                obj.addProperty("shadow", p.shadow());
                obj.addProperty("style", p.style().name());
            }
            case UiElement.ImageElement img -> {
                obj.addProperty("type", "image");
                obj.addProperty("source", img.source());
                obj.addProperty("cornerRadius", img.cornerRadius());
                obj.addProperty("slice", img.slice());
            }
            case UiElement.GifElement gif -> {
                obj.addProperty("type", "gif");
                obj.addProperty("source", gif.source());
                obj.addProperty("cornerRadius", gif.cornerRadius());
                obj.addProperty("maxFrames", gif.maxFrames());
                obj.addProperty("speed", gif.speed());
            }
            case UiElement.PlayerHeadElement head -> {
                obj.addProperty("type", "player_head");
                obj.addProperty("size", head.size());
                obj.addProperty("showHat", head.showHat());
            }
            case UiElement.MinimapElement mm -> {
                obj.addProperty("type", "minimap");
                obj.addProperty("size", mm.size());
                obj.addProperty("gridSize", mm.gridSize());
                obj.addProperty("blocksPerCell", mm.blocksPerCell());
                obj.addProperty("rotate", mm.rotate());
                obj.addProperty("showPlayers", mm.showPlayers());
                obj.addProperty("showWaypoints", mm.showWaypoints());
                obj.addProperty("borderColor", mm.borderColor() == null ? "" : mm.borderColor().toHex());
                obj.addProperty("cornerRadius", mm.cornerRadius());
            }
            case UiElement.ItemIconElement item -> {
                obj.addProperty("type", "item_icon");
                obj.addProperty("size", item.size());
                obj.addProperty("material", item.material());
                obj.addProperty("glint", item.glint());
                obj.addProperty("slotFrame", item.slotFrame());
                obj.addProperty("customTexture", item.customTexture() == null ? "" : item.customTexture());
                obj.addProperty("liveSlot", item.liveSlot() == null ? "" : item.liveSlot());
            }
            case UiElement.RadialGaugeElement rg -> {
                obj.addProperty("type", "radial_gauge");
                obj.addProperty("size", rg.size());
                obj.addProperty("valueExpr", rg.valueExpr());
                obj.addProperty("maxExpr", rg.maxExpr());
                obj.addProperty("trackColor", rg.trackColor().toHex());
                obj.addProperty("fillColor", rg.fillColor().toHex());
                obj.addProperty("fillEndColor", rg.fillEndColor() == null ? "" : rg.fillEndColor().toHex());
                obj.addProperty("thickness", rg.thickness());
                obj.addProperty("steps", rg.steps());
                obj.addProperty("glassCenter", rg.glassCenter());
            }
            case UiElement.TextElement t -> {
                obj.addProperty("type", "text");
                obj.addProperty("text", t.text());
                obj.addProperty("font", t.font());
                obj.addProperty("fontSize", t.fontSize());
                obj.addProperty("align", t.align().name());
                obj.addProperty("color", t.color().toHex());
                obj.addProperty("bold", t.bold());
                obj.addProperty("shadow", t.shadow());
            }
            case UiElement.ProgressBarElement b -> {
                obj.addProperty("type", "progress_bar");
                obj.addProperty("valueExpr", b.valueExpr());
                obj.addProperty("maxExpr", b.maxExpr());
                obj.addProperty("backgroundColor", b.backgroundColor().toHex());
                obj.addProperty("fillColor", b.fillColor().toHex());
                obj.addProperty("fillEndColor", b.fillEndColor() == null ? "" : b.fillEndColor().toHex());
                obj.addProperty("borderColor", b.borderColor() == null ? "" : b.borderColor().toHex());
                obj.addProperty("cornerRadius", b.cornerRadius());
                obj.addProperty("steps", b.steps());
                obj.addProperty("segments", b.segments());
                obj.addProperty("trailing", b.trailing());
            }
            case UiElement.ButtonElement btn -> {
                obj.addProperty("type", "button");
                obj.addProperty("label", btn.label());
                obj.addProperty("font", btn.font());
                obj.addProperty("fontSize", btn.fontSize());
                obj.addProperty("labelColor", btn.labelColor().toHex());
                obj.addProperty("hoverLabelColor", btn.hoverLabelColor().toHex());
                obj.addProperty("fillColor", btn.fillColor().toHex());
                obj.addProperty("hoverFillColor", btn.hoverFillColor().toHex());
                obj.addProperty("borderColor", btn.borderColor().toHex());
                obj.addProperty("hoverBorderColor", btn.hoverBorderColor().toHex());
                obj.addProperty("borderWidth", btn.borderWidth());
                obj.addProperty("cornerRadius", btn.cornerRadius());
                obj.addProperty("style", btn.style().name());
                obj.addProperty("tooltip", btn.tooltip() == null ? "" : btn.tooltip());
                obj.addProperty("clickSound", btn.clickSound() == null ? "" : btn.clickSound());
                JsonArray actions = new JsonArray();
                for (String a : btn.onClick()) {
                    actions.add(a);
                }
                obj.add("onClick", actions);
            }
        }
        return obj;
    }

    public static UiPage decodePage(JsonObject obj, String defaultFont) {
        String id = str(obj, "id", "").trim().toLowerCase(Locale.ROOT);
        if (!VALID_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid page id '" + id + "'. Use 1-48 lowercase letters, digits, '_' or '-'.");
        }
        String title = str(obj, "title", id);
        PageMode mode = PageMode.parse(str(obj, "mode", "HUD"));
        boolean autoOpen = bool(obj, "autoOpen", false);
        String permission = blankToNull(str(obj, "permission", ""));
        int refreshTicks = clamp(num(obj, "refreshTicks", mode == PageMode.SCREEN ? 1 : 10), 1, 200);
        int canvasWidth = clamp(num(obj, "canvasWidth", 480), 160, 1920);
        int canvasHeight = clamp(num(obj, "canvasHeight", 270), 90, 1080);
        boolean closeOnSneak = bool(obj, "closeOnSneak", true);
        boolean dimBackground = bool(obj, "dimBackground", mode == PageMode.SCREEN);
        int maxScroll = clamp(num(obj, "maxScroll", 0), 0, 100);
        boolean shared = bool(obj, "shared", false);
        int maxPlayers = clamp(num(obj, "maxPlayers", 2), 1, 16);
        boolean adaptiveGlass = bool(obj, "adaptiveGlass", false);

        List<UiElement> elements = new ArrayList<>();
        if (obj.has("elements") && obj.get("elements").isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray("elements");
            int idx = 0;
            for (JsonElement je : arr) {
                if (!je.isJsonObject()) continue;
                idx++;
                elements.add(decodeElement(je.getAsJsonObject(), idx, defaultFont));
            }
        }

        return new UiPage(
                id,
                title,
                mode,
                autoOpen,
                permission,
                refreshTicks,
                canvasWidth,
                canvasHeight,
                closeOnSneak,
                dimBackground,
                elements,
                mode == PageMode.HUD,
                java.util.Map.of(),
                java.util.Map.of(),
                maxScroll,
                shared,
                maxPlayers,
                adaptiveGlass
        );
    }

    private static UiElement decodeElement(JsonObject obj, int index, String defaultFont) {
        String type = str(obj, "type", "panel").trim().toLowerCase(Locale.ROOT);
        String rawId = str(obj, "id", "el_" + index).trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        if (rawId.isBlank()) {
            rawId = "el_" + index;
        }
        int x = num(obj, "x", 0);
        int y = num(obj, "y", 0);
        int z = num(obj, "zIndex", index);
        String visibleIf = blankToNull(str(obj, "visibleIf", ""));

        return switch (type) {
            case "panel" -> new UiElement.PanelElement(
                    rawId, x, y,
                    clamp(num(obj, "width", 100), 1, 1920),
                    clamp(num(obj, "height", 40), 1, 1080),
                    z, visibleIf,
                    UiColor.parse(str(obj, "fillColor", "#DC0F172A"), UiColor.DARK_CARD),
                    parseOptionalColor(str(obj, "gradientEndColor", "")),
                    parseOptionalColor(str(obj, "borderColor", "")),
                    clamp(num(obj, "borderWidth", 1), 0, 16),
                    clamp(num(obj, "cornerRadius", 4), 0, 64),
                    bool(obj, "shadow", false),
                    UiStyle.parse(str(obj, "style", "MODERN"))
            );
            case "image" -> new UiElement.ImageElement(
                    rawId, x, y,
                    clamp(num(obj, "width", 32), 1, 1920),
                    clamp(num(obj, "height", 32), 1, 1080),
                    z, visibleIf,
                    str(obj, "source", ""),
                    clamp(num(obj, "cornerRadius", 0), 0, 64),
                    clamp(num(obj, "slice", 0), 0, 64)
            );
            case "gif" -> new UiElement.GifElement(
                    rawId, x, y,
                    clamp(num(obj, "width", 32), 1, 1920),
                    clamp(num(obj, "height", 32), 1, 1080),
                    z, visibleIf,
                    str(obj, "source", ""),
                    clamp(num(obj, "cornerRadius", 0), 0, 64),
                    clamp(num(obj, "maxFrames", 32), 1, 64),
                    Math.max(0.1, Math.min(5.0, dbl(obj, "speed", 1.0)))
            );
            case "player_head" -> {
                int rawSize = num(obj, "size", num(obj, "width", 16));
                int snappedSize = Math.max(8, Math.min(48, (rawSize / 8) * 8));
                yield new UiElement.PlayerHeadElement(
                        rawId, x, y, snappedSize, z, visibleIf, bool(obj, "showHat", true)
                );
            }
            case "minimap" -> {
                int grid = clamp(num(obj, "gridSize", 20), 8, 32);
                int size = clamp(num(obj, "size", num(obj, "width", grid * 3)), grid * 2, 160);
                yield new UiElement.MinimapElement(
                        rawId, x, y, size, grid,
                        clamp(num(obj, "blocksPerCell", 2), 1, 8),
                        z, visibleIf,
                        bool(obj, "rotate", true),
                        bool(obj, "showPlayers", true),
                        bool(obj, "showWaypoints", true),
                        UiColor.parse(str(obj, "borderColor", "#FF334155"), new UiColor(0xFF334155)),
                        clamp(num(obj, "cornerRadius", 3), 0, 12)
                );
            }
            case "item_icon", "item" -> {
                int size = clamp(num(obj, "size", num(obj, "width", 20)), 8, 48);
                yield new UiElement.ItemIconElement(
                        rawId, x, y, size, z, visibleIf,
                        nonBlank(str(obj, "material", "diamond_sword"), "diamond_sword").toLowerCase(Locale.ROOT),
                        bool(obj, "glint", false),
                        bool(obj, "slotFrame", true),
                        blankToNull(str(obj, "customTexture", "")),
                        blankToNull(str(obj, "liveSlot", "").trim().toLowerCase(Locale.ROOT))
                );
            }
            case "radial_gauge", "gauge", "ring" -> {
                int size = clamp(num(obj, "size", num(obj, "width", 36)), 16, 96);
                yield new UiElement.RadialGaugeElement(
                        rawId, x, y, size, z, visibleIf,
                        str(obj, "valueExpr", "75"),
                        str(obj, "maxExpr", "100"),
                        UiColor.parse(str(obj, "trackColor", "#96142036"), new UiColor(0x96142036)),
                        UiColor.parse(str(obj, "fillColor", "#FF38BDF8"), UiColor.ACCENT_BLUE),
                        parseOptionalColor(str(obj, "fillEndColor", "#FFC084FC")),
                        clamp(num(obj, "thickness", 4), 2, 10),
                        clamp(num(obj, "steps", 20), 8, 32),
                        bool(obj, "glassCenter", true)
                );
            }
            case "text" -> {
                int fontSize = clamp(num(obj, "fontSize", 8), 6, 24);
                yield new UiElement.TextElement(
                        rawId, x, y,
                        clamp(num(obj, "width", 0), 0, 1920),
                        fontSize,
                        z, visibleIf,
                        str(obj, "text", "Text"),
                        nonBlank(str(obj, "font", defaultFont), defaultFont),
                        fontSize,
                        TextAlign.parse(str(obj, "align", "LEFT")),
                        UiColor.parse(str(obj, "color", "#FFFFFFFF"), UiColor.WHITE),
                        bool(obj, "bold", false),
                        bool(obj, "shadow", true)
                );
            }
            case "progress_bar" -> new UiElement.ProgressBarElement(
                    rawId, x, y,
                    clamp(num(obj, "width", 80), 4, 1920),
                    clamp(num(obj, "height", 8), 2, 1080),
                    z, visibleIf,
                    str(obj, "valueExpr", "50"),
                    str(obj, "maxExpr", "100"),
                    UiColor.parse(str(obj, "backgroundColor", "#CC1E293B"), new UiColor(0xCC1E293B)),
                    UiColor.parse(str(obj, "fillColor", "#FF38BDF8"), UiColor.ACCENT_BLUE),
                    parseOptionalColor(str(obj, "fillEndColor", "")),
                    parseOptionalColor(str(obj, "borderColor", "")),
                    clamp(num(obj, "cornerRadius", 3), 0, 32),
                    clamp(num(obj, "steps", 20), 4, 40),
                    clamp(num(obj, "segments", 0), 0, 40),
                    bool(obj, "trailing", true)
            );
            case "button" -> {
                List<String> actions = new ArrayList<>();
                if (obj.has("onClick") && obj.get("onClick").isJsonArray()) {
                    for (JsonElement a : obj.getAsJsonArray("onClick")) {
                        if (a.isJsonPrimitive()) {
                            String s = a.getAsString().trim();
                            if (!s.isEmpty()) actions.add(s);
                        }
                    }
                }
                yield new UiElement.ButtonElement(
                        rawId, x, y,
                        clamp(num(obj, "width", 100), 8, 1920),
                        clamp(num(obj, "height", 24), 8, 1080),
                        z, visibleIf,
                        str(obj, "label", "Button"),
                        nonBlank(str(obj, "font", defaultFont), defaultFont),
                        clamp(num(obj, "fontSize", 8), 6, 20),
                        UiColor.parse(str(obj, "labelColor", "#FFE2E8F0"), new UiColor(0xFFE2E8F0)),
                        UiColor.parse(str(obj, "hoverLabelColor", "#FFFFFFFF"), UiColor.WHITE),
                        UiColor.parse(str(obj, "fillColor", "#E61E293B"), new UiColor(0xE61E293B)),
                        UiColor.parse(str(obj, "hoverFillColor", "#F22563EB"), new UiColor(0xF22563EB)),
                        UiColor.parse(str(obj, "borderColor", "#FF334155"), new UiColor(0xFF334155)),
                        UiColor.parse(str(obj, "hoverBorderColor", "#FF60A5FA"), new UiColor(0xFF60A5FA)),
                        clamp(num(obj, "borderWidth", 1), 0, 12),
                        clamp(num(obj, "cornerRadius", 4), 0, 64),
                        blankToNull(str(obj, "tooltip", "")),
                        actions,
                        blankToNull(str(obj, "clickSound", "")),
                        UiStyle.parse(str(obj, "style", "MODERN"))
                );
            }
            default -> throw new IllegalArgumentException("Unsupported element type: " + type);
        };
    }

    private static UiColor parseOptionalColor(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return UiColor.parse(raw, null);
    }

    private static String str(JsonObject obj, String key, String def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        return obj.get(key).getAsString();
    }

    private static int num(JsonObject obj, String key, int def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        try {
            return (int) Math.round(obj.get(key).getAsDouble());
        } catch (Exception ignored) {
            return def;
        }
    }

    private static double dbl(JsonObject obj, String key, double def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        try {
            return obj.get(key).getAsDouble();
        } catch (Exception ignored) {
            return def;
        }
    }

    private static boolean bool(JsonObject obj, String key, boolean def) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return def;
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return def;
        }
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String nonBlank(String s, String def) {
        return (s == null || s.isBlank()) ? def : s.trim();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
