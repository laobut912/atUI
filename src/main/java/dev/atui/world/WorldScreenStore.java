package dev.atui.world;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Logger;

/**
 * Persists placed {@link WorldScreen} definitions to {@code plugins/atUI/screens.yml}.
 */
public final class WorldScreenStore {

    private final Logger logger;
    private final Path file;

    public WorldScreenStore(Logger logger, Path file) {
        this.logger = logger;
        this.file = file;
    }

    public List<WorldScreen> loadAll() {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        List<WorldScreen> out = new ArrayList<>();
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
            ConfigurationSection root = yaml.getConfigurationSection("screens");
            if (root == null) {
                return List.of();
            }
            for (String id : root.getKeys(false)) {
                ConfigurationSection sec = root.getConfigurationSection(id);
                if (sec == null) continue;
                String pageId = sec.getString("page", "");
                String world = sec.getString("world", "");
                if (pageId.isBlank() || world.isBlank()) continue;
                out.add(new WorldScreen(
                        id,
                        pageId,
                        world,
                        sec.getDouble("x"),
                        sec.getDouble("y"),
                        sec.getDouble("z"),
                        WallFacing.parse(sec.getString("facing"), WallFacing.SOUTH),
                        (float) sec.getDouble("scale", 1.0),
                        sec.getString("theme", "default")
                ));
            }
        } catch (Exception ex) {
            logger.warning("Failed to load world screens from " + file + ": " + ex.getMessage());
        }
        return out;
    }

    public void saveAll(Collection<WorldScreen> screens) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            YamlConfiguration yaml = new YamlConfiguration();
            for (WorldScreen s : screens) {
                String base = "screens." + s.id();
                yaml.set(base + ".page", s.pageId());
                yaml.set(base + ".world", s.worldName());
                yaml.set(base + ".x", round3(s.x()));
                yaml.set(base + ".y", round3(s.y()));
                yaml.set(base + ".z", round3(s.z()));
                yaml.set(base + ".facing", s.facing().name());
                yaml.set(base + ".scale", round3(s.scale()));
                yaml.set(base + ".theme", s.theme());
            }
            Files.writeString(file, "# Placed atUI 3D World Screens\n" + yaml.saveToString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.warning("Failed to save world screens to " + file + ": " + ex.getMessage());
        }
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
