package dev.atui.session;

import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.ArmorStand;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player UI runtime state: active HUDs, active interactive SCREEN, cursor state,
 * camera anchor seat, session variables, and the single dedicated rendering BossBar.
 */
public final class PlayerUiSession {

    private final UUID playerId;
    private final Set<String> activeHudIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<String> suppressedHudIds = ConcurrentHashMap.newKeySet();
    private final Map<String, String> variables = new ConcurrentHashMap<>();

    private BossBar bossBar;
    private boolean bossBarShown;
    private ScheduledTask refreshTask;
    private int tickCounter;

    private UiPage activeScreen;
    private ArmorStand anchorSeat;
    private float anchorYaw;
    private float anchorPitch;
    private double cursorX;
    private double cursorY;
    private double sensitivity;
    private String lastHoveredButtonId;
    private long lastClickMillis;

    public PlayerUiSession(UUID playerId, double defaultSensitivity, BossBar.Color barColor) {
        this.playerId = playerId;
        this.sensitivity = defaultSensitivity;
        this.bossBar = BossBar.bossBar(Component.empty(), 0.0f, barColor, BossBar.Overlay.PROGRESS);
    }

    public UUID playerId() {
        return playerId;
    }

    public Set<String> activeHudIds() {
        return activeHudIds;
    }

    public Set<String> suppressedHudIds() {
        return suppressedHudIds;
    }

    public Map<String, String> variables() {
        return variables;
    }

    public BossBar bossBar() {
        return bossBar;
    }

    public void setBossBarColor(BossBar.Color color) {
        this.bossBar.color(color);
    }

    public boolean isBossBarShown() {
        return bossBarShown;
    }

    public void setBossBarShown(boolean bossBarShown) {
        this.bossBarShown = bossBarShown;
    }

    public ScheduledTask refreshTask() {
        return refreshTask;
    }

    public void setRefreshTask(ScheduledTask refreshTask) {
        this.refreshTask = refreshTask;
    }

    public int nextTick() {
        return ++tickCounter;
    }

    public UiPage activeScreen() {
        return activeScreen;
    }

    public void setActiveScreen(UiPage activeScreen) {
        this.activeScreen = activeScreen;
    }

    public ArmorStand anchorSeat() {
        return anchorSeat;
    }

    public void setAnchorSeat(ArmorStand anchorSeat) {
        this.anchorSeat = anchorSeat;
    }

    public float anchorYaw() {
        return anchorYaw;
    }

    public void setAnchorYaw(float anchorYaw) {
        this.anchorYaw = anchorYaw;
    }

    public float anchorPitch() {
        return anchorPitch;
    }

    public void setAnchorPitch(float anchorPitch) {
        this.anchorPitch = anchorPitch;
    }

    public double cursorX() {
        return cursorX;
    }

    public void setCursorX(double cursorX) {
        this.cursorX = cursorX;
    }

    public double cursorY() {
        return cursorY;
    }

    public void setCursorY(double cursorY) {
        this.cursorY = cursorY;
    }

    public double sensitivity() {
        return sensitivity;
    }

    public void setSensitivity(double sensitivity) {
        this.sensitivity = Math.max(0.2, Math.min(3.0, sensitivity));
    }

    public String lastHoveredButtonId() {
        return lastHoveredButtonId;
    }

    public void setLastHoveredButtonId(String lastHoveredButtonId) {
        this.lastHoveredButtonId = lastHoveredButtonId;
    }

    public boolean allowClickNow() {
        long now = System.currentTimeMillis();
        if (now - lastClickMillis < 120L) {
            return false;
        }
        lastClickMillis = now;
        return true;
    }

    public boolean hasAnythingVisible() {
        return activeScreen != null || !activeHudIds.isEmpty();
    }

    public UiElement.ButtonElement findHoveredButton(java.util.function.Predicate<UiElement> visibilityCheck) {
        if (activeScreen == null) {
            return null;
        }
        // Check from highest zIndex downwards so front buttons take priority
        var elements = activeScreen.elements();
        for (int i = elements.size() - 1; i >= 0; i--) {
            if (elements.get(i) instanceof UiElement.ButtonElement btn
                    && visibilityCheck.test(btn)
                    && btn.contains(cursorX, cursorY)) {
                return btn;
            }
        }
        return null;
    }
}
