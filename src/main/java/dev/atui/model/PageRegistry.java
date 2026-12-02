package dev.atui.model;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry storing all loaded {@link UiPage} definitions.
 */
public final class PageRegistry {

    private final Map<String, UiPage> pages = new ConcurrentHashMap<>();

    public void replaceAll(Collection<UiPage> loaded) {
        pages.clear();
        for (UiPage page : loaded) {
            pages.put(page.id().toLowerCase(Locale.ROOT), page);
        }
    }

    public void register(UiPage page) {
        pages.put(page.id().toLowerCase(Locale.ROOT), page);
    }

    public Optional<UiPage> get(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(pages.get(id.toLowerCase(Locale.ROOT)));
    }

    public Collection<UiPage> all() {
        Map<String, UiPage> sorted = new LinkedHashMap<>();
        pages.keySet().stream().sorted().forEach(k -> sorted.put(k, pages.get(k)));
        return Collections.unmodifiableCollection(sorted.values());
    }

    public List<UiPage> byMode(PageMode mode) {
        return all().stream().filter(p -> p.mode() == mode).toList();
    }

    public List<UiPage> autoOpenHuds() {
        return all().stream()
                .filter(p -> p.mode() == PageMode.HUD && p.autoOpen())
                .toList();
    }

    public int size() {
        return pages.size();
    }
}
