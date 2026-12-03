package dev.atui.render;

import dev.atui.config.AtUiConfig;
import dev.atui.map.MinimapSampler;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.FontAtlasBuilder;
import dev.atui.pack.ResourcePackBuilder;
import dev.atui.pack.SpaceGlyphs;
import dev.atui.session.PlayerUiSession;
import dev.atui.text.PlaceholderEngine;
import dev.atui.user.PlayerPrefs;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/**
 * Composes active HUD pages (with per-player offsets & selected themes) and an optional
 * interactive SCREEN page (with live cursor and hover tooltips) into a single zero-advance
 * Adventure {@link Component} rendered on one dedicated BossBar.
 */
public final class BossBarCanvasRenderer {

    private final PlaceholderEngine placeholders;
    private final PlayerSkinCache skinCache;
    private final MinimapSampler minimapSampler;

    public BossBarCanvasRenderer(PlaceholderEngine placeholders, PlayerSkinCache skinCache, MinimapSampler minimapSampler) {
        this.placeholders = placeholders;
        this.skinCache = skinCache;
        this.minimapSampler = minimapSampler;
    }

    public Component renderComposite(
            Player player,
            AtUiConfig config,
            BuiltPack pack,
            PlayerPrefs prefs,
            List<UiPage> activeHuds,
            UiPage activeScreen,
            double cursorX,
            double cursorY,
            UiElement.ButtonElement hoveredButton,
            Map<String, String> sessionVars
    ) {
        return renderComposite(player, config, pack, prefs, activeHuds, activeScreen,
                cursorX, cursorY, hoveredButton, sessionVars, null, 0L);
    }

    public Component renderComposite(
            Player player,
            AtUiConfig config,
            BuiltPack pack,
            PlayerPrefs prefs,
            List<UiPage> activeHuds,
            UiPage activeScreen,
            double cursorX,
            double cursorY,
            UiElement.ButtonElement hoveredButton,
            Map<String, String> sessionVars,
            MotionTracker motion,
            long screenOpenedAtMs
    ) {
        return renderComposite(player, config, pack, prefs, activeHuds, activeScreen,
                cursorX, cursorY, hoveredButton, sessionVars, motion, screenOpenedAtMs, null, 0);
    }

    public Component renderComposite(
            Player player,
            AtUiConfig config,
            BuiltPack pack,
            PlayerPrefs prefs,
            List<UiPage> activeHuds,
            UiPage activeScreen,
            double cursorX,
            double cursorY,
            UiElement.ButtonElement hoveredButton,
            Map<String, String> sessionVars,
            MotionTracker motion,
            long screenOpenedAtMs,
            String clickedButtonId,
            int scrollOffset
    ) {
        return renderComposite(player, config, pack, prefs, activeHuds, activeScreen,
                cursorX, cursorY, hoveredButton, sessionVars, motion, screenOpenedAtMs,
                clickedButtonId, scrollOffset, null);
    }

    public Component renderComposite(
            Player player,
            AtUiConfig config,
            BuiltPack pack,
            PlayerPrefs prefs,
            List<UiPage> activeHuds,
            UiPage activeScreen,
            double cursorX,
            double cursorY,
            UiElement.ButtonElement hoveredButton,
            Map<String, String> sessionVars,
            MotionTracker motion,
            long screenOpenedAtMs,
            String clickedButtonId,
            int scrollOffset,
            PlayerUiSession bodyCache
    ) {
        if (pack == null) {
            return Component.empty();
        }
        long nowMs = System.currentTimeMillis();
        TextComponent.Builder out = Component.text();

        // 1. Render active HUDs unless hidden behind a dimmed modal SCREEN (cuts cursor-move packet size ~50%)
        boolean hideHudsBehindModal = activeScreen != null && activeScreen.dimBackground();
        if (!hideHudsBehindModal) {
            for (UiPage hud : activeHuds) {
                PlayerPrefs.HudLayout layout = prefs != null ? prefs.layoutFor(hud.id()) : PlayerPrefs.HudLayout.DEFAULT;
                int ox = hud.movable() ? layout.offsetX() : 0;
                int oy = hud.movable() ? pack.snapHudOffsetY(layout.offsetY()) : 0;
                String theme = hud.normalizeTheme(layout.theme());
                if (hud.adaptiveGlass() && "default".equals(theme) && hud.hasTheme("dark")) {
                    theme = resolveAdaptiveTheme(player);
                }
                renderPage(out, player, pack, hud, null, null, ox, oy, theme, sessionVars, motion, nowMs);
            }
        }

        // 2. Render active interactive Liquid Glass SCREEN on top with smooth 220ms Spring slide-in & static body cache
        if (activeScreen != null) {
            int slideX = MotionTracker.computeSlideInOffsetX(screenOpenedAtMs, nowMs);
            String hoveredId = hoveredButton != null ? hoveredButton.id() : null;

            // Reuse cached screen body Component while cursor glides smoothly without hover/state changes
            long refreshBucket = hoveredId != null ? (nowMs / 220L) : (nowMs / 500L);
            String bodyKey = activeScreen.id() + "|" + scrollOffset + "|" + hoveredId + "|"
                    + clickedButtonId + "|" + slideX + "|" + refreshBucket + "|"
                    + (sessionVars != null ? sessionVars.hashCode() : 0);

            Component screenBody = null;
            if (bodyCache != null && bodyKey.equals(bodyCache.cachedScreenBodyKey())) {
                screenBody = bodyCache.cachedScreenBody();
            }

            if (screenBody == null) {
                TextComponent.Builder bodyOut = Component.text();
                if (activeScreen.dimBackground()) {
                    BuiltPack.GlyphRef backdrop = pack.glyph(ResourcePackBuilder.backdropKey(activeScreen.id()));
                    if (backdrop != null) {
                        emitGlyph(bodyOut, backdrop, 0, activeScreen.canvasWidth());
                    }
                }

                renderPage(bodyOut, player, pack, activeScreen, hoveredId, clickedButtonId, slideX, 0, "default", sessionVars, motion, nowMs);

                // 2b. Liquid Glass Scroll Page Indicator Capsule when maxScroll > 0
                if (activeScreen.maxScroll() > 0) {
                    int clampedPage = Math.max(0, Math.min(Math.min(7, activeScreen.maxScroll()), scrollOffset));
                    BuiltPack.GlyphRef scrollInd = pack.scrollIndicatorGlyph(activeScreen.id(), clampedPage);
                    if (scrollInd != null) {
                        int indW = Math.max(16, scrollInd.advance() - 1);
                        int indX = (activeScreen.canvasWidth() - indW) / 2 + slideX;
                        emitGlyph(bodyOut, scrollInd, indX, activeScreen.canvasWidth());
                    }
                }

                // 3. Render styled hovered button Tooltip Pill + rich text above the button
                if (hoveredButton != null && hoveredButton.tooltip() != null && !hoveredButton.tooltip().isBlank()) {
                    String tip = placeholders.resolve(hoveredButton.tooltip(), player, sessionVars);
                    int pillH = 14;
                    int pillY = Math.max(2, hoveredButton.y() - (pillH + 3));
                    BuiltPack.GlyphRef tipPill = pack.glyph(ResourcePackBuilder.tooltipKey(activeScreen.id(), hoveredButton.id()));
                    int pillW = tipPill != null ? Math.max(16, tipPill.advance() - 1) : hoveredButton.width();
                    int pillX = Math.max(2, Math.min(activeScreen.canvasWidth() - pillW - 2,
                            hoveredButton.x() + slideX + (hoveredButton.width() - pillW) / 2));
                    if (tipPill != null) {
                        emitGlyph(bodyOut, tipPill, pillX, activeScreen.canvasWidth());
                    }
                    emitText(
                            bodyOut,
                            pack,
                            config.rendering().defaultFont(),
                            7,
                            pillX,
                            pillY + 3,
                            pillW,
                            TextAlign.CENTER,
                            tip,
                            new UiColor(0xFF0F172A),
                            false,
                            true,
                            activeScreen.canvasWidth()
                    );
                }
                screenBody = bodyOut.build();
                if (bodyCache != null) {
                    bodyCache.setCachedScreenBody(bodyKey, screenBody);
                }
            }
            out.append(screenBody);

            // 4. Render crisp HiDPI cursor glyph on top of everything
            Key cursorFont = pack.cursorFontKey((int) Math.round(cursorY), hoveredButton != null);
            if (cursorFont != null) {
                int cx = (int) Math.round(cursorX);
                BuiltPack.GlyphRef cursorGlyph = new BuiltPack.GlyphRef(
                        cursorFont,
                        ResourcePackBuilder.CURSOR_CHAR,
                        pack.cursorAdvance()
                );
                emitGlyph(out, cursorGlyph, cx, activeScreen.canvasWidth());
            }
        }

        return out.build();
    }

    /**
     * Renders a single {@link UiPage} cleanly for a 3D {@code TextDisplay} wall screen
     * (no backdrop dimming, no mouse cursor, using server-level placeholder context).
     */
    public Component renderWorldPage(UiPage page, BuiltPack pack, String theme) {
        if (page == null || pack == null) {
            return Component.empty();
        }
        TextComponent.Builder out = Component.text();
        renderPage(out, null, pack, page, null, null, 0, 0, page.normalizeTheme(theme), Map.of(), null, System.currentTimeMillis());
        return out.build();
    }

    private void renderPage(
            TextComponent.Builder out,
            Player player,
            BuiltPack pack,
            UiPage page,
            String hoveredButtonId,
            String clickedButtonId,
            int offsetX,
            int offsetY,
            String theme,
            Map<String, String> sessionVars,
            MotionTracker motion,
            long nowMs
    ) {
        int canvasW = page.canvasWidth();

        for (UiElement rawElem : page.elements()) {
            if (!placeholders.evaluateCondition(rawElem.visibleIf(), player, sessionVars)) {
                continue;
            }
            UiElement elem = page.resolveElementForTheme(rawElem, theme);
            switch (elem) {
                case UiElement.PanelElement panel -> {
                    BuiltPack.GlyphRef glyph = pack.glyphForTheme(page.id(), theme, panel.id(), offsetY);
                    if (glyph != null) {
                        emitGlyph(out, glyph, panel.x() + offsetX, canvasW);
                    }
                }
                case UiElement.ImageElement img -> {
                    BuiltPack.GlyphRef glyph = pack.glyph(ResourcePackBuilder.elementKey(page.id(), img.id()), offsetY);
                    if (glyph != null) {
                        emitGlyph(out, glyph, img.x() + offsetX, canvasW);
                    }
                }
                case UiElement.GifElement gif -> {
                    BuiltPack.GlyphRef glyph = pack.gifFrameGlyph(page.id(), gif.id(), nowMs, offsetY);
                    if (glyph != null) {
                        emitGlyph(out, glyph, gif.x() + offsetX, canvasW);
                    }
                }
                case UiElement.PlayerHeadElement head -> emitPlayerHead(
                        out, player, pack, page.id(), head, offsetX, offsetY, canvasW
                );
                case UiElement.MinimapElement mm -> emitMinimap(
                        out, player, pack, page.id(), mm, offsetX, offsetY, canvasW
                );
                case UiElement.ItemIconElement item -> {
                    BuiltPack.GlyphRef glyph;
                    if (item.hasLiveSlot()) {
                        org.bukkit.inventory.ItemStack liveStack = resolveLiveSlotItem(player, item.liveSlot());
                        String rawMat = (liveStack != null && !liveStack.getType().isAir() && liveStack.getAmount() > 0)
                                ? liveStack.getType().name()
                                : null;
                        String catKey = dev.atui.pack.ItemIconBaker.resolveLiveCatalogKey(rawMat, item.liveSlot());
                        boolean enchanted = item.glint() || isStackEnchanted(liveStack);
                        glyph = pack.liveItemIconGlyph(page.id(), item.id(), catKey, enchanted, nowMs, offsetY);
                    } else {
                        glyph = pack.itemIconGlyph(page.id(), item.id(), item.glint(), nowMs, offsetY);
                    }
                    if (glyph != null) {
                        emitGlyph(out, glyph, item.x() + offsetX, canvasW);
                    }
                }
                case UiElement.RadialGaugeElement rg -> {
                    double value = placeholders.evaluateNumber(rg.valueExpr(), player, sessionVars, 0.0);
                    double max = Math.max(0.0001, placeholders.evaluateNumber(rg.maxExpr(), player, sessionVars, 100.0));
                    double targetRatio = Math.max(0.0, Math.min(1.0, value / max));
                    double ratio = motion != null
                            ? motion.sampleProgress(page.id() + "::rg::" + rg.id(), targetRatio, nowMs).displayRatio()
                            : targetRatio;
                    int step = (int) Math.round(ratio * rg.steps());
                    BuiltPack.GlyphRef glyph = pack.radialGaugeGlyphForTheme(page.id(), theme, rg.id(), step, offsetY);
                    if (glyph != null) {
                        emitGlyph(out, glyph, rg.x() + offsetX, canvasW);
                    }
                }
                case UiElement.ProgressBarElement bar -> {
                    double value = placeholders.evaluateNumber(bar.valueExpr(), player, sessionVars, 0.0);
                    double max = Math.max(0.0001, placeholders.evaluateNumber(bar.maxExpr(), player, sessionVars, 100.0));
                    double targetRatio = Math.max(0.0, Math.min(1.0, value / max));

                    double displayRatio = targetRatio;
                    double trailRatio = targetRatio;
                    if (motion != null) {
                        MotionTracker.BarMotion bm = motion.sampleProgress(page.id() + "::" + bar.id(), targetRatio, nowMs);
                        displayRatio = bm.displayRatio();
                        trailRatio = bm.trailRatio();
                    }

                    int displayStep = (int) Math.round(displayRatio * bar.steps());
                    int trailStep = (int) Math.round(trailRatio * bar.steps());
                    int drawX = bar.x() + offsetX;

                    if (bar.trailing()) {
                        BuiltPack.GlyphRef track = pack.progressTrackGlyphForTheme(page.id(), theme, bar.id(), offsetY);
                        if (track != null) {
                            emitGlyph(out, track, drawX, canvasW);
                        }
                        if (trailStep > displayStep) {
                            BuiltPack.GlyphRef trail = pack.progressTrailGlyph(page.id(), bar.id(), trailStep, offsetY);
                            if (trail != null) {
                                emitGlyph(out, trail, drawX, canvasW);
                            }
                        }
                    }
                    BuiltPack.GlyphRef fill = pack.progressGlyphForTheme(page.id(), theme, bar.id(), displayStep, offsetY);
                    if (fill != null) {
                        emitGlyph(out, fill, drawX, canvasW);
                    }
                }
                case UiElement.ButtonElement btn -> {
                    boolean hovered = page.mode() == PageMode.SCREEN && btn.id().equals(hoveredButtonId);
                    boolean clicked = page.mode() == PageMode.SCREEN && btn.id().equals(clickedButtonId);
                    BuiltPack.GlyphRef bg;
                    if (clicked) {
                        BuiltPack.GlyphRef clickGlyph = pack.buttonClickGlyph(page.id(), btn.id());
                        bg = clickGlyph != null ? clickGlyph : pack.buttonHoverShimmerGlyph(page.id(), btn.id(), nowMs);
                    } else if (hovered) {
                        bg = pack.buttonHoverShimmerGlyph(page.id(), btn.id(), nowMs);
                    } else {
                        bg = pack.glyph(ResourcePackBuilder.buttonKey(page.id(), btn.id(), false));
                    }
                    if (bg != null) {
                        emitGlyph(out, bg, btn.x() + offsetX, canvasW);
                    }
                    String label = placeholders.resolve(btn.label(), player, sessionVars);
                    if (!label.isEmpty()) {
                        int labelY = btn.y() + offsetY + Math.max(0, (btn.height() - btn.fontSize()) / 2);
                        emitText(
                                out,
                                pack,
                                btn.font(),
                                btn.fontSize(),
                                btn.x() + offsetX,
                                labelY,
                                btn.width(),
                                TextAlign.CENTER,
                                label,
                                hovered ? btn.hoverLabelColor() : btn.labelColor(),
                                hovered,
                                true,
                                canvasW
                        );
                    }
                }
                case UiElement.TextElement text -> {
                    String resolved = placeholders.resolve(text.text(), player, sessionVars);
                    if (!resolved.isEmpty()) {
                        emitText(
                                out,
                                pack,
                                text.font(),
                                text.fontSize(),
                                text.x() + offsetX,
                                text.y() + offsetY,
                                text.width(),
                                text.align(),
                                resolved,
                                text.color(),
                                text.bold(),
                                text.shadow(),
                                canvasW
                        );
                    }
                }
            }
        }
    }

    private void emitGlyph(TextComponent.Builder out, BuiltPack.GlyphRef glyph, int x, int canvasWidth) {
        if (glyph.isTiled()) {
            for (BuiltPack.GlyphTile tile : glyph.tiles()) {
                int startOffset = (x + tile.offsetX()) - (canvasWidth / 2);
                out.append(SpaceGlyphs.advance(startOffset));
                out.append(Component.text(tile.codepoint())
                        .font(glyph.fontKey())
                        .color(NamedTextColor.WHITE)
                        .shadowColor(ShadowColor.none()));
                out.append(SpaceGlyphs.advance(-(startOffset + tile.advance())));
            }
            return;
        }
        int startOffset = x - (canvasWidth / 2);
        out.append(SpaceGlyphs.advance(startOffset));
        out.append(Component.text(glyph.codepoint())
                .font(glyph.fontKey())
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none()));
        out.append(SpaceGlyphs.advance(-(startOffset + glyph.advance())));
    }

    private void emitPlayerHead(
            TextComponent.Builder out,
            Player player,
            BuiltPack pack,
            String pageId,
            UiElement.PlayerHeadElement head,
            int offsetX,
            int offsetY,
            int canvasWidth
    ) {
        int[] pixels = skinCache.getOrFetch(player).pixels(head.showHat());
        int cell = Math.max(1, head.size() / 8);
        int startOffset = (head.x() + offsetX) - (canvasWidth / 2);
        int rowTotalAdvance = (8 * cell) + 1;

        for (int row = 0; row < 8; row++) {
            BuiltPack.GlyphRef rowGlyph = pack.headRowGlyph(pageId, head.id(), row, offsetY);
            if (rowGlyph == null) {
                continue;
            }
            out.append(SpaceGlyphs.advance(startOffset));
            for (int col = 0; col < 8; col++) {
                int rgb = pixels[row * 8 + col];
                out.append(Component.text(rowGlyph.codepoint())
                        .font(rowGlyph.fontKey())
                        .color(TextColor.color(rgb))
                        .shadowColor(ShadowColor.none()));
                if (col < 7) {
                    out.append(SpaceGlyphs.advance(-1));
                }
            }
            out.append(SpaceGlyphs.advance(-(startOffset + rowTotalAdvance)));
        }
    }

    private void emitMinimap(
            TextComponent.Builder out,
            Player player,
            BuiltPack pack,
            String pageId,
            UiElement.MinimapElement mm,
            int offsetX,
            int offsetY,
            int canvasWidth
    ) {
        if (minimapSampler == null) {
            return;
        }
        int grid = mm.gridSize();
        int cell = Math.max(2, mm.size() / grid);
        int[] pixels = minimapSampler.sample(player, mm);
        int startOffset = (mm.x() + offsetX) - (canvasWidth / 2);
        int rowTotalAdvance = (grid * cell) + 1;

        for (int row = 0; row < grid; row++) {
            BuiltPack.GlyphRef rowGlyph = pack.minimapRowGlyph(pageId, mm.id(), row, offsetY);
            if (rowGlyph == null) {
                continue;
            }
            out.append(SpaceGlyphs.advance(startOffset));
            int rowBase = row * grid;
            for (int col = 0; col < grid; col++) {
                int rgb = pixels[rowBase + col];
                out.append(Component.text(rowGlyph.codepoint())
                        .font(rowGlyph.fontKey())
                        .color(TextColor.color(rgb))
                        .shadowColor(ShadowColor.none()));
                if (col < grid - 1) {
                    out.append(SpaceGlyphs.advance(-1));
                }
            }
            out.append(SpaceGlyphs.advance(-(startOffset + rowTotalAdvance)));
        }
    }

    private void emitText(
            TextComponent.Builder out,
            BuiltPack pack,
            String fontName,
            int fontSize,
            int x,
            int y,
            int boxWidth,
            TextAlign align,
            String rawText,
            UiColor color,
            boolean bold,
            boolean shadow,
            int canvasWidth
    ) {
        FontAtlasBuilder.BakedFontAtlas regularAtlas = pack.fontAtlas(fontName, fontSize, false);
        FontAtlasBuilder.BakedFontAtlas boldAtlas = pack.fontAtlas(fontName, fontSize, true);
        Key regularFontKey = pack.textFontKey(fontName, fontSize, y, false);
        Key boldFontKey = pack.textFontKey(fontName, fontSize, y, true);

        FontAtlasBuilder.BakedFontAtlas baseAtlas = (bold && boldAtlas != null) ? boldAtlas
                : (regularAtlas != null ? regularAtlas : boldAtlas);
        Key baseKey = (bold && boldFontKey != null) ? boldFontKey
                : (regularFontKey != null ? regularFontKey : boldFontKey);
        if (baseAtlas == null || baseKey == null) {
            return;
        }

        List<RichTextParser.StyledRun> runs = RichTextParser.parse(
                rawText,
                color.toTextColor(),
                bold,
                baseAtlas.charAdvances().keySet()
        );
        if (runs.isEmpty()) {
            return;
        }

        boolean hasTrueBold = boldAtlas != null && boldFontKey != null && !boldFontKey.equals(regularFontKey);
        int measured = 0;
        for (RichTextParser.StyledRun run : runs) {
            boolean useTrueBold = run.bold() && !run.isIcon() && hasTrueBold;
            FontAtlasBuilder.BakedFontAtlas runAtlas = useTrueBold ? boldAtlas
                    : (regularAtlas != null ? regularAtlas : baseAtlas);
            measured += runAtlas.measure(run.text());
            if (run.bold() && !run.isIcon() && !useTrueBold) {
                String t = run.text();
                for (int i = 0; i < t.length(); i++) {
                    if (t.charAt(i) != ' ') measured++;
                }
            }
        }

        int anchorX = switch (align) {
            case LEFT -> x;
            case CENTER -> boxWidth > 0 ? x + (boxWidth / 2) : x;
            case RIGHT -> boxWidth > 0 ? x + boxWidth : x;
        };

        int drawX = switch (align) {
            case LEFT -> anchorX;
            case CENTER -> anchorX - (measured / 2);
            case RIGHT -> anchorX - measured;
        };

        int startOffset = drawX - (canvasWidth / 2);
        out.append(SpaceGlyphs.advance(startOffset));

        for (RichTextParser.StyledRun run : runs) {
            boolean useTrueBold = run.bold() && !run.isIcon() && hasTrueBold;
            Key runKey = useTrueBold ? boldFontKey : (regularFontKey != null ? regularFontKey : baseKey);
            ShadowColor runShadow = ShadowColor.none();
            if (shadow && !run.isIcon()) {
                int rgb = run.color().value();
                double lum = (0.299 * ((rgb >> 16) & 0xFF) + 0.587 * ((rgb >> 8) & 0xFF) + 0.114 * (rgb & 0xFF)) / 255.0;
                // Dark/medium ink on Clear Light glass gets a whisper-thin crystal emboss; bright text gets a dark readability halo
                runShadow = lum < 0.62
                        ? ShadowColor.shadowColor(0x30FFFFFF)
                        : ShadowColor.shadowColor(0x7C040814);
            }
            Component part = Component.text(run.text())
                    .font(runKey)
                    .color(run.isIcon() ? NamedTextColor.WHITE : run.color())
                    .decoration(TextDecoration.BOLD, !run.isIcon() && run.bold() && !useTrueBold)
                    .shadowColor(runShadow);
            out.append(part);
        }

        out.append(SpaceGlyphs.advance(-(startOffset + measured)));
    }

    private static String resolveAdaptiveTheme(Player player) {
        if (player == null || player.getWorld() == null) {
            return "default";
        }
        var world = player.getWorld();
        boolean darkEnv = world.getEnvironment() != org.bukkit.World.Environment.NORMAL;
        int skyLight = 15;
        try {
            skyLight = player.getLocation().getBlock().getLightFromSky();
        } catch (Throwable ignored) {
            // Folia region safety guard
        }
        return MotionTracker.shouldUseDarkAdaptiveGlass(world.getTime(), skyLight, darkEnv) ? "dark" : "default";
    }

    private static org.bukkit.inventory.ItemStack resolveLiveSlotItem(Player player, String rawSlot) {
        if (player == null || rawSlot == null || rawSlot.isBlank()) {
            return null;
        }
        var inv = player.getInventory();
        String s = rawSlot.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (s) {
            case "helmet", "head" -> inv.getHelmet();
            case "chestplate", "chest" -> inv.getChestplate();
            case "leggings", "legs" -> inv.getLeggings();
            case "boots", "feet" -> inv.getBoots();
            case "hand", "mainhand", "main_hand" -> inv.getItemInMainHand();
            case "offhand", "off_hand" -> inv.getItemInOffHand();
            default -> {
                try {
                    int idx = Integer.parseInt(s);
                    yield (idx >= 0 && idx < inv.getSize()) ? inv.getItem(idx) : null;
                } catch (NumberFormatException ignored) {
                    yield null;
                }
            }
        };
    }

    private static boolean isStackEnchanted(org.bukkit.inventory.ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return false;
        }
        if (!stack.getEnchantments().isEmpty()) {
            return true;
        }
        var meta = stack.getItemMeta();
        if (meta != null && meta.hasEnchantmentGlintOverride()) {
            return Boolean.TRUE.equals(meta.getEnchantmentGlintOverride());
        }
        return false;
    }
}
