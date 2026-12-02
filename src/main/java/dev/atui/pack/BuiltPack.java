package dev.atui.pack;

import net.kyori.adventure.key.Key;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable snapshot of a built atUI resource pack and its glyph lookup tables,
 * including multi-theme glyphs and shared-PNG vertical HUD offset font variants.
 */
public record BuiltPack(
        Path zipPath,
        byte[] zipBytes,
        String sha1Hex,
        UUID packUuid,
        Map<String, GlyphRef> graphicGlyphs,
        Map<Integer, Key> hudOffsetUiFonts,
        Map<String, FontAtlasBuilder.BakedFontAtlas> fontAtlases,
        Map<FontAtlasBuilder.FontVariantKey, Key> textFontVariants,
        Map<Integer, Key> cursorNormalFonts,
        Map<Integer, Key> cursorHoverFonts,
        int cursorAdvance,
        int cursorYStep,
        int hudYStep,
        int hudYRange,
        int anchorYOffset
) {

    public record GlyphRef(Key fontKey, char codepoint, int advance) {
        public GlyphRef withFont(Key newFont) {
            return new GlyphRef(newFont, codepoint, advance);
        }
    }

    public GlyphRef glyph(String lookupKey) {
        return graphicGlyphs.get(lookupKey);
    }

    public GlyphRef glyph(String lookupKey, int offsetY) {
        GlyphRef base = graphicGlyphs.get(lookupKey);
        if (base == null) {
            return null;
        }
        int snapped = snapHudOffsetY(offsetY);
        if (snapped == 0) {
            return base;
        }
        Key shiftedFont = hudOffsetUiFonts.get(snapped);
        return shiftedFont != null ? base.withFont(shiftedFont) : base;
    }

    public GlyphRef glyphForTheme(String pageId, String theme, String elementId, int offsetY) {
        if (theme != null && !theme.isBlank() && !"default".equalsIgnoreCase(theme)) {
            GlyphRef themed = glyph(ResourcePackBuilder.themedElementKey(pageId, theme, elementId), offsetY);
            if (themed != null) {
                return themed;
            }
        }
        return glyph(ResourcePackBuilder.elementKey(pageId, elementId), offsetY);
    }

    public GlyphRef progressGlyphForTheme(String pageId, String theme, String elementId, int step, int offsetY) {
        if (theme != null && !theme.isBlank() && !"default".equalsIgnoreCase(theme)) {
            GlyphRef themed = glyph(ResourcePackBuilder.themedProgressKey(pageId, theme, elementId, step), offsetY);
            if (themed != null) {
                return themed;
            }
        }
        return glyph(ResourcePackBuilder.progressKey(pageId, elementId, step), offsetY);
    }

    public int snapHudOffsetY(int rawOffsetY) {
        if (hudYRange <= 0 || hudYStep <= 0) {
            return 0;
        }
        int clamped = Math.max(-hudYRange, Math.min(hudYRange, rawOffsetY));
        return Math.round((float) clamped / hudYStep) * hudYStep;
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
