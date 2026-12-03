package dev.atui.session;

import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.render.MotionTracker;
import dev.atui.user.PlayerPrefs;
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
 * Per-player UI runtime state: active HUDs, persistent {@link PlayerPrefs}, active interactive
 * SCREEN, active In-Game HUD Editor state, cursor coordinates, camera anchor seat, and BossBar.
 */
public final class PlayerUiSession {

    private final UUID playerId;
    private final PlayerPrefs prefs;
    private final Set<String> activeHudIds = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Map<String, String> variables = new ConcurrentHashMap<>();
    private final MotionTracker motion = new MotionTracker();

    private final BossBar bossBar;
    private boolean bossBarShown;
    private Component lastRenderedFrame;
    private long renderedFrames;
    private long skippedFrames;
    private ScheduledTask refreshTask;
    private int tickCounter;

    // Interactive SCREEN state
    private UiPage activeScreen;
    private long screenOpenedAtMs;
    private ArmorStand anchorSeat;
    private float anchorYaw;
    private float anchorPitch;
    private float lastYaw;
    private float lastPitch;
    private boolean hasLastLook;
    private long lastRenderNanos;
    private Component cachedScreenBody;
    private String cachedScreenBodyKey;
    private double cursorX;
    private double cursorY;
    private String lastHoveredButtonId;
    private String lastClickedButtonId;
    private long lastClickedAtMs;
    private long lastClickMillis;
    private int scrollOffset;

    // In-Game HUD Editor state
    private String editingHudId;
    private int editBaseOffsetX;
    private int editBaseOffsetY;

    public PlayerUiSession(UUID playerId, PlayerPrefs prefs, BossBar.Color barColor) {
        this.playerId = playerId;
        this.prefs = prefs;
        this.bossBar = BossBar.bossBar(Component.empty(), 0.0f, barColor, BossBar.Overlay.PROGRESS);
    }

    public UUID playerId() {
        return playerId;
    }

    public PlayerPrefs prefs() {
        return prefs;
    }

    public Set<String> activeHudIds() {
        return activeHudIds;
    }

    public Map<String, String> variables() {
        return variables;
    }

    public BossBar bossBar() {
        return bossBar;
    }

    public void setBossBarColor(BossBar.Color color) {
        this.bossBar.color(color);
        this.lastRenderedFrame = null;
    }

    public boolean isBossBarShown() {
        return bossBarShown;
    }

    public void setBossBarShown(boolean bossBarShown) {
        this.bossBarShown = bossBarShown;
        if (!bossBarShown) {
            this.lastRenderedFrame = null;
        }
    }

    /**
     * Frame-diffing guard: only updates the underlying Adventure {@link BossBar}
     * (and triggers a network packet) when the composed frame actually differs from
     * the previous rendered frame.
     *
     * @return {@code true} if the BossBar title was updated, {@code false} if skipped as identical.
     */
    public boolean updateBossBarIfChanged(Component frame) {
        if (bossBarShown && frame.equals(lastRenderedFrame)) {
            skippedFrames++;
            return false;
        }
        lastRenderedFrame = frame;
        renderedFrames++;
        bossBar.name(frame);
        return true;
    }

    public void invalidateLastFrame() {
        this.lastRenderedFrame = null;
        this.cachedScreenBody = null;
        this.cachedScreenBodyKey = null;
    }

    public Component cachedScreenBody() {
        return cachedScreenBody;
    }

    public String cachedScreenBodyKey() {
        return cachedScreenBodyKey;
    }

    public void setCachedScreenBody(String key, Component body) {
        this.cachedScreenBodyKey = key;
        this.cachedScreenBody = body;
    }

    public boolean hasLastLook() {
        return hasLastLook;
    }

    public float lastYaw() {
        return lastYaw;
    }

    public float lastPitch() {
        return lastPitch;
    }

    public void setLastLook(float yaw, float pitch) {
        this.lastYaw = yaw;
        this.lastPitch = pitch;
        this.hasLastLook = true;
    }

    public void clearLastLook() {
        this.hasLastLook = false;
    }

    public long lastRenderNanos() {
        return lastRenderNanos;
    }

    public void markRenderedNow() {
        this.lastRenderNanos = System.nanoTime();
    }

    public long renderedFrames() {
        return renderedFrames;
    }

    public long skippedFrames() {
        return skippedFrames;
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
        if (activeScreen == null) {
            this.screenOpenedAtMs = 0L;
        }
    }

    public void markScreenOpened() {
        this.screenOpenedAtMs = System.currentTimeMillis();
    }

    public long screenOpenedAtMs() {
        return screenOpenedAtMs;
    }

    public MotionTracker motion() {
        return motion;
    }

    public String editingHudId() {
        return editingHudId;
    }

    public boolean isEditingHud() {
        return editingHudId != null;
    }

    public void setEditingHud(String hudId, int baseOffsetX, int baseOffsetY) {
        this.editingHudId = hudId;
        this.editBaseOffsetX = baseOffsetX;
        this.editBaseOffsetY = baseOffsetY;
    }

    public void clearEditingHud() {
        this.editingHudId = null;
        this.editBaseOffsetX = 0;
        this.editBaseOffsetY = 0;
    }

    public int editBaseOffsetX() {
        return editBaseOffsetX;
    }

    public int editBaseOffsetY() {
        return editBaseOffsetY;
    }

    public boolean isCapturingLook() {
        return activeScreen != null || editingHudId != null;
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
        return prefs.sensitivity();
    }

    public void setSensitivity(double sensitivity) {
        prefs.setSensitivity(sensitivity);
    }

    public String lastHoveredButtonId() {
        return lastHoveredButtonId;
    }

    public void setLastHoveredButtonId(String lastHoveredButtonId) {
        this.lastHoveredButtonId = lastHoveredButtonId;
    }

    public void recordButtonClick(String buttonId) {
        this.lastClickedButtonId = buttonId;
        this.lastClickedAtMs = System.currentTimeMillis();
    }

    public String activeClickedButtonId(long nowMs) {
        if (lastClickedButtonId == null) {
            return null;
        }
        if (nowMs - lastClickedAtMs <= 140L) {
            return lastClickedButtonId;
        }
        return null;
    }

    public int scrollOffset() {
        return scrollOffset;
    }

    public void setScrollOffset(int scrollOffset) {
        this.scrollOffset = Math.max(0, scrollOffset);
        this.variables.put("_scroll", String.valueOf(this.scrollOffset));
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
