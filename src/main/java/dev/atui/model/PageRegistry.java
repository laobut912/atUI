package dev.atui.model;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry storing all loaded {@link UiPage} definitions and their backing YAML paths.
 */
public final class PageRegistry {

    private final Map<String, UiPage> pages = new ConcurrentHashMap<>();
    private final Map<String, Path> sourcePaths = new ConcurrentHashMap<>();

    public void replaceAll(Collection<UiPage> loaded) {
        pages.clear();
        sourcePaths.clear();
        for (UiPage page : loaded) {
            pages.put(page.id().toLowerCase(Locale.ROOT), page);
        }
    }

    public void replaceAllWithPaths(Map<Path, UiPage> loaded) {
        pages.clear();
        sourcePaths.clear();
        for (Map.Entry<Path, UiPage> entry : loaded.entrySet()) {
            String key = entry.getValue().id().toLowerCase(Locale.ROOT);
            pages.put(key, entry.getValue());
            sourcePaths.put(key, entry.getKey());
        }
    }

    public void register(UiPage page) {
        pages.put(page.id().toLowerCase(Locale.ROOT), page);
    }

    public void register(UiPage page, Path sourcePath) {
        String key = page.id().toLowerCase(Locale.ROOT);
        pages.put(key, page);
        if (sourcePath != null) {
            sourcePaths.put(key, sourcePath);
        }
    }

    public Optional<Path> remove(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String key = id.toLowerCase(Locale.ROOT);
        pages.remove(key);
        return Optional.ofNullable(sourcePaths.remove(key));
    }

    public Optional<UiPage> get(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(pages.get(id.toLowerCase(Locale.ROOT)));
    }

    public Optional<Path> getSourcePath(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(sourcePaths.get(id.toLowerCase(Locale.ROOT)));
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
