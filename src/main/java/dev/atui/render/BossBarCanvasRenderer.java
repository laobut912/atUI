package dev.atui.render;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.FontAtlasBuilder;
import dev.atui.pack.ResourcePackBuilder;
import dev.atui.pack.SpaceGlyphs;
import dev.atui.text.PlaceholderEngine;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/**
 * Composes active HUD pages and an optional interactive SCREEN page (with live cursor
 * and hover tooltips) into a single zero-advance Adventure {@link Component} suitable
 * for rendering on one dedicated BossBar without horizontal or vertical drift.
 */
public final class BossBarCanvasRenderer {

    private final PlaceholderEngine placeholders;

    public BossBarCanvasRenderer(PlaceholderEngine placeholders) {
        this.placeholders = placeholders;
    }

    public Component renderComposite(
            Player player,
            AtUiConfig config,
            BuiltPack pack,
            List<UiPage> activeHuds,
            UiPage activeScreen,
            double cursorX,
            double cursorY,
            UiElement.ButtonElement hoveredButton,
            Map<String, String> sessionVars
    ) {
        if (pack == null) {
            return Component.empty();
        }
        TextComponent.Builder out = Component.text();

        // 1. Render active HUDs in order (if no screen dim backdrop hides them)
        for (UiPage hud : activeHuds) {
            renderPage(out, player, pack, hud, null, sessionVars);
        }

        // 2. Render active interactive SCREEN on top
        if (activeScreen != null) {
            if (activeScreen.dimBackground()) {
                BuiltPack.GlyphRef backdrop = pack.glyph(ResourcePackBuilder.backdropKey(activeScreen.id()));
                if (backdrop != null) {
                    emitGlyph(out, backdrop, 0, activeScreen.canvasWidth());
                }
            }

            String hoveredId = hoveredButton != null ? hoveredButton.id() : null;
            renderPage(out, player, pack, activeScreen, hoveredId, sessionVars);

            // 3. Render hovered button tooltip above the button
            if (hoveredButton != null && hoveredButton.tooltip() != null && !hoveredButton.tooltip().isBlank()) {
                String tip = placeholders.resolve(hoveredButton.tooltip(), player, sessionVars);
                int tooltipY = Math.max(2, hoveredButton.y() - 12);
                emitText(
                        out,
                        pack,
                        config.rendering().defaultFont(),
                        8,
                        hoveredButton.x(),
                        tooltipY,
                        hoveredButton.width(),
                        TextAlign.CENTER,
                        tip,
                        new UiColor(0xFFFDE68A),
                        false,
                        true,
                        activeScreen.canvasWidth()
                );
            }

            // 4. Render crisp cursor glyph on top of everything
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

    private void renderPage(
            TextComponent.Builder out,
            Player player,
            BuiltPack pack,
            UiPage page,
            String hoveredButtonId,
            Map<String, String> sessionVars
    ) {
        int canvasW = page.canvasWidth();

        for (UiElement elem : page.elements()) {
            if (!placeholders.evaluateCondition(elem.visibleIf(), player, sessionVars)) {
                continue;
            }
            switch (elem) {
                case UiElement.PanelElement panel -> {
                    BuiltPack.GlyphRef glyph = pack.glyph(ResourcePackBuilder.elementKey(page.id(), panel.id()));
                    if (glyph != null) {
                        emitGlyph(out, glyph, panel.x(), canvasW);
                    }
                }
                case UiElement.ImageElement img -> {
                    BuiltPack.GlyphRef glyph = pack.glyph(ResourcePackBuilder.elementKey(page.id(), img.id()));
                    if (glyph != null) {
                        emitGlyph(out, glyph, img.x(), canvasW);
                    }
                }
                case UiElement.ProgressBarElement bar -> {
                    double value = placeholders.evaluateNumber(bar.valueExpr(), player, sessionVars, 0.0);
                    double max = Math.max(0.0001, placeholders.evaluateNumber(bar.maxExpr(), player, sessionVars, 100.0));
                    double ratio = Math.max(0.0, Math.min(1.0, value / max));
                    int step = (int) Math.round(ratio * bar.steps());
                    BuiltPack.GlyphRef glyph = pack.glyph(ResourcePackBuilder.progressKey(page.id(), bar.id(), step));
                    if (glyph != null) {
                        emitGlyph(out, glyph, bar.x(), canvasW);
                    }
                }
                case UiElement.ButtonElement btn -> {
                    boolean hovered = page.mode() == PageMode.SCREEN && btn.id().equals(hoveredButtonId);
                    BuiltPack.GlyphRef bg = pack.glyph(ResourcePackBuilder.buttonKey(page.id(), btn.id(), hovered));
                    if (bg != null) {
                        emitGlyph(out, bg, btn.x(), canvasW);
                    }
                    String label = placeholders.resolve(btn.label(), player, sessionVars);
                    if (!label.isEmpty()) {
                        int labelY = btn.y() + Math.max(0, (btn.height() - btn.fontSize()) / 2);
                        emitText(
                                out,
                                pack,
                                btn.font(),
                                btn.fontSize(),
                                btn.x(),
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
                                text.x(),
                                text.y(),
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
        int startOffset = x - (canvasWidth / 2);
        out.append(SpaceGlyphs.advance(startOffset));
        out.append(Component.text(glyph.codepoint())
                .font(glyph.fontKey())
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none()));
        out.append(SpaceGlyphs.advance(-(startOffset + glyph.advance())));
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
        FontAtlasBuilder.BakedFontAtlas atlas = pack.fontAtlas(fontName, fontSize);
        Key fontKey = pack.textFontKey(fontName, fontSize, y);
        if (atlas == null || fontKey == null) {
            return;
        }

        String filtered = FontAtlasBuilder.filterSupported(rawText, atlas.charAdvances().keySet());
        if (filtered.isEmpty()) {
            return;
        }

        int measured = atlas.measure(filtered);
        if (bold) {
            int nonSpaces = 0;
            for (int i = 0; i < filtered.length(); i++) {
                if (filtered.charAt(i) != ' ') {
                    nonSpaces++;
                }
            }
            measured += nonSpaces;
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

        Component textComp = Component.text(filtered)
                .font(fontKey)
                .color(color.toTextColor())
                .decoration(TextDecoration.BOLD, bold)
                .shadowColor(shadow ? ShadowColor.shadowColor(0x80000000) : ShadowColor.none());
        out.append(textComp);

        out.append(SpaceGlyphs.advance(-(startOffset + measured)));
    }
}
