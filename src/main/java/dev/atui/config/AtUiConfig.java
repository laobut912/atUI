package dev.atui.config;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;

/**
 * Typed runtime configuration loaded from {@code config.yml}.
 */
public record AtUiConfig(
        PackConfig pack,
        RenderingConfig rendering,
        CursorConfig cursor,
        DebugConfig debug,
        EditorConfig editor,
        PackMergeConfig packMerge,
        WorldScreenConfig worldScreens,
        VelocityConfig velocity,
        BedrockConfig bedrock,
        EconomyConfig economy
) {

    public AtUiConfig(
            PackConfig pack,
            RenderingConfig rendering,
            CursorConfig cursor,
            DebugConfig debug,
            EditorConfig editor
    ) {
        this(pack, rendering, cursor, debug, editor,
                PackMergeConfig.DEFAULT, WorldScreenConfig.DEFAULT, VelocityConfig.DEFAULT, BedrockConfig.DEFAULT, EconomyConfig.DEFAULT);
    }

    public AtUiConfig(
            PackConfig pack,
            RenderingConfig rendering,
            CursorConfig cursor,
            DebugConfig debug,
            EditorConfig editor,
            PackMergeConfig packMerge,
            WorldScreenConfig worldScreens
    ) {
        this(pack, rendering, cursor, debug, editor, packMerge, worldScreens, VelocityConfig.DEFAULT, BedrockConfig.DEFAULT, EconomyConfig.DEFAULT);
    }

    public AtUiConfig(
            PackConfig pack,
            RenderingConfig rendering,
            CursorConfig cursor,
            DebugConfig debug,
            EditorConfig editor,
            PackMergeConfig packMerge,
            WorldScreenConfig worldScreens,
            VelocityConfig velocity,
            BedrockConfig bedrock
    ) {
        this(pack, rendering, cursor, debug, editor, packMerge, worldScreens, velocity, bedrock, EconomyConfig.DEFAULT);
    }

    public record PackConfig(
            boolean autoBuild,
            boolean sendOnJoin,
            boolean required,
            String prompt,
            SelfHostConfig selfHost,
            String externalUrl
    ) {}

    public record SelfHostConfig(
            boolean enabled,
            String bindAddress,
            int port,
            String publicHost,
            String publicUrlOverride
    ) {
        public String resolveBaseUrl() {
            return resolveBaseUrl(null);
        }

        public String resolveBaseUrl(String detectedPlayerHost) {
            if (publicUrlOverride != null && !publicUrlOverride.isBlank()) {
                String trimmed = publicUrlOverride.trim();
                return trimmed.endsWith("/")
                        ? trimmed.substring(0, trimmed.length() - 1)
                        : trimmed;
            }
            String effectiveHost = resolveEffectiveHost(publicHost, detectedPlayerHost);
            return "http://" + effectiveHost + ":" + port;
        }

        public static String resolveEffectiveHost(String configuredHost, String detectedPlayerHost) {
            String cleanDetected = sanitizeDetectedHost(detectedPlayerHost);
            String cfg = configuredHost == null ? "" : configuredHost.trim();
            boolean useAuto = cfg.isEmpty()
                    || cfg.equalsIgnoreCase("auto")
                    || cfg.equals("0.0.0.0")
                    || cfg.equals("::")
                    || ((cfg.equals("127.0.0.1") || cfg.equalsIgnoreCase("localhost")) && cleanDetected != null);

            if (useAuto) {
                return cleanDetected != null ? cleanDetected : "127.0.0.1";
            }
            String cleanConfigured = sanitizeDetectedHost(cfg);
            return cleanConfigured != null ? cleanConfigured : "127.0.0.1";
        }

        public static String sanitizeDetectedHost(String raw) {
            if (raw == null) {
                return null;
            }
            String h = raw.trim();
            int nullIdx = h.indexOf('\0');
            if (nullIdx >= 0) {
                h = h.substring(0, nullIdx).trim();
            }
            while (h.endsWith(".")) {
                h = h.substring(0, h.length() - 1);
            }
            if (h.startsWith("[") && h.endsWith("]") && h.length() > 2) {
                h = h.substring(1, h.length() - 1);
            }
            if (h.isEmpty() || h.equals("0.0.0.0") || h.equals("::")) {
                return null;
            }
            if (h.equalsIgnoreCase("localhost") || h.equals("::1") || h.equals("0:0:0:0:0:0:0:1")) {
                return "127.0.0.1";
            }
            if (h.indexOf(':') >= 0) {
                return "[" + h + "]";
            }
            return h;
        }
    }

    public record RenderingConfig(
            BossBar.Color bossBarColor,
            int canvasWidth,
            int canvasHeight,
            int anchorYOffset,
            String defaultFont,
            int cursorYStep,
            int hudYStep,
            int hudYRange,
            double screenScale,
            double hudScale
    ) {
        public RenderingConfig(
                BossBar.Color bossBarColor,
                int canvasWidth,
                int canvasHeight,
                int anchorYOffset,
                String defaultFont,
                int cursorYStep,
                int hudYStep,
                int hudYRange
        ) {
            this(bossBarColor, canvasWidth, canvasHeight, anchorYOffset, defaultFont,
                    cursorYStep, hudYStep, hudYRange, 1.0, 1.0);
        }

        public double scaleFor(dev.atui.model.PageMode mode) {
            return mode == dev.atui.model.PageMode.SCREEN ? screenScale : hudScale;
        }
    }

    public record CursorConfig(
            double defaultSensitivity,
            double yawSpanDegrees,
            double pitchSpanDegrees,
            String hoverSound,
            float hoverSoundPitch,
            String clickSound,
            float clickSoundPitch,
            int screenRefreshTicks
    ) {}

    public record DebugConfig(
            boolean logPackStats,
            boolean logInteractions
    ) {}

    public record EditorConfig(
            boolean enabled,
            int tokenTtlMinutes,
            boolean allowImageUpload
    ) {}

    public record PackMergeConfig(
            boolean enabled,
            boolean autoDetectPlugins,
            List<String> extraZips
    ) {
        public static final PackMergeConfig DEFAULT = new PackMergeConfig(true, true, List.of());
    }

    public record WorldScreenConfig(
            int refreshTicks,
            float viewRange
    ) {
        public static final WorldScreenConfig DEFAULT = new WorldScreenConfig(20, 1.0f);
    }

    public record VelocityConfig(
            boolean enabled,
            String proxyUrl,
            String secret,
            String serverName
    ) {
        public static final VelocityConfig DEFAULT = new VelocityConfig(false, "http://127.0.0.1:8195", "", "backend");

        public String normalizedProxyUrl() {
            if (proxyUrl == null) return "";
            String t = proxyUrl.trim();
            return t.endsWith("/") ? t.substring(0, t.length() - 1) : t;
        }
    }

    public record BedrockConfig(
            boolean enabled,
            boolean skipJavaPack,
            boolean hudActionbarFallback
    ) {
        public static final BedrockConfig DEFAULT = new BedrockConfig(true, true, true);
    }

    public record EconomyConfig(
            boolean fallbackWallet,
            double startingBalance,
            String currencyName
    ) {
        public static final EconomyConfig DEFAULT = new EconomyConfig(true, 2500.0, "Xu");
    }

    public static AtUiConfig from(FileConfiguration cfg) {
        SelfHostConfig selfHost = new SelfHostConfig(
                cfg.getBoolean("resource-pack.self-host.enabled", true),
                cfg.getString("resource-pack.self-host.bind-address", "0.0.0.0"),
                clamp(cfg.getInt("resource-pack.self-host.port", 8192), 1, 65535),
                cfg.getString("resource-pack.self-host.public-host", "auto"),
                cfg.getString("resource-pack.self-host.public-url-override", "")
        );

        PackConfig pack = new PackConfig(
                cfg.getBoolean("resource-pack.auto-build", true),
                cfg.getBoolean("resource-pack.send-on-join", true),
                cfg.getBoolean("resource-pack.required", false),
                cfg.getString("resource-pack.prompt", "<aqua><bold>atUI</bold></aqua> <gray>Resource Pack</gray>"),
                selfHost,
                cfg.getString("resource-pack.external-url", "")
        );

        RenderingConfig rendering = new RenderingConfig(
                parseBossBarColor(cfg.getString("rendering.bossbar-color", "WHITE")),
                clamp(cfg.getInt("rendering.canvas-width", 480), 160, 1920),
                clamp(cfg.getInt("rendering.canvas-height", 270), 90, 1080),
                cfg.getInt("rendering.anchor-y-offset", 12),
                cfg.getString("rendering.default-font", "bevietnam"),
                clamp(cfg.getInt("rendering.cursor-y-step", 1), 1, 8),
                clamp(cfg.getInt("rendering.hud-y-step", 8), 2, 16),
                clamp(cfg.getInt("rendering.hud-y-range", 48), 0, 128),
                clampDouble(cfg.getDouble("rendering.screen-scale", 0.72), 0.45, 1.25),
                clampDouble(cfg.getDouble("rendering.hud-scale", 1.0), 0.50, 1.25)
        );

        CursorConfig cursor = new CursorConfig(
                clampDouble(cfg.getDouble("cursor.default-sensitivity", 1.0), 0.2, 3.0),
                clampDouble(cfg.getDouble("cursor.yaw-span-degrees", 40.0), 12.0, 140.0),
                clampDouble(cfg.getDouble("cursor.pitch-span-degrees", 24.0), 8.0, 90.0),
                cfg.getString("cursor.hover-sound", "minecraft:ui.button.click"),
                (float) clampDouble(cfg.getDouble("cursor.hover-sound-pitch", 1.8), 0.5, 2.0),
                cfg.getString("cursor.click-sound", "minecraft:ui.button.click"),
                (float) clampDouble(cfg.getDouble("cursor.click-sound-pitch", 1.15), 0.5, 2.0),
                clamp(cfg.getInt("cursor.screen-refresh-ticks", 1), 1, 20)
        );

        DebugConfig debug = new DebugConfig(
                cfg.getBoolean("debug.log-pack-stats", true),
                cfg.getBoolean("debug.log-interactions", false)
        );

        EditorConfig editor = new EditorConfig(
                cfg.getBoolean("web-editor.enabled", true),
                clamp(cfg.getInt("web-editor.token-ttl-minutes", 30), 1, 1440),
                cfg.getBoolean("web-editor.allow-image-upload", true)
        );

        PackMergeConfig packMerge = new PackMergeConfig(
                cfg.getBoolean("pack-merge.enabled", true),
                cfg.getBoolean("pack-merge.auto-detect-plugins", true),
                List.copyOf(cfg.getStringList("pack-merge.extra-zips"))
        );

        WorldScreenConfig worldScreens = new WorldScreenConfig(
                clamp(cfg.getInt("world-screens.refresh-ticks", 20), 2, 200),
                (float) clampDouble(cfg.getDouble("world-screens.view-range", 1.0), 0.25, 4.0)
        );

        VelocityConfig velocity = new VelocityConfig(
                cfg.getBoolean("velocity.enabled", false),
                cfg.getString("velocity.proxy-url", "http://127.0.0.1:8195"),
                cfg.getString("velocity.secret", ""),
                cfg.getString("velocity.server-name", "survival")
        );

        BedrockConfig bedrock = new BedrockConfig(
                cfg.getBoolean("bedrock.enabled", true),
                cfg.getBoolean("bedrock.skip-java-pack", true),
                cfg.getBoolean("bedrock.hud-actionbar-fallback", true)
        );

        EconomyConfig economy = new EconomyConfig(
                cfg.getBoolean("economy.fallback-wallet", true),
                Math.max(0.0, cfg.getDouble("economy.starting-balance", 2500.0)),
                cfg.getString("economy.currency-name", "Xu")
        );

        return new AtUiConfig(pack, rendering, cursor, debug, editor, packMerge, worldScreens, velocity, bedrock, economy);
    }

    private static BossBar.Color parseBossBarColor(String raw) {
        if (raw == null || raw.isBlank()) {
            return BossBar.Color.WHITE;
        }
        try {
            return BossBar.Color.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return BossBar.Color.WHITE;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
