package dev.atui.user;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persistent per-player UI preferences: cursor sensitivity, disabled HUDs,
 * custom HUD positions ({@code offsetX}, {@code offsetY}), and selected color themes.
 */
public final class PlayerPrefs {

    public record HudLayout(int offsetX, int offsetY, String theme) {
        public static final HudLayout DEFAULT = new HudLayout(0, 0, "default");

        public HudLayout withOffset(int newX, int newY) {
            return new HudLayout(newX, newY, theme);
        }

        public HudLayout withTheme(String newTheme) {
            String clean = (newTheme == null || newTheme.isBlank()) ? "default" : newTheme.toLowerCase(Locale.ROOT);
            return new HudLayout(offsetX, offsetY, clean);
        }
    }

    private final UUID playerId;
    private double sensitivity;
    private Double walletBalance;
    private final Set<String> disabledHuds = ConcurrentHashMap.newKeySet();
    private final Map<String, HudLayout> hudLayouts = new ConcurrentHashMap<>();

    public PlayerPrefs(UUID playerId, double defaultSensitivity) {
        this.playerId = playerId;
        this.sensitivity = clampSensitivity(defaultSensitivity);
    }

    public UUID playerId() {
        return playerId;
    }

    public double sensitivity() {
        return sensitivity;
    }

    public void setSensitivity(double sensitivity) {
        this.sensitivity = clampSensitivity(sensitivity);
    }

    public Set<String> disabledHuds() {
        return disabledHuds;
    }

    public boolean isHudDisabled(String hudId) {
        return disabledHuds.contains(hudId.toLowerCase(Locale.ROOT));
    }

    public void setHudDisabled(String hudId, boolean disabled) {
        String key = hudId.toLowerCase(Locale.ROOT);
        if (disabled) {
            disabledHuds.add(key);
        } else {
            disabledHuds.remove(key);
        }
    }

    public Map<String, HudLayout> hudLayouts() {
        return hudLayouts;
    }

    public HudLayout layoutFor(String hudId) {
        return hudLayouts.getOrDefault(hudId.toLowerCase(Locale.ROOT), HudLayout.DEFAULT);
    }

    public void setLayout(String hudId, HudLayout layout) {
        String key = hudId.toLowerCase(Locale.ROOT);
        if (layout == null || layout.equals(HudLayout.DEFAULT)) {
            hudLayouts.remove(key);
        } else {
            hudLayouts.put(key, layout);
        }
    }

    public void setOffset(String hudId, int offsetX, int offsetY) {
        HudLayout cur = layoutFor(hudId);
        setLayout(hudId, cur.withOffset(offsetX, offsetY));
    }

    public void setTheme(String hudId, String theme) {
        HudLayout cur = layoutFor(hudId);
        setLayout(hudId, cur.withTheme(theme));
    }

    public void resetLayout(String hudId) {
        hudLayouts.remove(hudId.toLowerCase(Locale.ROOT));
    }

    public void resetAllLayouts() {
        hudLayouts.clear();
    }

    public Double walletBalance() {
        return walletBalance;
    }

    public void setWalletBalance(Double balance) {
        this.walletBalance = balance == null ? null : Math.max(0.0, balance);
    }

    private static double clampSensitivity(double v) {
        return Math.max(0.2, Math.min(3.0, v));
    }
}
