package dev.atui.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;

/**
 * Binary-decomposed negative and positive pixel advance glyphs backed by Minecraft's
 * native {@code space} font provider. Allows exact 1-pixel horizontal positioning
 * with zero core shader dependency across Minecraft 26.1–26.3.
 */
public final class SpaceGlyphs {

    public static final Key FONT_KEY = Key.key("atui", "space");

    private static final int[] POWERS = { 512, 256, 128, 64, 32, 16, 8, 4, 2, 1 };
    private static final char POS_BASE = '\uE000';
    private static final char NEG_BASE = '\uE010';

    private SpaceGlyphs() {}

    /**
     * Produces the raw PUA string advancing the cursor by {@code pixels} (positive or negative).
     */
    public static String rawAdvance(int pixels) {
        if (pixels == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(12);
        int remaining = Math.abs(pixels);
        char base = pixels > 0 ? POS_BASE : NEG_BASE;

        while (remaining >= 512) {
            sb.append(base);
            remaining -= 512;
        }
        for (int i = 1; i < POWERS.length; i++) {
            int p = POWERS[i];
            if (remaining >= p) {
                sb.append((char) (base + i));
                remaining -= p;
            }
        }
        return sb.toString();
    }

    /**
     * Produces an Adventure {@link Component} advancing horizontally by {@code pixels}.
     */
    public static Component advance(int pixels) {
        if (pixels == 0) {
            return Component.empty();
        }
        return Component.text(rawAdvance(pixels)).font(FONT_KEY);
    }

    /**
     * Generates the {@code assets/atui/font/space.json} definition for the resource pack.
     */
    public static JsonObject buildFontJson() {
        JsonObject advances = new JsonObject();
        for (int i = 0; i < POWERS.length; i++) {
            advances.addProperty(String.valueOf((char) (POS_BASE + i)), POWERS[i]);
            advances.addProperty(String.valueOf((char) (NEG_BASE + i)), -POWERS[i]);
        }

        JsonObject provider = new JsonObject();
        provider.addProperty("type", "space");
        provider.add("advances", advances);

        JsonArray providers = new JsonArray();
        providers.add(provider);

        JsonObject root = new JsonObject();
        root.add("providers", providers);
        return root;
    }
}
