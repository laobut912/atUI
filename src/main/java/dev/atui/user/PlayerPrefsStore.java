package dev.atui.user;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Loads and persists per-player {@link PlayerPrefs} YAML files inside {@code plugins/atUI/userdata/<uuid>.yml}.
 */
public final class PlayerPrefsStore {

    private final Logger logger;
    private final Path userDataDir;
    private final Map<UUID, PlayerPrefs> cache = new ConcurrentHashMap<>();

    public PlayerPrefsStore(Logger logger, Path userDataDir) {
        this.logger = logger;
        this.userDataDir = userDataDir;
    }

    public PlayerPrefs loadOrCreate(UUID playerId, double defaultSensitivity) {
        return cache.computeIfAbsent(playerId, id -> readFromDisk(id, defaultSensitivity));
    }

    public PlayerPrefs getCached(UUID playerId) {
        return cache.get(playerId);
    }

    public void unload(UUID playerId) {
        PlayerPrefs prefs = cache.remove(playerId);
        if (prefs != null) {
            saveSync(prefs);
        }
    }

    public void saveSync(PlayerPrefs prefs) {
        if (prefs == null) {
            return;
        }
        try {
            Files.createDirectories(userDataDir);
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("sensitivity", prefs.sensitivity());
            if (prefs.walletBalance() != null) {
                yaml.set("wallet-balance", prefs.walletBalance());
            }
            yaml.set("disabled-huds", new ArrayList<>(prefs.disabledHuds()));

            for (Map.Entry<String, PlayerPrefs.HudLayout> entry : prefs.hudLayouts().entrySet()) {
                String base = "huds." + entry.getKey();
                PlayerPrefs.HudLayout l = entry.getValue();
                yaml.set(base + ".offset-x", l.offsetX());
                yaml.set(base + ".offset-y", l.offsetY());
                yaml.set(base + ".theme", l.theme());
            }

            Path file = userDataDir.resolve(prefs.playerId() + ".yml");
            Files.writeString(file, yaml.saveToString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.warning("Failed to save player preferences for " + prefs.playerId() + ": " + ex.getMessage());
        }
    }

    public void saveAllSync() {
        for (PlayerPrefs prefs : cache.values()) {
            saveSync(prefs);
        }
    }

    private PlayerPrefs readFromDisk(UUID playerId, double defaultSensitivity) {
        PlayerPrefs prefs = new PlayerPrefs(playerId, defaultSensitivity);
        Path file = userDataDir.resolve(playerId + ".yml");
        if (!Files.isRegularFile(file)) {
            return prefs;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
            prefs.setSensitivity(yaml.getDouble("sensitivity", defaultSensitivity));
            if (yaml.contains("wallet-balance")) {
                prefs.setWalletBalance(yaml.getDouble("wallet-balance", 0.0));
            }
            for (String disabled : yaml.getStringList("disabled-huds")) {
                if (disabled != null && !disabled.isBlank()) {
                    prefs.setHudDisabled(disabled, true);
                }
            }
            ConfigurationSection huds = yaml.getConfigurationSection("huds");
            if (huds != null) {
                for (String hudId : huds.getKeys(false)) {
                    int ox = huds.getInt(hudId + ".offset-x", 0);
                    int oy = huds.getInt(hudId + ".offset-y", 0);
                    String theme = huds.getString(hudId + ".theme", "default").toLowerCase(Locale.ROOT);
                    prefs.setLayout(hudId, new PlayerPrefs.HudLayout(ox, oy, theme));
                }
            }
        } catch (Exception ex) {
            logger.warning("Failed to load player preferences for " + playerId + ": " + ex.getMessage());
        }
        return prefs;
    }
}
