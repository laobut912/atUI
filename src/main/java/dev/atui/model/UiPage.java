package dev.atui.model;

import java.util.Comparator;
import java.util.List;

/**
 * Immutable definition of a HUD overlay or interactive Screen UI page.
 */
public record UiPage(
        String id,
        String title,
        PageMode mode,
        boolean autoOpen,
        String permission,
        int refreshTicks,
        int canvasWidth,
        int canvasHeight,
        boolean closeOnSneak,
        boolean dimBackground,
        List<UiElement> elements
) {

    public UiPage {
        elements = elements.stream()
                .sorted(Comparator.comparingInt(UiElement::zIndex))
                .toList();
    }

    public List<UiElement.ButtonElement> buttons() {
        return elements.stream()
                .filter(UiElement.ButtonElement.class::isInstance)
                .map(UiElement.ButtonElement.class::cast)
                .toList();
    }
}
