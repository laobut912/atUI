package dev.atui.action;

import dev.atui.bedrock.BedrockBridge;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * Opens native Minecraft 26.1+ text input dialogs using Paper's Dialogs API
 * without requiring fake Anvil windows or chat interception.
 */
public final class DialogInputService {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final String INPUT_KEY = "value";

    private final Plugin plugin;
    private BedrockBridge bedrockBridge;

    public DialogInputService(Plugin plugin) {
        this.plugin = plugin;
    }

    public void attachBedrockBridge(BedrockBridge bedrockBridge) {
        this.bedrockBridge = bedrockBridge;
    }

    public void promptTextInput(
            Player player,
            String title,
            String label,
            String initialValue,
            Consumer<String> onSubmit
    ) {
        if (bedrockBridge != null && bedrockBridge.isBedrockPlayer(player.getUniqueId())
                && bedrockBridge.openTextInputForm(player, title, label, initialValue, onSubmit)) {
            return;
        }
        Component titleComp = MINI.deserialize(title == null || title.isBlank() ? "<aqua>Nhập văn bản</aqua>" : title);
        Component labelComp = MINI.deserialize(label == null || label.isBlank() ? "<gray>Nội dung:</gray>" : label);
        String initial = initialValue == null ? "" : initialValue;

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(titleComp)
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .inputs(List.of(
                                DialogInput.text(INPUT_KEY, labelComp)
                                        .width(260)
                                        .initial(initial)
                                        .maxLength(256)
                                        .build()
                        ))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(MINI.deserialize("<green><bold>Xác nhận</bold></green>"))
                                .width(120)
                                .action(DialogAction.customClick((view, audience) -> {
                                    String raw = view.getText(INPUT_KEY);
                                    String submitted = raw == null ? "" : raw;
                                    player.getScheduler().run(plugin, task -> {
                                        if (player.isOnline() && onSubmit != null) {
                                            onSubmit.accept(submitted);
                                        }
                                    }, null);
                                }, ClickCallback.Options.builder()
                                        .uses(1)
                                        .lifetime(Duration.ofMinutes(5))
                                        .build()))
                                .build(),
                        ActionButton.builder(MINI.deserialize("<gray>Hủy</gray>"))
                                .width(120)
                                .build()
                ))
        );

        player.showDialog(dialog);
    }

    public void promptConfirm(
            Player player,
            String title,
            String content,
            String yesLabel,
            String noLabel,
            Runnable onConfirm
    ) {
        if (bedrockBridge != null && bedrockBridge.isBedrockPlayer(player.getUniqueId())
                && bedrockBridge.openConfirmForm(player, title, content, yesLabel, noLabel, onConfirm)) {
            return;
        }
        Component titleComp = MINI.deserialize(title == null || title.isBlank() ? "<aqua>Xác nhận</aqua>" : title);
        Component bodyComp = MINI.deserialize(content == null || content.isBlank() ? "<gray>Bạn có chắc chắn muốn thực hiện?</gray>" : content);
        Component yesComp = MINI.deserialize(yesLabel == null || yesLabel.isBlank() ? "<green><bold>Đồng ý</bold></green>" : yesLabel);
        Component noComp = MINI.deserialize(noLabel == null || noLabel.isBlank() ? "<gray>Hủy</gray>" : noLabel);

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(titleComp)
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(bodyComp)))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(yesComp)
                                .width(120)
                                .action(DialogAction.customClick((view, audience) -> player.getScheduler().run(plugin, task -> {
                                    if (player.isOnline() && onConfirm != null) {
                                        onConfirm.run();
                                    }
                                }, null), ClickCallback.Options.builder()
                                        .uses(1)
                                        .lifetime(Duration.ofMinutes(5))
                                        .build()))
                                .build(),
                        ActionButton.builder(noComp)
                                .width(120)
                                .build()
                ))
        );

        player.showDialog(dialog);
    }
}
