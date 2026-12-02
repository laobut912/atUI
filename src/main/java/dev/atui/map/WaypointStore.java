package dev.atui.map;

import dev.atui.model.UiColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Persists server-wide and per-player minimap {@link Waypoint}s under {@code plugins/atUI/waypoints/}.
 */
public final class WaypointStore {

    private final Logger logger;
    private final Path waypointsDir;
    private final Map<String, Waypoint> serverWaypoints = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Waypoint>> playerWaypoints = new ConcurrentHashMap<>();

    public WaypointStore(Logger logger, Path waypointsDir) {
        this.logger = logger;
        this.waypointsDir = waypointsDir;
        loadServerWaypoints();
    }

    public void addServerWaypoint(Waypoint wp) {
        Waypoint normalized = new Waypoint(wp.name(), wp.worldName(), wp.x(), wp.y(), wp.z(), wp.color(), true);
        serverWaypoints.put(normalized.name(), normalized);
        saveFile(waypointsDir.resolve("server.yml"), serverWaypoints.values());
    }

    public boolean removeServerWaypoint(String name) {
        if (name == null) return false;
        Waypoint removed = serverWaypoints.remove(name.trim().toLowerCase(Locale.ROOT));
        if (removed != null) {
            saveFile(waypointsDir.resolve("server.yml"), serverWaypoints.values());
            return true;
        }
        return false;
    }

    public void addPersonalWaypoint(UUID playerId, Waypoint wp) {
        Map<String, Waypoint> map = getOrLoadPersonal(playerId);
        Waypoint normalized = new Waypoint(wp.name(), wp.worldName(), wp.x(), wp.y(), wp.z(), wp.color(), false);
        map.put(normalized.name(), normalized);
        saveFile(waypointsDir.resolve(playerId + ".yml"), map.values());
    }

    public boolean removePersonalWaypoint(UUID playerId, String name) {
        if (name == null) return false;
        Map<String, Waypoint> map = getOrLoadPersonal(playerId);
        Waypoint removed = map.remove(name.trim().toLowerCase(Locale.ROOT));
        if (removed != null) {
            saveFile(waypointsDir.resolve(playerId + ".yml"), map.values());
            return true;
        }
        return false;
    }

    public List<Waypoint> listAllForPlayer(UUID playerId) {
        List<Waypoint> out = new ArrayList<>();
        out.addAll(sortedValues(serverWaypoints));
        if (playerId != null) {
            out.addAll(sortedValues(getOrLoadPersonal(playerId)));
        }
        return out;
    }

    public List<Waypoint> listInWorld(UUID playerId, String worldName) {
        if (worldName == null) {
            return List.of();
        }
        return listAllForPlayer(playerId).stream()
                .filter(w -> worldName.equalsIgnoreCase(w.worldName()))
                .toList();
    }

    public void unloadPlayer(UUID playerId) {
        playerWaypoints.remove(playerId);
    }

    private Map<String, Waypoint> getOrLoadPersonal(UUID playerId) {
        return playerWaypoints.computeIfAbsent(playerId, id -> loadFile(waypointsDir.resolve(id + ".yml"), false));
    }

    private void loadServerWaypoints() {
        serverWaypoints.clear();
        serverWaypoints.putAll(loadFile(waypointsDir.resolve("server.yml"), true));
    }

    private Map<String, Waypoint> loadFile(Path file, boolean serverWide) {
        Map<String, Waypoint> out = new ConcurrentHashMap<>();
        if (!Files.isRegularFile(file)) {
            return out;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
            ConfigurationSection sec = yaml.getConfigurationSection("waypoints");
            if (sec == null) return out;
            for (String key : sec.getKeys(false)) {
                ConfigurationSection wp = sec.getConfigurationSection(key);
                if (wp == null) continue;
                String world = wp.getString("world", "");
                if (world.isBlank()) continue;
                UiColor color = UiColor.parse(wp.getString("color", "#FFEF4444"), new UiColor(0xFFEF4444));
                Waypoint w = new Waypoint(
                        key, world, wp.getInt("x"), wp.getInt("y"), wp.getInt("z"), color, serverWide
                );
                out.put(w.name(), w);
            }
        } catch (Exception ex) {
            logger.warning("Failed to load waypoints from " + file + ": " + ex.getMessage());
        }
        return out;
    }

    private void saveFile(Path file, Collection<Waypoint> waypoints) {
        try {
            Files.createDirectories(waypointsDir);
            YamlConfiguration yaml = new YamlConfiguration();
            for (Waypoint w : waypoints) {
                String base = "waypoints." + w.name();
                yaml.set(base + ".world", w.worldName());
                yaml.set(base + ".x", w.x());
                yaml.set(base + ".y", w.y());
                yaml.set(base + ".z", w.z());
                yaml.set(base + ".color", w.color().toHex());
            }
            Files.writeString(file, yaml.saveToString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.warning("Failed to save waypoints to " + file + ": " + ex.getMessage());
        }
    }

    private static List<Waypoint> sortedValues(Map<String, Waypoint> map) {
        Map<String, Waypoint> sorted = new LinkedHashMap<>();
        map.keySet().stream().sorted().forEach(k -> sorted.put(k, map.get(k)));
        return new ArrayList<>(sorted.values());
    }
}
