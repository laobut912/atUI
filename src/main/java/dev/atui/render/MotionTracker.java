package dev.atui.render;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-player smooth motion interpolation:
 * <ul>
 *   <li>Exponential ease-out interpolation for progress bars (smooth health/XP/mana glide).</li>
 *   <li>RPG trailing damage bar with a 180ms hit-stop before easing downward behind the primary bar.</li>
 *   <li>180ms ease-out-cubic screen slide-in offset when opening Liquid Glass screens.</li>
 * </ul>
 */
public final class MotionTracker {

    private static final long HIT_HOLD_MS = 180L;
    private static final long SLIDE_IN_MS = 220L;
    private static final double SLIDE_IN_PX = 16.0;
    private static final double SPRING_ZETA = 0.72;
    private static final double SPRING_OMEGA = 26.0;
    private static final double EPSILON = 0.004;

    public record BarMotion(double displayRatio, double trailRatio, boolean animating) {}

    private static final class BarState {
        double display;
        double trail;
        double lastTarget;
        long lastMs;
        long holdUntilMs;
        boolean animating;

        BarState(double initial, long nowMs) {
            this.display = initial;
            this.trail = initial;
            this.lastTarget = initial;
            this.lastMs = nowMs;
            this.holdUntilMs = 0L;
            this.animating = false;
        }
    }

    private final Map<String, BarState> bars = new ConcurrentHashMap<>();

    public BarMotion sampleProgress(String barKey, double rawTargetRatio, long nowMs) {
        double target = Math.max(0.0, Math.min(1.0, rawTargetRatio));
        BarState state = bars.get(barKey);
        if (state == null) {
            state = new BarState(target, nowMs);
            bars.put(barKey, state);
            return new BarMotion(target, target, false);
        }

        synchronized (state) {
            double dt = Math.max(0.0, Math.min(0.25, (nowMs - state.lastMs) / 1000.0));
            state.lastMs = nowMs;

            // Detect fresh damage drop -> trigger dramatic RPG hit-pause on trailing bar
            if (target < state.lastTarget - EPSILON && state.trail >= state.display) {
                state.holdUntilMs = nowMs + HIT_HOLD_MS;
            }
            state.lastTarget = target;

            // Smooth primary bar lerp
            if (Math.abs(target - state.display) < EPSILON) {
                state.display = target;
            } else if (dt > 0.0) {
                double alpha = 1.0 - Math.exp(-dt * 14.0);
                state.display += (target - state.display) * alpha;
                if (Math.abs(target - state.display) < EPSILON) {
                    state.display = target;
                }
            }

            // Trailing damage bar follows downward after brief hit-pause; snaps upward on heal
            if (state.display >= state.trail) {
                state.trail = state.display;
            } else if (nowMs >= state.holdUntilMs && dt > 0.0) {
                double trailAlpha = 1.0 - Math.exp(-dt * 3.8);
                state.trail += (state.display - state.trail) * trailAlpha;
                if (state.trail - state.display < EPSILON) {
                    state.trail = state.display;
                }
            }

            state.animating = Math.abs(target - state.display) >= EPSILON
                    || (state.trail - state.display) >= EPSILON;
            return new BarMotion(state.display, state.trail, state.animating);
        }
    }

    public boolean hasActiveAnimations() {
        for (BarState s : bars.values()) {
            if (s.animating) {
                return true;
            }
        }
        return false;
    }

    public void reset() {
        bars.clear();
    }

    /**
     * Computes an iOS-style lightly underdamped Spring Physics horizontal offset (16px -&gt; subtle -1.5px
     * elastic overshoot -&gt; 0px over 220ms) when opening a Liquid Glass screen.
     */
    public static int computeSlideInOffsetX(long screenOpenedAtMs, long nowMs) {
        if (screenOpenedAtMs <= 0L) {
            return 0;
        }
        long elapsed = nowMs - screenOpenedAtMs;
        if (elapsed < 0L || elapsed >= SLIDE_IN_MS) {
            return 0;
        }
        double sec = elapsed / 1000.0;
        double omegaD = SPRING_OMEGA * Math.sqrt(1.0 - SPRING_ZETA * SPRING_ZETA);
        double envelope = Math.exp(-SPRING_ZETA * SPRING_OMEGA * sec);
        double displacement = envelope * (Math.cos(omegaD * sec)
                + (SPRING_ZETA / Math.sqrt(1.0 - SPRING_ZETA * SPRING_ZETA)) * Math.sin(omegaD * sec));
        return (int) Math.round(displacement * SLIDE_IN_PX);
    }

    /**
     * Evaluates an adaptive day/night light-level check to decide whether an {@code adaptive-glass}
     * HUD should render in Clear Light ({@code "default"}) or Clear Dark Crystal ({@code "dark"}).
     */
    public static boolean shouldUseDarkAdaptiveGlass(long worldTimeTicks, int skyLight, boolean alwaysDarkDimension) {
        if (alwaysDarkDimension) {
            return true;
        }
        long t = ((worldTimeTicks % 24000L) + 24000L) % 24000L;
        boolean nightOrDusk = t >= 12500L && t <= 23500L;
        boolean indoorsOrCave = skyLight < 8;
        return nightOrDusk || indoorsOrCave;
    }
}
