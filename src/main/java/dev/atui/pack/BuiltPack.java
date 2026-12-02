package dev.atui.pack;

import net.kyori.adventure.key.Key;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable snapshot of a built atUI resource pack and its glyph lookup tables.
 */
public record BuiltPack(
        Path zipPath,
        byte[] zipBytes,
        String sha1Hex,
        UUID packUuid,
        Map<String, GlyphRef> graphicGlyphs,
        Map<String, FontAtlasBuilder.BakedFontAtlas> fontAtlases,
        Map<FontAtlasBuilder.FontVariantKey, Key> textFontVariants,
        Map<Integer, Key> cursorNormalFonts,
        Map<Integer, Key> cursorHoverFonts,
        int cursorAdvance,
        int cursorYStep,
        int anchorYOffset
) {

    public record GlyphRef(Key fontKey, char codepoint, int advance) {}

    public GlyphRef glyph(String lookupKey) {
        return graphicGlyphs.get(lookupKey);
    }

    public FontAtlasBuilder.BakedFontAtlas fontAtlas(String fontName, int fontSize) {
        String key = FontAtlasBuilder.sanitize(fontName) + "_" + fontSize;
        return fontAtlases.get(key);
    }

    public Key textFontKey(String fontName, int fontSize, int y) {
        String family = FontAtlasBuilder.sanitize(fontName);
        int ascent = Math.min(fontSize, anchorYOffset - y);
        FontAtlasBuilder.FontVariantKey variant = new FontAtlasBuilder.FontVariantKey(family, fontSize, ascent);
        return textFontVariants.get(variant);
    }

    public Key cursorFontKey(int cursorY, boolean hovering) {
        int snapped = Math.max(0, (cursorY / cursorYStep) * cursorYStep);
        Map<Integer, Key> map = hovering ? cursorHoverFonts : cursorNormalFonts;
        Key direct = map.get(snapped);
        if (direct != null) {
            return direct;
        }
        return map.values().stream().findFirst().orElse(null);
    }

    public Set<Character> supportedChars(String fontName, int fontSize) {
        FontAtlasBuilder.BakedFontAtlas atlas = fontAtlas(fontName, fontSize);
        return atlas != null ? atlas.charAdvances().keySet() : Set.of();
    }
}
