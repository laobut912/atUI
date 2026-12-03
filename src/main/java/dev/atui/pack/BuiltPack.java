package dev.atui.pack;

import net.kyori.adventure.key.Key;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable snapshot of a built atUI resource pack and its glyph lookup tables,
 * including multi-theme glyphs, shared-PNG vertical HUD offsets, animated GIF timelines,
 * and shared single-pixel rows for live 8x8 player head avatars.
 */
public record BuiltPack(
        Path zipPath,
        byte[] zipBytes,
        String sha1Hex,
        UUID packUuid,
        Map<String, GlyphRef> graphicGlyphs,
        Map<String, GifTimeline> gifTimelines,
        Map<Integer, Key> hudOffsetUiFonts,
        Map<String, FontAtlasBuilder.BakedFontAtlas> fontAtlases,
        Map<FontAtlasBuilder.FontVariantKey, Key> textFontVariants,
        Map<Integer, Key> cursorNormalFonts,
        Map<Integer, Key> cursorHoverFonts,
        int cursorAdvance,
        int cursorYStep,
        int hudYStep,
        int hudYRange,
        int anchorYOffset,
        PackMerger.MergeReport mergeReport
) {

    public record GlyphTile(char codepoint, int offsetX, int advance) {}

    public record GlyphRef(Key fontKey, char codepoint, int advance, List<GlyphTile> tiles) {
        public GlyphRef(Key fontKey, char codepoint, int advance) {
            this(fontKey, codepoint, advance, List.of());
        }

        public boolean isTiled() {
            return tiles != null && !tiles.isEmpty();
        }

        public GlyphRef withFont(Key newFont) {
            return new GlyphRef(newFont, codepoint, advance, tiles);
        }
    }

    public record GifTimeline(int frameCount, int[] cumulativeEndMs, int totalDurationMs) {
        public int frameIndexAt(long nowMillis) {
            if (frameCount <= 1 || totalDurationMs <= 0) {
                return 0;
            }
            int t = (int) Math.floorMod(nowMillis, totalDurationMs);
            for (int i = 0; i < cumulativeEndMs.length; i++) {
                if (t < cumulativeEndMs[i]) {
                    return i;
                }
            }
            return frameCount - 1;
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

    public GlyphRef progressTrackGlyphForTheme(String pageId, String theme, String elementId, int offsetY) {
        if (theme != null && !theme.isBlank() && !"default".equalsIgnoreCase(theme)) {
            GlyphRef themed = glyph(ResourcePackBuilder.themedProgressTrackKey(pageId, theme, elementId), offsetY);
            if (themed != null) {
                return themed;
            }
        }
        return glyph(ResourcePackBuilder.progressTrackKey(pageId, elementId), offsetY);
    }

    public GlyphRef progressTrailGlyph(String pageId, String elementId, int step, int offsetY) {
        if (step <= 0) {
            return null;
        }
        return glyph(ResourcePackBuilder.progressTrailKey(pageId, elementId, step), offsetY);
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

    public GlyphRef buttonHoverShimmerGlyph(String pageId, String elementId, long nowMillis) {
        int frame = (int) Math.floorMod(nowMillis / 220L, AssetBaker.SHIMMER_FRAMES);
        GlyphRef shimmer = glyph(ResourcePackBuilder.buttonHoverShimmerKey(pageId, elementId, frame));
        return shimmer != null ? shimmer : glyph(ResourcePackBuilder.buttonKey(pageId, elementId, true));
    }

    public GlyphRef itemIconGlyph(String pageId, String elementId, boolean glint, long nowMillis, int offsetY) {
        if (glint) {
            int frame = (int) Math.floorMod(nowMillis / 160L, ItemIconBaker.GLINT_FRAMES);
            GlyphRef g = glyph(ResourcePackBuilder.itemGlintKey(pageId, elementId, frame), offsetY);
            if (g != null) {
                return g;
            }
        }
        return glyph(ResourcePackBuilder.elementKey(pageId, elementId), offsetY);
    }

    public GlyphRef liveItemIconGlyph(
            String pageId,
            String elementId,
            String catalogKey,
            boolean glint,
            long nowMillis,
            int offsetY
    ) {
        if (glint && !ItemIconBaker.isEmptySlotKey(catalogKey)) {
            int frame = (int) Math.floorMod(nowMillis / 160L, ItemIconBaker.GLINT_FRAMES);
            GlyphRef g = glyph(ResourcePackBuilder.liveSlotKey(pageId, elementId, catalogKey, frame), offsetY);
            if (g != null) {
                return g;
            }
        }
        return glyph(ResourcePackBuilder.liveSlotKey(pageId, elementId, catalogKey, -1), offsetY);
    }

    public GlyphRef radialGaugeGlyphForTheme(String pageId, String theme, String elementId, int step, int offsetY) {
        if (theme != null && !theme.isBlank() && !"default".equalsIgnoreCase(theme)) {
            GlyphRef themed = glyph(ResourcePackBuilder.themedRadialGaugeKey(pageId, theme, elementId, step), offsetY);
            if (themed != null) {
                return themed;
            }
        }
        return glyph(ResourcePackBuilder.radialGaugeKey(pageId, elementId, step), offsetY);
    }

    public GlyphRef buttonClickGlyph(String pageId, String elementId) {
        return glyph(ResourcePackBuilder.buttonClickKey(pageId, elementId));
    }

    public GlyphRef scrollIndicatorGlyph(String pageId, int activePage) {
        return glyph(ResourcePackBuilder.scrollIndicatorKey(pageId, activePage));
    }

    public GlyphRef gifFrameGlyph(String pageId, String elementId, long nowMillis, int offsetY) {
        GifTimeline timeline = gifTimelines.get(ResourcePackBuilder.elementKey(pageId, elementId));
        if (timeline == null || timeline.frameCount() <= 0) {
            return null;
        }
        int frame = timeline.frameIndexAt(nowMillis);
        return glyph(ResourcePackBuilder.gifFrameKey(pageId, elementId, frame), offsetY);
    }

    public GlyphRef headRowGlyph(String pageId, String elementId, int row, int offsetY) {
        return glyph(ResourcePackBuilder.headRowKey(pageId, elementId, row), offsetY);
    }

    public GlyphRef minimapRowGlyph(String pageId, String elementId, int row, int offsetY) {
        return glyph(ResourcePackBuilder.minimapRowKey(pageId, elementId, row), offsetY);
    }

    public int snapHudOffsetY(int rawOffsetY) {
        if (hudYRange <= 0 || hudYStep <= 0) {
            return 0;
        }
        int clamped = Math.max(-hudYRange, Math.min(hudYRange, rawOffsetY));
        return Math.round((float) clamped / hudYStep) * hudYStep;
    }

    public FontAtlasBuilder.BakedFontAtlas fontAtlas(String fontName, int fontSize) {
        return fontAtlas(fontName, fontSize, false);
    }

    public FontAtlasBuilder.BakedFontAtlas fontAtlas(String fontName, int fontSize, boolean bold) {
        String key = FontAtlasBuilder.familyKey(fontName, bold) + "_" + fontSize;
        FontAtlasBuilder.BakedFontAtlas found = fontAtlases.get(key);
        if (found != null || !bold) {
            return found;
        }
        return fontAtlases.get(FontAtlasBuilder.sanitize(fontName) + "_" + fontSize);
    }

    public Key textFontKey(String fontName, int fontSize, int y) {
        return textFontKey(fontName, fontSize, y, false);
    }

    public Key textFontKey(String fontName, int fontSize, int y, boolean bold) {
        String family = FontAtlasBuilder.familyKey(fontName, bold);
        int ascent = Math.min(fontSize, anchorYOffset - y);
        FontAtlasBuilder.FontVariantKey variant = new FontAtlasBuilder.FontVariantKey(family, fontSize, ascent);
        Key found = textFontVariants.get(variant);
        if (found != null || !bold) {
            return found;
        }
        String fallbackFamily = FontAtlasBuilder.sanitize(fontName);
        return textFontVariants.get(new FontAtlasBuilder.FontVariantKey(fallbackFamily, fontSize, ascent));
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
