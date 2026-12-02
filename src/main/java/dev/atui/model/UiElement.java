package dev.atui.model;

import java.util.List;

/**
 * Sealed hierarchy of declarative UI elements rendered on a {@link UiPage} canvas.
 */
public sealed interface UiElement permits
        UiElement.PanelElement,
        UiElement.ImageElement,
        UiElement.TextElement,
        UiElement.ProgressBarElement,
        UiElement.ButtonElement {

    String id();

    int x();

    int y();

    int width();

    int height();

    int zIndex();

    /** Optional boolean expression evaluated at render time, e.g. {@code %var_tab% == home}. */
    String visibleIf();

    /**
     * Rounded rectangle panel with optional vertical gradient, border stroke, and soft drop shadow.
     */
    record PanelElement(
            String id,
            int x,
            int y,
            int width,
            int height,
            int zIndex,
            String visibleIf,
            UiColor fillColor,
            UiColor gradientEndColor,
            UiColor borderColor,
            int borderWidth,
            int cornerRadius,
            boolean shadow
    ) implements UiElement {}

    /**
     * Custom PNG image loaded from {@code plugins/atUI/images/<source>} and baked into the pack.
     */
    record ImageElement(
            String id,
            int x,
            int y,
            int width,
            int height,
            int zIndex,
            String visibleIf,
            String source,
            int cornerRadius
    ) implements UiElement {}

    /**
     * Dynamic text element rendered via shared multi-ascent bitmap font atlases.
     */
    record TextElement(
            String id,
            int x,
            int y,
            int width,
            int height,
            int zIndex,
            String visibleIf,
            String text,
            String font,
            int fontSize,
            TextAlign align,
            UiColor color,
            boolean bold,
            boolean shadow
    ) implements UiElement {}

    /**
     * Dynamic progress bar baked into discrete fill steps for smooth zero-shader updates.
     */
    record ProgressBarElement(
            String id,
            int x,
            int y,
            int width,
            int height,
            int zIndex,
            String visibleIf,
            String valueExpr,
            String maxExpr,
            UiColor backgroundColor,
            UiColor fillColor,
            UiColor fillEndColor,
            UiColor borderColor,
            int cornerRadius,
            int steps
    ) implements UiElement {}

    /**
     * Interactive clickable button with normal/hover visual states, optional tooltip, and click actions.
     */
    record ButtonElement(
            String id,
            int x,
            int y,
            int width,
            int height,
            int zIndex,
            String visibleIf,
            String label,
            String font,
            int fontSize,
            UiColor labelColor,
            UiColor hoverLabelColor,
            UiColor fillColor,
            UiColor hoverFillColor,
            UiColor borderColor,
            UiColor hoverBorderColor,
            int borderWidth,
            int cornerRadius,
            String tooltip,
            List<String> onClick,
            String clickSound
    ) implements UiElement {

        public boolean contains(double cursorX, double cursorY) {
            return cursorX >= x && cursorX <= (x + width)
                    && cursorY >= y && cursorY <= (y + height);
        }
    }
}
