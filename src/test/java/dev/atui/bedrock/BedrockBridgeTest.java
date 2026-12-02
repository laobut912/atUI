package dev.atui.bedrock;

import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import dev.atui.text.PlaceholderEngine;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class BedrockBridgeTest {

    private static AtUiConfig configWithBedrock(boolean enabled, boolean skipPack, boolean actionbar) {
        return new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "",
                        new AtUiConfig.SelfHostConfig(true, "0.0.0.0", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 0, "default", 4, 8, 96),
                new AtUiConfig.CursorConfig(1.0, 48.0, 28.0, "ui.button.click", 1.5f, "ui.button.click", 1.0f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 60, true),
                AtUiConfig.PackMergeConfig.DEFAULT,
                AtUiConfig.WorldScreenConfig.DEFAULT,
                AtUiConfig.VelocityConfig.DEFAULT,
                new AtUiConfig.BedrockConfig(enabled, skipPack, actionbar)
        );
    }

    @Test
    void respectsConfigToggleAndDormantWhenFloodgateMissing() {
        UUID bedrockUuid = UUID.randomUUID();
        UUID javaUuid = UUID.randomUUID();

        BedrockBridge enabledBridge = new BedrockBridge(
                null,
                Logger.getAnonymousLogger(),
                new PlaceholderEngine(),
                () -> configWithBedrock(true, true, true),
                id -> id.equals(bedrockUuid)
        );
        assertFalse(enabledBridge.isFloodgateHooked());
        assertTrue(enabledBridge.isBedrockPlayer(bedrockUuid));
        assertFalse(enabledBridge.isBedrockPlayer(javaUuid));

        BedrockBridge disabledBridge = new BedrockBridge(
                null,
                Logger.getAnonymousLogger(),
                new PlaceholderEngine(),
                () -> configWithBedrock(false, true, true),
                id -> true
        );
        assertFalse(disabledBridge.isBedrockPlayer(bedrockUuid));
    }

    @Test
    void buildsCleanActionBarHudFallbackSummary() {
        BedrockBridge bridge = new BedrockBridge(
                null,
                Logger.getAnonymousLogger(),
                new PlaceholderEngine(),
                () -> configWithBedrock(true, true, true),
                id -> true
        );

        UiPage hud = new UiPage(
                "status",
                "Status",
                PageMode.HUD,
                true,
                null,
                10,
                480,
                270,
                true,
                false,
                List.of(
                        new UiElement.TextElement("t1", 0, 0, 100, 8, 1, null,
                                "Vàng: %var_gold%", "default", 8, TextAlign.LEFT, UiColor.WHITE, false, false),
                        new UiElement.TextElement("t2", 0, 12, 100, 8, 2, "%var_show% == yes",
                                "Hạng: %var_rank%", "default", 8, TextAlign.LEFT, UiColor.WHITE, false, false),
                        new UiElement.TextElement("t3", 0, 24, 100, 8, 3, "%var_show% == no",
                                "Ẩn đi", "default", 8, TextAlign.LEFT, UiColor.WHITE, false, false)
                )
        );

        String summary = bridge.buildHudFallbackSummary(
                null,
                List.of(hud),
                Map.of("gold", "1,250", "rank", "VIP", "show", "yes")
        );
        assertEquals("Vàng: 1,250  •  Hạng: VIP", summary);
    }
}
