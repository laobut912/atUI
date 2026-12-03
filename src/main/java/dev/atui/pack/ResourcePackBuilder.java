package dev.atui.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import net.kyori.adventure.key.Key;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Compiles all loaded {@link UiPage} definitions into a ready-to-serve Minecraft 26.1–26.3
 * resource pack ZIP archive with multi-version {@code pack.mcmeta}, incremental PNG & font
 * atlas caching, multi-theme palettes, shared-PNG HUD vertical offset fonts, Vietnamese-capable
 * bitmap font atlases, cursor sprites, and transparent BossBar channel sprites.
 */
public final class ResourcePackBuilder {

    public static final Key UI_FONT_KEY = Key.key("atui", "ui");
    public static final char CURSOR_CHAR = '\uE100';

    /**
     * Minecraft's client {@code FontTexture} atlas page is hardcoded to 256x256 pixels.
     * Any single bitmap glyph larger than 254x254 fails to pack and renders as a missing-glyph
     * tofu box. Graphics exceeding 240px on either axis are automatically sliced into seamless
     * HiDPI tiles while preserving full 2x crispness.
     */
    public static final int MAX_GLYPH_TEXTURE_PX = 240;

    private static final int MAX_GRAPHIC_CACHE = 2048;
    private static final int MAX_FONT_CACHE = 64;

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    private record BakedTile(byte[] pngBytes, int offsetX, int offsetY, int displayHeight, int advance) {}
    private record CachedGraphic(List<BakedTile> tiles, int advance) {
        byte[] pngBytes() {
            return tiles.get(0).pngBytes();
        }
    }
    private record CachedFontAtlas(FontAtlasBuilder.BakedFontAtlas atlas, byte[] pngBytes) {}
    private record MovableGraphicSpec(String textureRes, int height, int baseAscent, char codepoint) {}

    private final Logger logger;
    private final Path dataFolder;
    private final Map<String, CachedGraphic> graphicCache = new ConcurrentHashMap<>();
    private final Map<String, CachedFontAtlas> fontAtlasCache = new ConcurrentHashMap<>();

    private volatile int lastCacheHits;
    private volatile int lastCacheMisses;

    public ResourcePackBuilder(Logger logger, Path dataFolder) {
        this.logger = logger;
        this.dataFolder = dataFolder;
    }

    public int lastCacheHits() {
        return lastCacheHits;
    }

    public int lastCacheMisses() {
        return lastCacheMisses;
    }

    public void clearCache() {
        graphicCache.clear();
        fontAtlasCache.clear();
    }

    public BuiltPack build(AtUiConfig config, Collection<UiPage> pages) throws IOException {
        Path packDir = dataFolder.resolve("pack");
        Files.createDirectories(packDir);
        Path zipPath = packDir.resolve("atui-pack.zip");

        AssetBaker baker = new AssetBaker(logger, dataFolder.resolve("images"));
        ItemIconBaker itemBaker = new ItemIconBaker(logger, dataFolder.resolve("images"));
        FontAtlasBuilder fontBuilder = new FontAtlasBuilder(logger, dataFolder.resolve("fonts"));
        int[] cacheCounters = new int[2]; // [0]=hits, [1]=misses
        if (graphicCache.size() > MAX_GRAPHIC_CACHE) {
            graphicCache.clear();
        }
        if (fontAtlasCache.size() > MAX_FONT_CACHE) {
            fontAtlasCache.clear();
        }

        Map<String, byte[]> zipEntries = new LinkedHashMap<>();
        Map<String, BuiltPack.GlyphRef> graphicGlyphs = new HashMap<>();
        Map<String, BuiltPack.GifTimeline> gifTimelines = new HashMap<>();
        List<MovableGraphicSpec> movableSpecs = new ArrayList<>();
        JsonArray uiFontProviders = new JsonArray();
        boolean sharedPixelWritten = false;

        int anchorY = config.rendering().anchorYOffset();
        int cursorYStep = config.rendering().cursorYStep();
        int hudYStep = config.rendering().hudYStep();
        int hudYRange = config.rendering().hudYRange();
        int nextCodepoint = 0xE200;

        List<Integer> hudYOffsets = computeHudYOffsets(hudYStep, hudYRange);

        // 1. Multi-version pack.mcmeta covering Minecraft 26.1 (84) through 26.3 (97+)
        zipEntries.put("pack.mcmeta", toUtf8(buildPackMcmeta()));

        // 2. Hide dedicated BossBar channel sprite so UI renders cleanly without a bar graphic
        String colorName = config.rendering().bossBarColor().name().toLowerCase(Locale.ROOT);
        byte[] emptyBar = toPng(baker.bakeTransparentSprite(182, 5));
        zipEntries.put("assets/minecraft/textures/gui/sprites/boss_bar/" + colorName + "_background.png", emptyBar);
        zipEntries.put("assets/minecraft/textures/gui/sprites/boss_bar/" + colorName + "_progress.png", emptyBar);

        // 3. Binary space advance font + shared crisp 16-icon multi-color HiDPI sprite sheet (16 cells x 24px each)
        zipEntries.put("assets/atui/font/space.json", toUtf8(SpaceGlyphs.buildFontJson()));
        CachedGraphic iconSheet = resolveCachedGraphic("vector_icons_v1", VectorIconBaker::bakeIconSheet, 24, cacheCounters, false);
        zipEntries.put(VectorIconBaker.ICON_TEXTURE_ZIP, iconSheet.pngBytes());

        // 4. Collect needed font atlases & exact (font, size, ascent) variants
        Map<String, FontRequest> fontRequests = new LinkedHashMap<>();
        Set<FontAtlasBuilder.FontVariantKey> neededVariants = new HashSet<>();

        String defaultFont = config.rendering().defaultFont();
        registerTextVariant(fontRequests, neededVariants, defaultFont, 8, anchorY, 0);

        boolean hasScreenPage = false;
        int maxScreenHeight = config.rendering().canvasHeight();

        for (UiPage rawPage : pages) {
            UiPage page = rawPage.scaled(config.rendering().scaleFor(rawPage.mode()));
            boolean movableHud = page.mode() == PageMode.HUD && page.movable();
            List<String> extraThemes = page.themeNames().stream()
                    .filter(t -> !"default".equals(t))
                    .toList();

            if (page.mode() == PageMode.SCREEN) {
                hasScreenPage = true;
                maxScreenHeight = Math.max(maxScreenHeight, page.canvasHeight());
                if (page.dimBackground()) {
                    String lookup = backdropKey(page.id());
                    String texName = "atui:ui/backdrop_" + sanitize(page.id()) + ".png";
                    String texZip = "assets/atui/textures/ui/backdrop_" + sanitize(page.id()) + ".png";
                    CachedGraphic dimGraphic = resolveCachedGraphic(
                            "backdrop|" + page.canvasWidth() + "x" + page.canvasHeight(),
                            () -> baker.bakeDimBackdrop(page.canvasWidth(), page.canvasHeight()),
                            page.canvasHeight(),
                            cacheCounters
                    );
                    nextCodepoint = registerCachedGraphicGlyph(
                            zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                            lookup, texName, texZip, dimGraphic,
                            page.canvasHeight(), Math.min(page.canvasHeight(), anchorY),
                            nextCodepoint, false
                    );
                }
                if (page.maxScroll() > 0) {
                    int totalScrollPages = Math.min(8, page.maxScroll() + 1);
                    int pillH = 10;
                    int maxBottom = 0;
                    for (UiElement e : page.elements()) {
                        maxBottom = Math.max(maxBottom, e.y() + e.height());
                    }
                    int pillY = maxBottom > 0
                            ? Math.max(4, Math.min(page.canvasHeight() - 16, maxBottom + 4))
                            : Math.max(4, page.canvasHeight() - 18);
                    for (int sp = 0; sp < totalScrollPages; sp++) {
                        final int activeIdx = sp;
                        CachedGraphic pillGfx = resolveCachedGraphic(
                                "scroll_ind|" + activeIdx + "/" + totalScrollPages,
                                () -> baker.bakeScrollIndicator(activeIdx, totalScrollPages),
                                pillH,
                                cacheCounters
                        );
                        nextCodepoint = registerCachedGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                scrollIndicatorKey(page.id(), sp),
                                "atui:ui/" + sanitize(page.id()) + "_scroll_" + sp + ".png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_scroll_" + sp + ".png",
                                pillGfx, pillH, Math.min(pillH, anchorY - pillY), nextCodepoint, false
                        );
                    }
                }
            }

            for (UiElement elem : page.elements()) {
                boolean hasColorBindings = page.colorBindings().containsKey(elem.id());

                switch (elem) {
                    case UiElement.PanelElement panel -> {
                        int ascent = Math.min(panel.height(), anchorY - panel.y());
                        CachedGraphic panelGfx = resolveCachedGraphic(panelCacheKey(panel), () -> baker.bakePanel(panel), panel.height(), cacheCounters);
                        nextCodepoint = registerCachedGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                elementKey(page.id(), panel.id()),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(panel.id()) + ".png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(panel.id()) + ".png",
                                panelGfx, panel.height(), ascent, nextCodepoint, movableHud
                        );
                        if (hasColorBindings) {
                            for (String theme : extraThemes) {
                                UiElement.PanelElement themed = (UiElement.PanelElement) page.resolveElementForTheme(panel, theme);
                                CachedGraphic themedGfx = resolveCachedGraphic(panelCacheKey(themed), () -> baker.bakePanel(themed), themed.height(), cacheCounters);
                                nextCodepoint = registerCachedGraphicGlyph(
                                        zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                        themedElementKey(page.id(), theme, panel.id()),
                                        "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(panel.id()) + ".png",
                                        "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(panel.id()) + ".png",
                                        themedGfx, themed.height(), ascent, nextCodepoint, movableHud
                                );
                            }
                        }
                    }
                    case UiElement.ImageElement imgElem -> {
                        int ascent = Math.min(imgElem.height(), anchorY - imgElem.y());
                        CachedGraphic imgGfx = resolveCachedGraphic(
                                imageCacheKey(dataFolder.resolve("images"), imgElem),
                                () -> baker.bakeImage(imgElem),
                                imgElem.height(),
                                cacheCounters
                        );
                        nextCodepoint = registerCachedGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                elementKey(page.id(), imgElem.id()),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(imgElem.id()) + ".png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(imgElem.id()) + ".png",
                                imgGfx, imgElem.height(), ascent, nextCodepoint, movableHud
                        );
                    }
                    case UiElement.GifElement gifElem -> {
                        Path gifFile = resolveSafeImagePath(dataFolder.resolve("images"), gifElem.source());
                        List<GifDecoder.DecodedFrame> frames = GifDecoder.decode(
                                gifFile, gifElem.width(), gifElem.height(),
                                gifElem.cornerRadius(), gifElem.maxFrames(), gifElem.speed(), logger
                        );
                        int ascent = Math.min(gifElem.height(), anchorY - gifElem.y());
                        int[] cumEnd = new int[frames.size()];
                        int totalMs = 0;
                        for (int fi = 0; fi < frames.size(); fi++) {
                            GifDecoder.DecodedFrame f = frames.get(fi);
                            totalMs += f.delayMs();
                            cumEnd[fi] = totalMs;
                            nextCodepoint = registerGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    gifFrameKey(page.id(), gifElem.id(), fi),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(gifElem.id()) + "_f" + fi + ".png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(gifElem.id()) + "_f" + fi + ".png",
                                    f.image(), gifElem.height(), ascent, nextCodepoint, movableHud
                            );
                        }
                        gifTimelines.put(
                                elementKey(page.id(), gifElem.id()),
                                new BuiltPack.GifTimeline(frames.size(), cumEnd, Math.max(1, totalMs))
                        );
                    }
                    case UiElement.PlayerHeadElement head -> {
                        if (!sharedPixelWritten) {
                            zipEntries.put("assets/atui/textures/ui/pixel.png", toPng(bakeSolidWhitePixel()));
                            sharedPixelWritten = true;
                        }
                        int cell = Math.max(1, head.size() / 8);
                        for (int row = 0; row < 8; row++) {
                            int rowY = head.y() + (row * cell);
                            int rowAscent = anchorY - rowY;
                            nextCodepoint = registerSharedTextureGlyph(
                                    uiFontProviders, graphicGlyphs, movableSpecs,
                                    headRowKey(page.id(), head.id(), row),
                                    "atui:ui/pixel.png",
                                    cell, rowAscent, cell + 1, nextCodepoint, movableHud
                            );
                        }
                    }
                    case UiElement.MinimapElement mm -> {
                        if (!sharedPixelWritten) {
                            zipEntries.put("assets/atui/textures/ui/pixel.png", toPng(bakeSolidWhitePixel()));
                            sharedPixelWritten = true;
                        }
                        int grid = mm.gridSize();
                        int cell = Math.max(2, mm.size() / grid);
                        for (int row = 0; row < grid; row++) {
                            int rowY = mm.y() + (row * cell);
                            int rowAscent = anchorY - rowY;
                            nextCodepoint = registerSharedTextureGlyph(
                                    uiFontProviders, graphicGlyphs, movableSpecs,
                                    minimapRowKey(page.id(), mm.id(), row),
                                    "atui:ui/pixel.png",
                                    cell, rowAscent, cell + 1, nextCodepoint, movableHud
                            );
                        }
                    }
                    case UiElement.ItemIconElement item -> {
                        int ascent = Math.min(item.size(), anchorY - item.y());
                        if (item.hasLiveSlot()) {
                            String poolId = "livepool_" + item.size() + "_" + ascent + "_" + (item.slotFrame() ? "1" : "0") + "_" + (movableHud ? "m" : "s");
                            for (String catKey : ItemIconBaker.LIVE_CATALOG_KEYS) {
                                String basePoolKey = poolId + "::" + catKey;
                                if (!graphicGlyphs.containsKey(basePoolKey)) {
                                    CachedGraphic baseGfx = resolveCachedGraphic(
                                            "live_item|" + item.size() + "|" + item.slotFrame() + "|" + catKey + "|-1",
                                            () -> itemBaker.bakeCatalogIcon(item.size(), item.slotFrame(), catKey, null, false, -1),
                                            item.size(),
                                            cacheCounters
                                    );
                                    String pngBase = "live_s" + item.size() + "_f" + (item.slotFrame() ? "1" : "0") + "_" + catKey + ".png";
                                    nextCodepoint = registerCachedGraphicGlyph(
                                            zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                            basePoolKey,
                                            "atui:ui/" + pngBase,
                                            "assets/atui/textures/ui/" + pngBase,
                                            baseGfx, item.size(), ascent, nextCodepoint, movableHud
                                    );
                                    if (!ItemIconBaker.isEmptySlotKey(catKey)) {
                                        for (int gf = 0; gf < ItemIconBaker.GLINT_FRAMES; gf++) {
                                            final int frameIdx = gf;
                                            CachedGraphic glintGfx = resolveCachedGraphic(
                                                    "live_item|" + item.size() + "|" + item.slotFrame() + "|" + catKey + "|" + frameIdx,
                                                    () -> itemBaker.bakeCatalogIcon(item.size(), item.slotFrame(), catKey, null, true, frameIdx),
                                                    item.size(),
                                                    cacheCounters
                                            );
                                            String pngGlint = "live_s" + item.size() + "_f" + (item.slotFrame() ? "1" : "0") + "_" + catKey + "_g" + frameIdx + ".png";
                                            nextCodepoint = registerCachedGraphicGlyph(
                                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                                    basePoolKey + "::g" + frameIdx,
                                                    "atui:ui/" + pngGlint,
                                                    "assets/atui/textures/ui/" + pngGlint,
                                                    glintGfx, item.size(), ascent, nextCodepoint, movableHud
                                            );
                                        }
                                    }
                                }
                                // Zero-cost alias from (pageId, elementId, catKey) to shared pool glyph
                                graphicGlyphs.put(liveSlotKey(page.id(), item.id(), catKey, -1), graphicGlyphs.get(basePoolKey));
                                if (!ItemIconBaker.isEmptySlotKey(catKey)) {
                                    for (int gf = 0; gf < ItemIconBaker.GLINT_FRAMES; gf++) {
                                        graphicGlyphs.put(
                                                liveSlotKey(page.id(), item.id(), catKey, gf),
                                                graphicGlyphs.get(basePoolKey + "::g" + gf)
                                        );
                                    }
                                }
                            }
                        } else if (item.glint()) {
                            for (int gf = 0; gf < ItemIconBaker.GLINT_FRAMES; gf++) {
                                final int frameIdx = gf;
                                CachedGraphic itemGfx = resolveCachedGraphic(
                                        itemCacheKey(dataFolder.resolve("images"), item, frameIdx),
                                        () -> itemBaker.bakeItemIcon(item, frameIdx),
                                        item.size(),
                                        cacheCounters
                                );
                                nextCodepoint = registerCachedGraphicGlyph(
                                        zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                        itemGlintKey(page.id(), item.id(), frameIdx),
                                        "atui:ui/" + sanitize(page.id()) + "_" + sanitize(item.id()) + "_g" + frameIdx + ".png",
                                        "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(item.id()) + "_g" + frameIdx + ".png",
                                        itemGfx, item.size(), ascent, nextCodepoint, movableHud
                                );
                            }
                        } else {
                            CachedGraphic itemGfx = resolveCachedGraphic(
                                    itemCacheKey(dataFolder.resolve("images"), item, -1),
                                    () -> itemBaker.bakeItemIcon(item, -1),
                                    item.size(),
                                    cacheCounters
                            );
                            nextCodepoint = registerCachedGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    elementKey(page.id(), item.id()),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(item.id()) + ".png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(item.id()) + ".png",
                                    itemGfx, item.size(), ascent, nextCodepoint, movableHud
                            );
                        }
                    }
                    case UiElement.RadialGaugeElement rg -> {
                        int ascent = Math.min(rg.size(), anchorY - rg.y());
                        for (int step = 0; step <= rg.steps(); step++) {
                            final int st = step;
                            CachedGraphic rgGfx = resolveCachedGraphic(
                                    radialGaugeCacheKey(rg, st),
                                    () -> baker.bakeRadialGaugeStep(rg, st, rg.steps()),
                                    rg.size(),
                                    cacheCounters
                            );
                            nextCodepoint = registerCachedGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    radialGaugeKey(page.id(), rg.id(), step),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(rg.id()) + "_rg" + step + ".png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(rg.id()) + "_rg" + step + ".png",
                                    rgGfx, rg.size(), ascent, nextCodepoint, movableHud
                            );
                        }
                        if (hasColorBindings) {
                            for (String theme : extraThemes) {
                                UiElement.RadialGaugeElement themed = (UiElement.RadialGaugeElement) page.resolveElementForTheme(rg, theme);
                                for (int step = 0; step <= themed.steps(); step++) {
                                    final int st = step;
                                    CachedGraphic rgGfx = resolveCachedGraphic(
                                            radialGaugeCacheKey(themed, st),
                                            () -> baker.bakeRadialGaugeStep(themed, st, themed.steps()),
                                            themed.size(),
                                            cacheCounters
                                    );
                                    nextCodepoint = registerCachedGraphicGlyph(
                                            zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                            themedRadialGaugeKey(page.id(), theme, rg.id(), step),
                                            "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(rg.id()) + "_rg" + step + ".png",
                                            "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(rg.id()) + "_rg" + step + ".png",
                                            rgGfx, themed.size(), ascent, nextCodepoint, movableHud
                                    );
                                }
                            }
                        }
                    }
                    case UiElement.ProgressBarElement bar -> {
                        int ascent = Math.min(bar.height(), anchorY - bar.y());
                        if (bar.trailing()) {
                            CachedGraphic trackGfx = resolveCachedGraphic(
                                    progressTrackCacheKey(bar),
                                    () -> baker.bakeProgressTrack(bar),
                                    bar.height(),
                                    cacheCounters
                            );
                            nextCodepoint = registerCachedGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    progressTrackKey(page.id(), bar.id()),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_track.png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_track.png",
                                    trackGfx, bar.height(), ascent, nextCodepoint, movableHud
                            );
                            for (int step = 1; step <= bar.steps(); step++) {
                                final int st = step;
                                CachedGraphic trailGfx = resolveCachedGraphic(
                                        progressTrailCacheKey(bar, st),
                                        () -> baker.bakeProgressTrailStep(bar, st, bar.steps()),
                                        bar.height(),
                                        cacheCounters
                                );
                                nextCodepoint = registerCachedGraphicGlyph(
                                        zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                        progressTrailKey(page.id(), bar.id(), step),
                                        "atui:ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_tr" + step + ".png",
                                        "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_tr" + step + ".png",
                                        trailGfx, bar.height(), ascent, nextCodepoint, movableHud
                                );
                            }
                            for (int step = 0; step <= bar.steps(); step++) {
                                final int st = step;
                                CachedGraphic fillGfx = resolveCachedGraphic(
                                        progressCacheKey(bar, st),
                                        () -> baker.bakeProgressFillStep(bar, st, bar.steps()),
                                        bar.height(),
                                        cacheCounters
                                );
                                nextCodepoint = registerCachedGraphicGlyph(
                                        zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                        progressKey(page.id(), bar.id(), step),
                                        "atui:ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                        "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                        fillGfx, bar.height(), ascent, nextCodepoint, movableHud
                                );
                            }
                            if (hasColorBindings) {
                                for (String theme : extraThemes) {
                                    UiElement.ProgressBarElement themed = (UiElement.ProgressBarElement) page.resolveElementForTheme(bar, theme);
                                    CachedGraphic themedTrack = resolveCachedGraphic(
                                            progressTrackCacheKey(themed),
                                            () -> baker.bakeProgressTrack(themed),
                                            themed.height(),
                                            cacheCounters
                                    );
                                    nextCodepoint = registerCachedGraphicGlyph(
                                            zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                            themedProgressTrackKey(page.id(), theme, bar.id()),
                                            "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_track.png",
                                            "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_track.png",
                                            themedTrack, themed.height(), ascent, nextCodepoint, movableHud
                                    );
                                    for (int step = 0; step <= themed.steps(); step++) {
                                        final int st = step;
                                        CachedGraphic themedBarGfx = resolveCachedGraphic(
                                                progressCacheKey(themed, st),
                                                () -> baker.bakeProgressFillStep(themed, st, themed.steps()),
                                                themed.height(),
                                                cacheCounters
                                        );
                                        nextCodepoint = registerCachedGraphicGlyph(
                                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                                themedProgressKey(page.id(), theme, bar.id(), step),
                                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                                themedBarGfx, themed.height(), ascent, nextCodepoint, movableHud
                                        );
                                    }
                                }
                            }
                        } else {
                            for (int step = 0; step <= bar.steps(); step++) {
                                final int st = step;
                                CachedGraphic barGfx = resolveCachedGraphic(
                                        progressCacheKey(bar, st),
                                        () -> baker.bakeProgressBarStep(bar, st, bar.steps()),
                                        bar.height(),
                                        cacheCounters
                                );
                                nextCodepoint = registerCachedGraphicGlyph(
                                        zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                        progressKey(page.id(), bar.id(), step),
                                        "atui:ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                        "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                        barGfx, bar.height(), ascent, nextCodepoint, movableHud
                                );
                            }
                            if (hasColorBindings) {
                                for (String theme : extraThemes) {
                                    UiElement.ProgressBarElement themed = (UiElement.ProgressBarElement) page.resolveElementForTheme(bar, theme);
                                    for (int step = 0; step <= themed.steps(); step++) {
                                        final int st = step;
                                        CachedGraphic themedBarGfx = resolveCachedGraphic(
                                                progressCacheKey(themed, st),
                                                () -> baker.bakeProgressBarStep(themed, st, themed.steps()),
                                                themed.height(),
                                                cacheCounters
                                        );
                                        nextCodepoint = registerCachedGraphicGlyph(
                                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                                themedProgressKey(page.id(), theme, bar.id(), step),
                                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                                themedBarGfx, themed.height(), ascent, nextCodepoint, movableHud
                                        );
                                    }
                                }
                            }
                        }
                    }
                    case UiElement.ButtonElement btn -> {
                        int ascent = Math.min(btn.height(), anchorY - btn.y());
                        CachedGraphic normalGfx = resolveCachedGraphic(
                                buttonCacheKey(btn, false, -1),
                                () -> baker.bakeButton(btn, false, -1, AssetBaker.SHIMMER_FRAMES),
                                btn.height(),
                                cacheCounters
                        );
                        nextCodepoint = registerCachedGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                buttonKey(page.id(), btn.id(), false),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_normal.png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_normal.png",
                                normalGfx, btn.height(), ascent, nextCodepoint, false
                        );
                        // Bake 6 smooth diagonal Liquid Glass hover shimmer frames
                        for (int sf = 0; sf < AssetBaker.SHIMMER_FRAMES; sf++) {
                            final int frameIdx = sf;
                            CachedGraphic shimmerGfx = resolveCachedGraphic(
                                    buttonCacheKey(btn, true, frameIdx),
                                    () -> baker.bakeButton(btn, true, frameIdx, AssetBaker.SHIMMER_FRAMES),
                                    btn.height(),
                                    cacheCounters
                            );
                            nextCodepoint = registerCachedGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    buttonHoverShimmerKey(page.id(), btn.id(), frameIdx),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_hover_s" + frameIdx + ".png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_hover_s" + frameIdx + ".png",
                                    shimmerGfx, btn.height(), ascent, nextCodepoint, false
                            );
                        }
                        // Alias static hover key to mid-sweep shimmer frame for backwards compatibility
                        BuiltPack.GlyphRef midHover = graphicGlyphs.get(buttonHoverShimmerKey(page.id(), btn.id(), 2));
                        if (midHover != null) {
                            graphicGlyphs.put(buttonKey(page.id(), btn.id(), true), midHover);
                        }
                        // Bake tactile click-ripple pulse frame
                        CachedGraphic clickGfx = resolveCachedGraphic(
                                buttonCacheKey(btn, true, 99),
                                () -> baker.bakeButtonClick(btn),
                                btn.height(),
                                cacheCounters
                        );
                        nextCodepoint = registerCachedGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                buttonClickKey(page.id(), btn.id()),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_click.png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_click.png",
                                clickGfx, btn.height(), ascent, nextCodepoint, false
                        );

                        int labelY = btn.y() + Math.max(0, (btn.height() - btn.fontSize()) / 2);
                        registerTextVariant(fontRequests, neededVariants, btn.font(), btn.fontSize(), anchorY, labelY, false);
                        registerTextVariant(fontRequests, neededVariants, btn.font(), btn.fontSize(), anchorY, labelY, true);

                        if (btn.tooltip() != null && !btn.tooltip().isBlank()) {
                            int pillH = 14;
                            int pillY = Math.max(2, btn.y() - (pillH + 3));
                            String plainTip = dev.atui.render.RichTextParser.toPlainDisplay(btn.tooltip());
                            int pillW = Math.min(240, Math.max(Math.min(btn.width(), 88), Math.max(52, plainTip.length() * 4 + 22)));
                            CachedGraphic tipPill = resolveCachedGraphic(
                                    "tooltip_pill|" + pillW + "x" + pillH,
                                    () -> baker.bakeTooltipPill(pillW, pillH),
                                    pillH,
                                    cacheCounters
                            );
                            nextCodepoint = registerCachedGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    tooltipKey(page.id(), btn.id()),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_tip.png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_tip.png",
                                    tipPill, pillH, Math.min(pillH, anchorY - pillY), nextCodepoint, false
                            );
                            registerTextVariant(fontRequests, neededVariants, defaultFont, 7, anchorY, pillY + 3, false);
                        }
                    }
                    case UiElement.TextElement text -> {
                        boolean needsBold = text.bold() || (text.text() != null
                                && (text.text().contains("<bold>") || text.text().contains("<b>")));
                        registerTextVariant(fontRequests, neededVariants, text.font(), text.fontSize(), anchorY, text.y(), text.bold());
                        if (needsBold && !text.bold()) {
                            registerTextVariant(fontRequests, neededVariants, text.font(), text.fontSize(), anchorY, text.y(), true);
                        }
                        if (movableHud) {
                            for (int dy : hudYOffsets) {
                                registerTextVariant(fontRequests, neededVariants, text.font(), text.fontSize(), anchorY, text.y() + dy, text.bold());
                                if (needsBold && !text.bold()) {
                                    registerTextVariant(fontRequests, neededVariants, text.font(), text.fontSize(), anchorY, text.y() + dy, true);
                                }
                            }
                        }
                    }
                }
            }
        }

        // Write master graphic font JSON (assets/atui/font/ui.json)
        JsonObject uiFontRoot = new JsonObject();
        uiFontRoot.add("providers", uiFontProviders);
        zipEntries.put("assets/atui/font/ui.json", toUtf8(uiFontRoot));

        // 4b. Emit lightweight vertical-offset graphic font JSONs sharing the EXACT same PNGs
        Map<Integer, Key> hudOffsetUiFonts = new LinkedHashMap<>();
        if (!movableSpecs.isEmpty() && !hudYOffsets.isEmpty()) {
            for (int dy : hudYOffsets) {
                JsonArray shiftedProviders = new JsonArray();
                for (MovableGraphicSpec spec : movableSpecs) {
                    JsonArray chars = new JsonArray();
                    chars.add(String.valueOf(spec.codepoint()));
                    JsonObject provider = new JsonObject();
                    provider.addProperty("type", "bitmap");
                    provider.addProperty("file", spec.textureRes());
                    provider.addProperty("height", spec.height());
                    provider.addProperty("ascent", Math.min(spec.height(), spec.baseAscent() - dy));
                    provider.add("chars", chars);
                    shiftedProviders.add(provider);
                }
                JsonObject shiftedRoot = new JsonObject();
                shiftedRoot.add("providers", shiftedProviders);

                String tag = dy >= 0 ? "p" + dy : "n" + Math.abs(dy);
                String fontName = "ui_dy_" + tag;
                zipEntries.put("assets/atui/font/" + fontName + ".json", toUtf8(shiftedRoot));
                hudOffsetUiFonts.put(dy, Key.key("atui", fontName));
            }
        }

        // 5. Bake (or reuse cached) shared bitmap font atlases & lightweight ascent JSON variants
        Map<String, FontAtlasBuilder.BakedFontAtlas> bakedAtlases = new HashMap<>();
        Path fontsDir = dataFolder.resolve("fonts");
        for (FontRequest req : fontRequests.values()) {
            String fontCacheKey = fontCacheKey(fontsDir, req);
            CachedFontAtlas cached = fontAtlasCache.get(fontCacheKey);
            if (cached != null) {
                cacheCounters[0]++;
            } else {
                cacheCounters[1]++;
                FontAtlasBuilder.BakedFontAtlas atlas = fontBuilder.buildAtlas(req.originalName(), req.fontSize(), req.bold());
                cached = new CachedFontAtlas(atlas, toPng(atlas.atlasImage()));
                fontAtlasCache.put(fontCacheKey, cached);
            }
            String key = cached.atlas().familyKey() + "_" + cached.atlas().fontSize();
            bakedAtlases.put(key, cached.atlas());
            zipEntries.put(cached.atlas().textureFileInZip(), cached.pngBytes());
        }

        Map<FontAtlasBuilder.FontVariantKey, Key> variantFonts = new HashMap<>();
        for (FontAtlasBuilder.FontVariantKey variant : neededVariants) {
            FontAtlasBuilder.BakedFontAtlas atlas = bakedAtlases.get(variant.familyKey() + "_" + variant.fontSize());
            if (atlas != null) {
                zipEntries.put(variant.zipEntryPath(), toUtf8(atlas.buildVariantJson(variant.ascent())));
                variantFonts.put(variant, variant.adventureFontKey());
            }
        }

        // 6. Bake smooth multi-Y HiDPI cursor sprites (normal + hover) sharing 2 crisp 28x28 PNGs at height=14
        Map<Integer, Key> cursorNormalFonts = new LinkedHashMap<>();
        Map<Integer, Key> cursorHoverFonts = new LinkedHashMap<>();
        int cursorAdvance = 15;

        if (hasScreenPage) {
            int h = 11;
            CachedGraphic normalCursor = resolveCachedGraphic("cursor_hi|false", () -> baker.bakeCursor(false), h, cacheCounters);
            CachedGraphic hoverCursor = resolveCachedGraphic("cursor_hi|true", () -> baker.bakeCursor(true), h, cacheCounters);
            cursorAdvance = normalCursor.advance();

            zipEntries.put("assets/atui/textures/ui/cursor_normal.png", normalCursor.pngBytes());
            zipEntries.put("assets/atui/textures/ui/cursor_hover.png", hoverCursor.pngBytes());

            for (int cy = 0; cy <= maxScreenHeight; cy += cursorYStep) {
                int ascent = Math.min(h, anchorY - cy);

                Key normalKey = Key.key("atui", "cur_n_" + cy);
                zipEntries.put(
                        "assets/atui/font/cur_n_" + cy + ".json",
                        toUtf8(buildSingleGlyphFont("atui:ui/cursor_normal.png", h, ascent, CURSOR_CHAR))
                );
                cursorNormalFonts.put(cy, normalKey);

                Key hoverKey = Key.key("atui", "cur_h_" + cy);
                zipEntries.put(
                        "assets/atui/font/cur_h_" + cy + ".json",
                        toUtf8(buildSingleGlyphFont("atui:ui/cursor_hover.png", h, ascent, CURSOR_CHAR))
                );
                cursorHoverFonts.put(cy, hoverKey);
            }
        }

        // 7. Merge external packs (Nexo, ItemsAdder, Oraxen, CraftEngine, merge-packs/*.zip) if enabled
        PackMerger.MergeReport mergeReport = PackMerger.MergeReport.EMPTY;
        Map<String, byte[]> finalEntries = zipEntries;
        if (config.packMerge().enabled()) {
            List<ExternalPackDetector.DetectedPack> detected = ExternalPackDetector.detectAll(dataFolder, config.packMerge());
            PackMerger.MergeResult merged = PackMerger.merge(zipEntries, detected, logger);
            finalEntries = merged.entries();
            mergeReport = merged.report();
        }

        // 8. Pack all entries deterministically into ZIP
        byte[] zipBytes = writeZipBytes(finalEntries);
        Files.write(zipPath, zipBytes);

        String sha1 = sha1Hex(zipBytes);
        UUID packUuid = UUID.nameUUIDFromBytes(("atui-pack-" + sha1).getBytes(StandardCharsets.UTF_8));

        this.lastCacheHits = cacheCounters[0];
        this.lastCacheMisses = cacheCounters[1];

        if (config.debug().logPackStats()) {
            String mergeNote = mergeReport.mergedSources().isEmpty()
                    ? ""
                    : ", mergedPacks=" + mergeReport.mergedSources().size()
                    + " (+" + mergeReport.importedEntries() + " files, " + mergeReport.mergedJsonFiles() + " JSONs merged)";
            int totalCached = cacheCounters[0] + cacheCounters[1];
            String cacheNote = totalCached > 0 ? ", cache=" + cacheCounters[0] + "/" + totalCached + " hits" : "";
            logger.info("Built atUI resource pack (" + (zipBytes.length / 1024) + " KB, "
                    + graphicGlyphs.size() + " graphic glyphs, "
                    + hudOffsetUiFonts.size() + " HUD Y-offset layers, "
                    + bakedAtlases.size() + " font atlases, "
                    + variantFonts.size() + " text rows" + mergeNote + cacheNote + ", sha1=" + sha1.substring(0, 10) + ")");
        }

        return new BuiltPack(
                zipPath,
                zipBytes,
                sha1,
                packUuid,
                Map.copyOf(graphicGlyphs),
                Map.copyOf(gifTimelines),
                Map.copyOf(hudOffsetUiFonts),
                Map.copyOf(bakedAtlases),
                Map.copyOf(variantFonts),
                Map.copyOf(cursorNormalFonts),
                Map.copyOf(cursorHoverFonts),
                cursorAdvance,
                cursorYStep,
                hudYStep,
                hudYRange,
                anchorY,
                mergeReport
        );
    }

    private record FontRequest(String originalName, String familyKey, int fontSize, boolean bold) {}

    private static List<Integer> computeHudYOffsets(int step, int range) {
        if (step <= 0 || range <= 0) {
            return List.of();
        }
        List<Integer> offsets = new ArrayList<>();
        for (int dy = -range; dy <= range; dy += step) {
            if (dy != 0) {
                offsets.add(dy);
            }
        }
        return offsets;
    }

    private static void registerTextVariant(
            Map<String, FontRequest> requests,
            Set<FontAtlasBuilder.FontVariantKey> variants,
            String fontName,
            int fontSize,
            int anchorY,
            int y
    ) {
        registerTextVariant(requests, variants, fontName, fontSize, anchorY, y, false);
    }

    private static void registerTextVariant(
            Map<String, FontRequest> requests,
            Set<FontAtlasBuilder.FontVariantKey> variants,
            String fontName,
            int fontSize,
            int anchorY,
            int y,
            boolean bold
    ) {
        String family = FontAtlasBuilder.familyKey(fontName, bold);
        requests.putIfAbsent(family + "_" + fontSize, new FontRequest(fontName, family, fontSize, bold));
        int ascent = Math.min(fontSize, anchorY - y);
        variants.add(new FontAtlasBuilder.FontVariantKey(family, fontSize, ascent));
    }

    private CachedGraphic resolveCachedGraphic(
            String key, Supplier<BufferedImage> bakerFn, int displayHeight, int[] counters
    ) throws IOException {
        return resolveCachedGraphic(key, bakerFn, displayHeight, counters, true);
    }

    private CachedGraphic resolveCachedGraphic(
            String key, Supplier<BufferedImage> bakerFn, int displayHeight, int[] counters, boolean allowTileSlicing
    ) throws IOException {
        CachedGraphic cached = graphicCache.get(key);
        if (cached != null) {
            counters[0]++;
            return cached;
        }
        counters[1]++;
        BufferedImage img = bakerFn.get();
        CachedGraphic created = allowTileSlicing
                ? bakeSlicedGraphic(img, displayHeight)
                : new CachedGraphic(
                        List.of(new BakedTile(toPng(img), 0, 0, displayHeight, AssetBaker.computeAdvance(img, displayHeight))),
                        AssetBaker.computeAdvance(img, displayHeight)
                );
        graphicCache.put(key, created);
        return created;
    }

    private static CachedGraphic bakeSlicedGraphic(BufferedImage img, int displayHeight) throws IOException {
        int imgW = img.getWidth();
        int imgH = img.getHeight();
        int totalAdvance = AssetBaker.computeAdvance(img, displayHeight);
        if (imgW <= MAX_GLYPH_TEXTURE_PX && imgH <= MAX_GLYPH_TEXTURE_PX) {
            return new CachedGraphic(
                    List.of(new BakedTile(toPng(img), 0, 0, displayHeight, totalAdvance)),
                    totalAdvance
            );
        }

        double scale = (double) imgH / Math.max(1, displayHeight);
        int maxLogicalH = Math.max(1, (int) Math.floor(MAX_GLYPH_TEXTURE_PX / scale));
        int maxLogicalW = Math.max(1, (int) Math.floor(MAX_GLYPH_TEXTURE_PX / scale));
        int totalLogicalW = Math.max(1, (int) Math.round(imgW / scale));

        List<BakedTile> tiles = new ArrayList<>();
        for (int logicalY = 0; logicalY < displayHeight; logicalY += maxLogicalH) {
            int tileDisplayH = Math.min(maxLogicalH, displayHeight - logicalY);
            int py0 = (int) Math.round(logicalY * scale);
            int py1 = (logicalY + tileDisplayH >= displayHeight)
                    ? imgH
                    : Math.min(imgH, (int) Math.round((logicalY + tileDisplayH) * scale));
            int tilePxH = Math.max(1, py1 - py0);

            for (int logicalX = 0; logicalX < totalLogicalW; logicalX += maxLogicalW) {
                int tileLogicalW = Math.min(maxLogicalW, totalLogicalW - logicalX);
                int px0 = (int) Math.round(logicalX * scale);
                int px1 = (logicalX + tileLogicalW >= totalLogicalW)
                        ? imgW
                        : Math.min(imgW, (int) Math.round((logicalX + tileLogicalW) * scale));
                int tilePxW = Math.max(1, px1 - px0);

                BufferedImage tileImg = new BufferedImage(tilePxW, tilePxH, BufferedImage.TYPE_INT_ARGB);
                boolean hasAnyPixel = false;
                for (int y = 0; y < tilePxH; y++) {
                    for (int x = 0; x < tilePxW; x++) {
                        int argb = img.getRGB(px0 + x, py0 + y);
                        tileImg.setRGB(x, y, argb);
                        if (((argb >>> 24) & 0xFF) != 0) {
                            hasAnyPixel = true;
                        }
                    }
                }
                if (!hasAnyPixel) {
                    continue;
                }
                AssetBaker.ensureRightEdgeAnchor(tileImg);
                int tileAdvance = AssetBaker.computeAdvance(tileImg, tileDisplayH);
                tiles.add(new BakedTile(toPng(tileImg), logicalX, logicalY, tileDisplayH, tileAdvance));
            }
        }

        if (tiles.isEmpty()) {
            BufferedImage tiny = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            tiny.setRGB(0, 0, 0x01000000);
            tiles.add(new BakedTile(toPng(tiny), 0, 0, Math.min(1, displayHeight), 2));
        }
        return new CachedGraphic(List.copyOf(tiles), totalAdvance);
    }

    private static String panelCacheKey(UiElement.PanelElement p) {
        return "panel|" + p.width() + "x" + p.height() + "|" + colorKey(p.fillColor()) + "|"
                + colorKey(p.gradientEndColor()) + "|" + colorKey(p.borderColor()) + "|"
                + p.borderWidth() + "|" + p.cornerRadius() + "|" + p.shadow() + "|" + p.style();
    }

    private static String imageCacheKey(Path imagesDir, UiElement.ImageElement img) {
        Path file = resolveSafeImagePath(imagesDir, img.source());
        return "image|" + img.source() + "|" + img.width() + "x" + img.height() + "|"
                + img.cornerRadius() + "|" + img.slice() + "|" + fileStamp(file);
    }

    private static String progressTrackCacheKey(UiElement.ProgressBarElement b) {
        return "bartrack|" + b.width() + "x" + b.height() + "|" + colorKey(b.backgroundColor())
                + "|" + colorKey(b.borderColor()) + "|" + b.cornerRadius();
    }

    private static String progressTrailCacheKey(UiElement.ProgressBarElement b, int step) {
        return "bartrail|" + b.width() + "x" + b.height() + "|" + step + "/" + b.steps() + "|" + b.cornerRadius();
    }

    private static String progressCacheKey(UiElement.ProgressBarElement b, int step) {
        return "bar|" + b.trailing() + "|" + b.width() + "x" + b.height() + "|" + step + "/" + b.steps() + "|" + b.segments() + "|"
                + colorKey(b.backgroundColor()) + "|" + colorKey(b.fillColor()) + "|"
                + colorKey(b.fillEndColor()) + "|" + colorKey(b.borderColor()) + "|" + b.cornerRadius();
    }

    private static String buttonCacheKey(UiElement.ButtonElement btn, boolean hovered, int shimmerFrame) {
        return "btn|" + hovered + "|" + shimmerFrame + "|" + btn.width() + "x" + btn.height() + "|"
                + colorKey(hovered ? btn.hoverFillColor() : btn.fillColor()) + "|"
                + colorKey(hovered ? btn.hoverBorderColor() : btn.borderColor()) + "|"
                + btn.borderWidth() + "|" + btn.cornerRadius();
    }

    private static String itemCacheKey(Path imagesDir, UiElement.ItemIconElement item, int glintFrame) {
        String customStamp = item.customTexture() != null && !item.customTexture().isBlank()
                ? fileStamp(resolveSafeImagePath(imagesDir, item.customTexture()))
                : fileStamp(resolveSafeImagePath(imagesDir, "items/" + item.material() + ".png"));
        return "item|" + item.material() + "|" + item.size() + "|" + item.slotFrame() + "|"
                + item.glint() + "|" + glintFrame + "|" + item.customTexture() + "|" + customStamp;
    }

    private static String radialGaugeCacheKey(UiElement.RadialGaugeElement rg, int step) {
        return "rg|" + rg.size() + "|" + step + "/" + rg.steps() + "|" + rg.thickness() + "|" + rg.glassCenter()
                + "|" + colorKey(rg.trackColor()) + "|" + colorKey(rg.fillColor()) + "|" + colorKey(rg.fillEndColor());
    }

    private static String fontCacheKey(Path fontsDir, FontRequest req) {
        StringBuilder sig = new StringBuilder();
        sig.append("font|").append(req.familyKey()).append("|").append(req.fontSize()).append("|").append(req.bold());
        String[] candidates = {
                req.originalName(),
                req.originalName() + ".ttf",
                req.originalName() + ".otf",
                req.familyKey() + ".ttf",
                req.familyKey() + ".otf"
        };
        for (String c : candidates) {
            Path p = resolveSafeImagePath(fontsDir, c);
            if (p != null && Files.isRegularFile(p)) {
                sig.append("|").append(fileStamp(p));
                break;
            }
        }
        return sig.toString();
    }

    private static String colorKey(dev.atui.model.UiColor c) {
        return c == null ? "-" : c.toHex();
    }

    private static String fileStamp(Path p) {
        if (p == null || !Files.isRegularFile(p)) {
            return "missing";
        }
        try {
            return Files.size(p) + "@" + Files.getLastModifiedTime(p).toMillis();
        } catch (IOException ignored) {
            return "err";
        }
    }

    private static int registerCachedGraphicGlyph(
            Map<String, byte[]> zipEntries,
            JsonArray uiProviders,
            Map<String, BuiltPack.GlyphRef> lookupMap,
            List<MovableGraphicSpec> movableSpecs,
            String lookupKey,
            String textureRes,
            String textureZip,
            CachedGraphic graphic,
            int height,
            int ascent,
            int codepoint,
            boolean movableHud
    ) {
        List<BakedTile> bakedTiles = graphic.tiles();
        if (bakedTiles.size() == 1) {
            BakedTile single = bakedTiles.get(0);
            char ch = (char) codepoint;
            zipEntries.put(textureZip, single.pngBytes());

            JsonArray chars = new JsonArray();
            chars.add(String.valueOf(ch));

            int tileAscent = ascent - single.offsetY();
            int clampedAscent = Math.min(single.displayHeight(), tileAscent);
            JsonObject provider = new JsonObject();
            provider.addProperty("type", "bitmap");
            provider.addProperty("file", textureRes);
            provider.addProperty("height", single.displayHeight());
            provider.addProperty("ascent", clampedAscent);
            provider.add("chars", chars);
            uiProviders.add(provider);

            lookupMap.put(lookupKey, new BuiltPack.GlyphRef(UI_FONT_KEY, ch, graphic.advance()));

            if (movableHud) {
                movableSpecs.add(new MovableGraphicSpec(textureRes, single.displayHeight(), tileAscent, ch));
            }
            return codepoint + 1;
        }

        List<BuiltPack.GlyphTile> glyphTiles = new ArrayList<>(bakedTiles.size());
        char firstChar = (char) codepoint;
        for (int i = 0; i < bakedTiles.size(); i++) {
            BakedTile tile = bakedTiles.get(i);
            char tileCh = (char) codepoint;
            String tileRes = i == 0 ? textureRes : insertSuffixBeforeExtension(textureRes, "_t" + i);
            String tileZip = i == 0 ? textureZip : insertSuffixBeforeExtension(textureZip, "_t" + i);
            zipEntries.put(tileZip, tile.pngBytes());

            JsonArray chars = new JsonArray();
            chars.add(String.valueOf(tileCh));

            int tileAscent = ascent - tile.offsetY();
            int clampedAscent = Math.min(tile.displayHeight(), tileAscent);
            JsonObject provider = new JsonObject();
            provider.addProperty("type", "bitmap");
            provider.addProperty("file", tileRes);
            provider.addProperty("height", tile.displayHeight());
            provider.addProperty("ascent", clampedAscent);
            provider.add("chars", chars);
            uiProviders.add(provider);

            glyphTiles.add(new BuiltPack.GlyphTile(tileCh, tile.offsetX(), tile.advance()));
            if (movableHud) {
                movableSpecs.add(new MovableGraphicSpec(tileRes, tile.displayHeight(), tileAscent, tileCh));
            }
            codepoint++;
        }

        lookupMap.put(lookupKey, new BuiltPack.GlyphRef(UI_FONT_KEY, firstChar, graphic.advance(), List.copyOf(glyphTiles)));
        return codepoint;
    }

    private static String insertSuffixBeforeExtension(String path, String suffix) {
        int dot = path.lastIndexOf('.');
        if (dot <= 0) {
            return path + suffix;
        }
        return path.substring(0, dot) + suffix + path.substring(dot);
    }

    private static int registerGraphicGlyph(
            Map<String, byte[]> zipEntries,
            JsonArray uiProviders,
            Map<String, BuiltPack.GlyphRef> lookupMap,
            List<MovableGraphicSpec> movableSpecs,
            String lookupKey,
            String textureRes,
            String textureZip,
            BufferedImage image,
            int height,
            int ascent,
            int codepoint,
            boolean movableHud
    ) throws IOException {
        CachedGraphic sliced = bakeSlicedGraphic(image, height);
        return registerCachedGraphicGlyph(
                zipEntries, uiProviders, lookupMap, movableSpecs,
                lookupKey, textureRes, textureZip, sliced, height, ascent, codepoint, movableHud
        );
    }

    private static int registerSharedTextureGlyph(
            JsonArray uiProviders,
            Map<String, BuiltPack.GlyphRef> lookupMap,
            List<MovableGraphicSpec> movableSpecs,
            String lookupKey,
            String textureRes,
            int height,
            int ascent,
            int advance,
            int codepoint,
            boolean movableHud
    ) {
        char ch = (char) codepoint;
        JsonArray chars = new JsonArray();
        chars.add(String.valueOf(ch));

        JsonObject provider = new JsonObject();
        provider.addProperty("type", "bitmap");
        provider.addProperty("file", textureRes);
        provider.addProperty("height", height);
        provider.addProperty("ascent", Math.min(height, ascent));
        provider.add("chars", chars);
        uiProviders.add(provider);

        lookupMap.put(lookupKey, new BuiltPack.GlyphRef(UI_FONT_KEY, ch, advance));
        if (movableHud) {
            movableSpecs.add(new MovableGraphicSpec(textureRes, height, ascent, ch));
        }
        return codepoint + 1;
    }

    private static BufferedImage bakeSolidWhitePixel() {
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                img.setRGB(x, y, 0xFFFFFFFF);
            }
        }
        return img;
    }

    private static Path resolveSafeImagePath(Path imagesRoot, String relative) {
        if (relative == null || relative.isBlank()) {
            return null;
        }
        Path root = imagesRoot.toAbsolutePath().normalize();
        Path resolved = root.resolve(relative).normalize();
        return resolved.startsWith(root) ? resolved : null;
    }

    private static JsonObject buildSingleGlyphFont(String textureRes, int height, int ascent, char ch) {
        JsonArray chars = new JsonArray();
        chars.add(String.valueOf(ch));

        JsonObject provider = new JsonObject();
        provider.addProperty("type", "bitmap");
        provider.addProperty("file", textureRes);
        provider.addProperty("height", height);
        provider.addProperty("ascent", Math.min(height, ascent));
        provider.add("chars", chars);

        JsonArray providers = new JsonArray();
        providers.add(provider);

        JsonObject root = new JsonObject();
        root.add("providers", providers);
        return root;
    }

    private static JsonObject buildPackMcmeta() {
        JsonObject pack = new JsonObject();
        pack.addProperty("description", "atUI - Generated UI & HUD Resource Pack (26.1-26.3)");
        pack.addProperty("min_format", 65);
        pack.addProperty("max_format", 120);

        JsonObject root = new JsonObject();
        root.add("pack", pack);
        return root;
    }

    public static String backdropKey(String pageId) {
        return pageId + "::backdrop";
    }

    public static String elementKey(String pageId, String elementId) {
        return pageId + "::" + elementId;
    }

    public static String themedElementKey(String pageId, String theme, String elementId) {
        return pageId + "::theme_" + theme.toLowerCase(Locale.ROOT) + "::" + elementId;
    }

    public static String progressTrackKey(String pageId, String elementId) {
        return pageId + "::" + elementId + "::track";
    }

    public static String themedProgressTrackKey(String pageId, String theme, String elementId) {
        return pageId + "::theme_" + theme.toLowerCase(Locale.ROOT) + "::" + elementId + "::track";
    }

    public static String progressTrailKey(String pageId, String elementId, int step) {
        return pageId + "::" + elementId + "::trail_" + step;
    }

    public static String progressKey(String pageId, String elementId, int step) {
        return pageId + "::" + elementId + "::step_" + step;
    }

    public static String themedProgressKey(String pageId, String theme, String elementId, int step) {
        return pageId + "::theme_" + theme.toLowerCase(Locale.ROOT) + "::" + elementId + "::step_" + step;
    }

    public static String buttonKey(String pageId, String elementId, boolean hovered) {
        return pageId + "::" + elementId + (hovered ? "::hover" : "::normal");
    }

    public static String buttonHoverShimmerKey(String pageId, String elementId, int frame) {
        return pageId + "::" + elementId + "::hover_s" + frame;
    }

    public static String buttonClickKey(String pageId, String elementId) {
        return pageId + "::" + elementId + "::click";
    }

    public static String itemGlintKey(String pageId, String elementId, int frame) {
        return pageId + "::" + elementId + "::glint_" + frame;
    }

    public static String liveSlotKey(String pageId, String elementId, String catalogKey, int glintFrame) {
        return pageId + "::" + elementId + "::live_" + catalogKey + (glintFrame >= 0 ? "_g" + glintFrame : "");
    }

    public static String radialGaugeKey(String pageId, String elementId, int step) {
        return pageId + "::" + elementId + "::rg_" + step;
    }

    public static String themedRadialGaugeKey(String pageId, String theme, String elementId, int step) {
        return pageId + "::theme_" + theme.toLowerCase(Locale.ROOT) + "::" + elementId + "::rg_" + step;
    }

    public static String scrollIndicatorKey(String pageId, int activePage) {
        return pageId + "::scroll_ind_" + activePage;
    }

    public static String tooltipKey(String pageId, String elementId) {
        return pageId + "::" + elementId + "::tooltip_pill";
    }

    public static String gifFrameKey(String pageId, String elementId, int frameIndex) {
        return pageId + "::" + elementId + "::gif_" + frameIndex;
    }

    public static String headRowKey(String pageId, String elementId, int row) {
        return pageId + "::" + elementId + "::head_r" + row;
    }

    public static String minimapRowKey(String pageId, String elementId, int row) {
        return pageId + "::" + elementId + "::mm_r" + row;
    }

    private static String sanitize(String raw) {
        return raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }

    private static byte[] toUtf8(JsonObject json) {
        return GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] toPng(BufferedImage img) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(2048);
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static byte[] writeZipBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(entry.getKey());
                ze.setTime(0L);
                zos.putNextEntry(ze);
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static String sha1Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 unavailable", ex);
        }
    }
}
