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
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Compiles all loaded {@link UiPage} definitions into a ready-to-serve Minecraft 26.1–26.3
 * resource pack ZIP archive with multi-version {@code pack.mcmeta}, baked graphics,
 * multi-theme palettes, shared-PNG HUD vertical offset fonts, Vietnamese-capable bitmap
 * font atlases, cursor sprites, and transparent BossBar channel sprites.
 */
public final class ResourcePackBuilder {

    public static final Key UI_FONT_KEY = Key.key("atui", "ui");
    public static final char CURSOR_CHAR = '\uE100';

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    private final Logger logger;
    private final Path dataFolder;

    public ResourcePackBuilder(Logger logger, Path dataFolder) {
        this.logger = logger;
        this.dataFolder = dataFolder;
    }

    private record MovableGraphicSpec(String textureRes, int height, int baseAscent, char codepoint) {}

    public BuiltPack build(AtUiConfig config, Collection<UiPage> pages) throws IOException {
        Path packDir = dataFolder.resolve("pack");
        Files.createDirectories(packDir);
        Path zipPath = packDir.resolve("atui-pack.zip");

        AssetBaker baker = new AssetBaker(logger, dataFolder.resolve("images"));
        FontAtlasBuilder fontBuilder = new FontAtlasBuilder(logger, dataFolder.resolve("fonts"));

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

        // 3. Binary space advance font
        zipEntries.put("assets/atui/font/space.json", toUtf8(SpaceGlyphs.buildFontJson()));

        // 4. Collect needed font atlases & exact (font, size, ascent) variants
        Map<String, FontRequest> fontRequests = new LinkedHashMap<>();
        Set<FontAtlasBuilder.FontVariantKey> neededVariants = new HashSet<>();

        String defaultFont = config.rendering().defaultFont();
        registerTextVariant(fontRequests, neededVariants, defaultFont, 8, anchorY, 0);

        boolean hasScreenPage = false;
        int maxScreenHeight = config.rendering().canvasHeight();

        for (UiPage page : pages) {
            boolean movableHud = page.mode() == PageMode.HUD && page.movable();
            List<String> extraThemes = page.themeNames().stream()
                    .filter(t -> !"default".equals(t))
                    .toList();

            if (page.mode() == PageMode.SCREEN) {
                hasScreenPage = true;
                maxScreenHeight = Math.max(maxScreenHeight, page.canvasHeight());
                if (page.dimBackground()) {
                    BufferedImage dimImg = baker.bakeDimBackdrop(page.canvasWidth(), page.canvasHeight());
                    String lookup = backdropKey(page.id());
                    String texName = "atui:ui/backdrop_" + sanitize(page.id()) + ".png";
                    String texZip = "assets/atui/textures/ui/backdrop_" + sanitize(page.id()) + ".png";
                    nextCodepoint = registerGraphicGlyph(
                            zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                            lookup, texName, texZip, dimImg,
                            page.canvasHeight(), Math.min(page.canvasHeight(), anchorY),
                            nextCodepoint, false
                    );
                }
            }

            for (UiElement elem : page.elements()) {
                boolean hasColorBindings = page.colorBindings().containsKey(elem.id());

                switch (elem) {
                    case UiElement.PanelElement panel -> {
                        int ascent = Math.min(panel.height(), anchorY - panel.y());
                        nextCodepoint = registerGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                elementKey(page.id(), panel.id()),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(panel.id()) + ".png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(panel.id()) + ".png",
                                baker.bakePanel(panel), panel.height(), ascent, nextCodepoint, movableHud
                        );
                        if (hasColorBindings) {
                            for (String theme : extraThemes) {
                                UiElement.PanelElement themed = (UiElement.PanelElement) page.resolveElementForTheme(panel, theme);
                                nextCodepoint = registerGraphicGlyph(
                                        zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                        themedElementKey(page.id(), theme, panel.id()),
                                        "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(panel.id()) + ".png",
                                        "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(panel.id()) + ".png",
                                        baker.bakePanel(themed), themed.height(), ascent, nextCodepoint, movableHud
                                );
                            }
                        }
                    }
                    case UiElement.ImageElement imgElem -> {
                        int ascent = Math.min(imgElem.height(), anchorY - imgElem.y());
                        nextCodepoint = registerGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                elementKey(page.id(), imgElem.id()),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(imgElem.id()) + ".png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(imgElem.id()) + ".png",
                                baker.bakeImage(imgElem), imgElem.height(), ascent, nextCodepoint, movableHud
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
                    case UiElement.ProgressBarElement bar -> {
                        int ascent = Math.min(bar.height(), anchorY - bar.y());
                        for (int step = 0; step <= bar.steps(); step++) {
                            nextCodepoint = registerGraphicGlyph(
                                    zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                    progressKey(page.id(), bar.id(), step),
                                    "atui:ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                    "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                    baker.bakeProgressBarStep(bar, step, bar.steps()),
                                    bar.height(), ascent, nextCodepoint, movableHud
                            );
                        }
                        if (hasColorBindings) {
                            for (String theme : extraThemes) {
                                UiElement.ProgressBarElement themed = (UiElement.ProgressBarElement) page.resolveElementForTheme(bar, theme);
                                for (int step = 0; step <= themed.steps(); step++) {
                                    nextCodepoint = registerGraphicGlyph(
                                            zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                            themedProgressKey(page.id(), theme, bar.id(), step),
                                            "atui:ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                            "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(theme) + "_" + sanitize(bar.id()) + "_s" + step + ".png",
                                            baker.bakeProgressBarStep(themed, step, themed.steps()),
                                            themed.height(), ascent, nextCodepoint, movableHud
                                    );
                                }
                            }
                        }
                    }
                    case UiElement.ButtonElement btn -> {
                        int ascent = Math.min(btn.height(), anchorY - btn.y());
                        nextCodepoint = registerGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                buttonKey(page.id(), btn.id(), false),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_normal.png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_normal.png",
                                baker.bakeButton(btn, false), btn.height(), ascent, nextCodepoint, false
                        );
                        nextCodepoint = registerGraphicGlyph(
                                zipEntries, uiFontProviders, graphicGlyphs, movableSpecs,
                                buttonKey(page.id(), btn.id(), true),
                                "atui:ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_hover.png",
                                "assets/atui/textures/ui/" + sanitize(page.id()) + "_" + sanitize(btn.id()) + "_hover.png",
                                baker.bakeButton(btn, true), btn.height(), ascent, nextCodepoint, false
                        );

                        int labelY = btn.y() + Math.max(0, (btn.height() - btn.fontSize()) / 2);
                        registerTextVariant(fontRequests, neededVariants, btn.font(), btn.fontSize(), anchorY, labelY);

                        if (btn.tooltip() != null && !btn.tooltip().isBlank()) {
                            int tooltipY = Math.max(2, btn.y() - 12);
                            registerTextVariant(fontRequests, neededVariants, defaultFont, 8, anchorY, tooltipY);
                        }
                    }
                    case UiElement.TextElement text -> {
                        registerTextVariant(fontRequests, neededVariants, text.font(), text.fontSize(), anchorY, text.y());
                        if (movableHud) {
                            for (int dy : hudYOffsets) {
                                registerTextVariant(fontRequests, neededVariants, text.font(), text.fontSize(), anchorY, text.y() + dy);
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

        // 5. Bake shared bitmap font atlases & lightweight ascent JSON variants
        Map<String, FontAtlasBuilder.BakedFontAtlas> bakedAtlases = new HashMap<>();
        for (FontRequest req : fontRequests.values()) {
            FontAtlasBuilder.BakedFontAtlas atlas = fontBuilder.buildAtlas(req.originalName(), req.fontSize());
            String key = atlas.familyKey() + "_" + atlas.fontSize();
            bakedAtlases.put(key, atlas);
            zipEntries.put(atlas.textureFileInZip(), toPng(atlas.atlasImage()));
        }

        Map<FontAtlasBuilder.FontVariantKey, Key> variantFonts = new HashMap<>();
        for (FontAtlasBuilder.FontVariantKey variant : neededVariants) {
            FontAtlasBuilder.BakedFontAtlas atlas = bakedAtlases.get(variant.familyKey() + "_" + variant.fontSize());
            if (atlas != null) {
                zipEntries.put(variant.zipEntryPath(), toUtf8(atlas.buildVariantJson(variant.ascent())));
                variantFonts.put(variant, variant.adventureFontKey());
            }
        }

        // 6. Bake smooth multi-Y cursor sprites (normal + hover) sharing 2 tiny 14x14 PNGs
        Map<Integer, Key> cursorNormalFonts = new LinkedHashMap<>();
        Map<Integer, Key> cursorHoverFonts = new LinkedHashMap<>();
        int cursorAdvance = 15;

        if (hasScreenPage) {
            BufferedImage normalCursor = baker.bakeCursor(false);
            BufferedImage hoverCursor = baker.bakeCursor(true);
            cursorAdvance = AssetBaker.computeAdvance(normalCursor);

            zipEntries.put("assets/atui/textures/ui/cursor_normal.png", toPng(normalCursor));
            zipEntries.put("assets/atui/textures/ui/cursor_hover.png", toPng(hoverCursor));

            int h = normalCursor.getHeight();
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

        if (config.debug().logPackStats()) {
            String mergeNote = mergeReport.mergedSources().isEmpty()
                    ? ""
                    : ", mergedPacks=" + mergeReport.mergedSources().size()
                    + " (+" + mergeReport.importedEntries() + " files, " + mergeReport.mergedJsonFiles() + " JSONs merged)";
            logger.info("Built atUI resource pack (" + (zipBytes.length / 1024) + " KB, "
                    + graphicGlyphs.size() + " graphic glyphs, "
                    + hudOffsetUiFonts.size() + " HUD Y-offset layers, "
                    + bakedAtlases.size() + " font atlases, "
                    + variantFonts.size() + " text rows" + mergeNote + ", sha1=" + sha1.substring(0, 10) + ")");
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

    private record FontRequest(String originalName, String familyKey, int fontSize) {}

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
        String family = FontAtlasBuilder.sanitize(fontName);
        requests.putIfAbsent(family + "_" + fontSize, new FontRequest(fontName, family, fontSize));
        int ascent = Math.min(fontSize, anchorY - y);
        variants.add(new FontAtlasBuilder.FontVariantKey(family, fontSize, ascent));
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
        char ch = (char) codepoint;
        zipEntries.put(textureZip, toPng(image));

        JsonArray chars = new JsonArray();
        chars.add(String.valueOf(ch));

        int clampedAscent = Math.min(height, ascent);
        JsonObject provider = new JsonObject();
        provider.addProperty("type", "bitmap");
        provider.addProperty("file", textureRes);
        provider.addProperty("height", height);
        provider.addProperty("ascent", clampedAscent);
        provider.add("chars", chars);
        uiProviders.add(provider);

        int advance = AssetBaker.computeAdvance(image);
        lookupMap.put(lookupKey, new BuiltPack.GlyphRef(UI_FONT_KEY, ch, advance));

        if (movableHud) {
            movableSpecs.add(new MovableGraphicSpec(textureRes, height, ascent, ch));
        }
        return codepoint + 1;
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
        pack.addProperty("pack_format", 84);
        pack.addProperty("min_format", 84);
        pack.addProperty("max_format", 120);

        JsonArray supported = new JsonArray();
        supported.add(84);
        supported.add(120);
        pack.add("supported_formats", supported);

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

    public static String progressKey(String pageId, String elementId, int step) {
        return pageId + "::" + elementId + "::step_" + step;
    }

    public static String themedProgressKey(String pageId, String theme, String elementId, int step) {
        return pageId + "::theme_" + theme.toLowerCase(Locale.ROOT) + "::" + elementId + "::step_" + step;
    }

    public static String buttonKey(String pageId, String elementId, boolean hovered) {
        return pageId + "::" + elementId + (hovered ? "::hover" : "::normal");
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
