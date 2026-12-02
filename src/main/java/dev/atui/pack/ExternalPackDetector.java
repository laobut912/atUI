package dev.atui.pack;

import dev.atui.config.AtUiConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Discovers external resource pack ZIP archives from well-known third-party pack plugins
 * (Nexo, ItemsAdder, Oraxen, CraftEngine), {@code plugins/atUI/merge-packs/*.zip}, and
 * explicitly configured {@code pack-merge.extra-zips}.
 */
public final class ExternalPackDetector {

    public record DetectedPack(String source, Path zipPath, boolean pluginInstalled, boolean zipExists) {}

    private record KnownPluginPack(String pluginName, String relativeZipPath) {}

    private static final List<KnownPluginPack> KNOWN_PLUGINS = List.of(
            new KnownPluginPack("Nexo", "Nexo/pack/pack.zip"),
            new KnownPluginPack("ItemsAdder", "ItemsAdder/output/generated.zip"),
            new KnownPluginPack("Oraxen", "Oraxen/pack/pack.zip"),
            new KnownPluginPack("CraftEngine", "CraftEngine/generated/resource_pack.zip")
    );

    private ExternalPackDetector() {}

    public static List<DetectedPack> detectAll(Path dataFolder, AtUiConfig.PackMergeConfig mergeConfig) {
        List<DetectedPack> found = new ArrayList<>();
        Set<Path> seen = new LinkedHashSet<>();

        Path pluginsDir = dataFolder.toAbsolutePath().normalize().getParent();

        // 1. Auto-detect third-party pack plugins
        if (mergeConfig.autoDetectPlugins() && pluginsDir != null) {
            for (KnownPluginPack known : KNOWN_PLUGINS) {
                Path pluginFolder = pluginsDir.resolve(known.pluginName());
                Path zip = pluginsDir.resolve(known.relativeZipPath()).normalize();
                boolean folderExists = Files.isDirectory(pluginFolder);
                boolean zipExists = Files.isRegularFile(zip);
                if (folderExists || zipExists) {
                    if (seen.add(zip)) {
                        found.add(new DetectedPack(known.pluginName(), zip, folderExists, zipExists));
                    }
                }
            }
        }

        // 2. Scan plugins/atUI/merge-packs/*.zip
        Path mergeDir = dataFolder.resolve("merge-packs");
        if (Files.isDirectory(mergeDir)) {
            try (Stream<Path> stream = Files.list(mergeDir)) {
                List<Path> zips = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                        .sorted()
                        .toList();
                for (Path zip : zips) {
                    Path norm = zip.toAbsolutePath().normalize();
                    if (seen.add(norm)) {
                        found.add(new DetectedPack("merge-packs/" + zip.getFileName(), norm, true, true));
                    }
                }
            } catch (IOException ignored) {
                // Skip unreadable merge directory
            }
        }

        // 3. Explicit extra-zips from config.yml
        for (String raw : mergeConfig.extraZips()) {
            if (raw == null || raw.isBlank()) continue;
            Path p = Path.of(raw.trim()).toAbsolutePath().normalize();
            if (seen.add(p)) {
                found.add(new DetectedPack("extra:" + p.getFileName(), p, true, Files.isRegularFile(p)));
            }
        }

        return found;
    }
}
