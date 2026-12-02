package dev.atui.bedrock;

import dev.atui.config.AtUiConfig;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.render.RichTextParser;
import dev.atui.text.PlaceholderEngine;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Zero-hard-dependency Bedrock Edition bridge via runtime reflection against
 * Floodgate ({@code org.geysermc.floodgate.api.FloodgateApi}) and Cumulus Forms
 * ({@code SimpleForm} / {@code CustomForm}). Automatically translates Java atUI screens
 * and text inputs into native Bedrock touch/controller Forms when Floodgate is present.
 */
public final class BedrockBridge {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final Plugin plugin;
    private final Logger logger;
    private final PlaceholderEngine placeholders;
    private final Supplier<AtUiConfig> configSupplier;

    private final Object floodgateApi;
    private final Method isFloodgatePlayerMethod;
    private final Method sendFormMethod;
    private final Predicate<UUID> overrideDetector;

    public BedrockBridge(
            Plugin plugin,
            Logger logger,
            PlaceholderEngine placeholders,
            Supplier<AtUiConfig> configSupplier
    ) {
        this(plugin, logger, placeholders, configSupplier, null);
    }

    BedrockBridge(
            Plugin plugin,
            Logger logger,
            PlaceholderEngine placeholders,
            Supplier<AtUiConfig> configSupplier,
            Predicate<UUID> overrideDetector
    ) {
        this.plugin = plugin;
        this.logger = logger;
        this.placeholders = placeholders;
        this.configSupplier = configSupplier;
        this.overrideDetector = overrideDetector;

        Object api = null;
        Method isBedrock = null;
        Method sendForm = null;
        try {
            Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            api = apiClass.getMethod("getInstance").invoke(null);
            isBedrock = apiClass.getMethod("isFloodgatePlayer", UUID.class);
            Class<?> formClass = Class.forName("org.geysermc.cumulus.form.Form");
            sendForm = apiClass.getMethod("sendForm", UUID.class, formClass);
        } catch (Throwable ignored) {
            // Floodgate/Cumulus not installed; bridge remains cleanly dormant
        }
        this.floodgateApi = api;
        this.isFloodgatePlayerMethod = isBedrock;
        this.sendFormMethod = sendForm;
    }

    public boolean isFloodgateHooked() {
        return floodgateApi != null && isFloodgatePlayerMethod != null;
    }

    public boolean isBedrockPlayer(UUID playerId) {
        if (playerId == null || !configSupplier.get().bedrock().enabled()) {
            return false;
        }
        if (overrideDetector != null) {
            return overrideDetector.test(playerId);
        }
        if (!isFloodgateHooked()) {
            return false;
        }
        try {
            Object res = isFloodgatePlayerMethod.invoke(floodgateApi, playerId);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Translates a declarative {@link UiPage} into a native Bedrock Cumulus {@code SimpleForm}
     * with resolved text content and clickable buttons.
     */
    public boolean openScreenAsForm(
            Player player,
            UiPage page,
            Map<String, String> vars,
            BiConsumer<Player, UiElement.ButtonElement> onButtonClick
    ) {
        if (!isFloodgateHooked() || sendFormMethod == null) {
            return false;
        }
        try {
            List<UiElement.ButtonElement> visibleButtons = new ArrayList<>();
            StringBuilder content = new StringBuilder();

            for (UiElement elem : page.elements()) {
                if (!placeholders.evaluateCondition(elem.visibleIf(), player, vars)) {
                    continue;
                }
                if (elem instanceof UiElement.TextElement t) {
                    String line = RichTextParser.toPlainDisplay(placeholders.resolve(t.text(), player, vars)).trim();
                    if (!line.isEmpty()) {
                        if (!content.isEmpty()) content.append('\n');
                        content.append(line);
                    }
                } else if (elem instanceof UiElement.ButtonElement btn) {
                    visibleButtons.add(btn);
                }
            }

            Class<?> simpleFormClass = Class.forName("org.geysermc.cumulus.form.SimpleForm");
            Object builder = simpleFormClass.getMethod("builder").invoke(null);
            Class<?> builderClass = builder.getClass();

            String title = RichTextParser.toPlainDisplay(placeholders.resolve(page.title(), player, vars));
            builderClass.getMethod("title", String.class).invoke(builder, title);
            if (!content.isEmpty()) {
                builderClass.getMethod("content", String.class).invoke(builder, content.toString());
            }

            Method addButton = builderClass.getMethod("button", String.class);
            for (UiElement.ButtonElement btn : visibleButtons) {
                String label = RichTextParser.toPlainDisplay(placeholders.resolve(btn.label(), player, vars));
                addButton.invoke(builder, label.isEmpty() ? btn.id() : label);
            }

            Consumer<Object> handler = response -> {
                try {
                    int idx = (Integer) response.getClass().getMethod("clickedButtonId").invoke(response);
                    if (idx >= 0 && idx < visibleButtons.size()) {
                        UiElement.ButtonElement clicked = visibleButtons.get(idx);
                        if (plugin != null) {
                            player.getScheduler().run(plugin, task -> {
                                if (player.isOnline()) {
                                    onButtonClick.accept(player, clicked);
                                }
                            }, null);
                        } else {
                            onButtonClick.accept(player, clicked);
                        }
                    }
                } catch (Throwable ex) {
                    logger.warning("Bedrock SimpleForm click dispatch error: " + ex.getMessage());
                }
            };

            builderClass.getMethod("validResultHandler", Consumer.class).invoke(builder, handler);
            Object form = builderClass.getMethod("build").invoke(builder);
            sendFormMethod.invoke(floodgateApi, player.getUniqueId(), form);
            return true;
        } catch (Throwable ex) {
            logger.warning("Failed to open Bedrock SimpleForm for '" + page.id() + "': " + ex.getMessage());
            return false;
        }
    }

    /**
     * Translates an {@code [input]} prompt into a native Bedrock Cumulus {@code CustomForm}.
     */
    public boolean openTextInputForm(
            Player player,
            String title,
            String label,
            String initialValue,
            Consumer<String> onSubmit
    ) {
        if (!isFloodgateHooked() || sendFormMethod == null) {
            return false;
        }
        try {
            Class<?> customFormClass = Class.forName("org.geysermc.cumulus.form.CustomForm");
            Object builder = customFormClass.getMethod("builder").invoke(null);
            Class<?> builderClass = builder.getClass();

            builderClass.getMethod("title", String.class).invoke(builder, stripMiniMessage(title, "Nhập văn bản"));
            builderClass.getMethod("input", String.class, String.class, String.class)
                    .invoke(builder, stripMiniMessage(label, "Nội dung:"), "", initialValue == null ? "" : initialValue);

            Consumer<Object> handler = response -> {
                try {
                    String text = (String) response.getClass().getMethod("asInput", int.class).invoke(response, 0);
                    String submitted = text == null ? "" : text;
                    if (plugin != null) {
                        player.getScheduler().run(plugin, task -> {
                            if (player.isOnline() && onSubmit != null) {
                                onSubmit.accept(submitted);
                            }
                        }, null);
                    } else if (onSubmit != null) {
                        onSubmit.accept(submitted);
                    }
                } catch (Throwable ex) {
                    logger.warning("Bedrock CustomForm input error: " + ex.getMessage());
                }
            };

            builderClass.getMethod("validResultHandler", Consumer.class).invoke(builder, handler);
            Object form = builderClass.getMethod("build").invoke(builder);
            sendFormMethod.invoke(floodgateApi, player.getUniqueId(), form);
            return true;
        } catch (Throwable ex) {
            logger.warning("Failed to open Bedrock CustomForm: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Translates a {@code [confirm]} prompt into a native Bedrock Cumulus {@code ModalForm}.
     */
    public boolean openConfirmForm(
            Player player,
            String title,
            String content,
            String yesLabel,
            String noLabel,
            Runnable onConfirm
    ) {
        if (!isFloodgateHooked() || sendFormMethod == null) {
            return false;
        }
        try {
            Class<?> modalFormClass = Class.forName("org.geysermc.cumulus.form.ModalForm");
            Object builder = modalFormClass.getMethod("builder").invoke(null);
            Class<?> builderClass = builder.getClass();

            builderClass.getMethod("title", String.class).invoke(builder, stripMiniMessage(title, "Xác nhận"));
            builderClass.getMethod("content", String.class).invoke(builder, stripMiniMessage(content, "Bạn có chắc chắn muốn thực hiện?"));
            builderClass.getMethod("button1", String.class).invoke(builder, stripMiniMessage(yesLabel, "Đồng ý"));
            builderClass.getMethod("button2", String.class).invoke(builder, stripMiniMessage(noLabel, "Hủy"));

            Consumer<Object> handler = response -> {
                try {
                    boolean clickedYes = Boolean.TRUE.equals(response.getClass().getMethod("clickedFirst").invoke(response));
                    if (clickedYes && onConfirm != null) {
                        if (plugin != null) {
                            player.getScheduler().run(plugin, task -> {
                                if (player.isOnline()) {
                                    onConfirm.run();
                                }
                            }, null);
                        } else {
                            onConfirm.run();
                        }
                    }
                } catch (Throwable ex) {
                    logger.warning("Bedrock ModalForm response error: " + ex.getMessage());
                }
            };

            builderClass.getMethod("validResultHandler", Consumer.class).invoke(builder, handler);
            Object form = builderClass.getMethod("build").invoke(builder);
            sendFormMethod.invoke(floodgateApi, player.getUniqueId(), form);
            return true;
        } catch (Throwable ex) {
            logger.warning("Failed to open Bedrock ModalForm: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Builds a clean single-line ActionBar summary for active HUDs on Bedrock clients
     * so they receive live values without broken Java PUA bitmap characters.
     */
    public String buildHudFallbackSummary(Player player, List<UiPage> activeHuds, Map<String, String> vars) {
        List<String> parts = new ArrayList<>();
        for (UiPage hud : activeHuds) {
            for (UiElement elem : hud.elements()) {
                if (parts.size() >= 5) break;
                if (elem instanceof UiElement.TextElement t
                        && placeholders.evaluateCondition(t.visibleIf(), player, vars)) {
                    String resolved = RichTextParser.toPlainDisplay(placeholders.resolve(t.text(), player, vars)).trim();
                    if (!resolved.isEmpty() && resolved.length() <= 36) {
                        parts.add(resolved);
                    }
                }
            }
        }
        return String.join("  •  ", parts);
    }

    private static String stripMiniMessage(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return PLAIN.serialize(MINI.deserialize(raw));
    }
}
