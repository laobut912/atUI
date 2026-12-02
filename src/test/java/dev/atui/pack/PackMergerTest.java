package dev.atui.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageMode;
import dev.atui.model.TextAlign;
import dev.atui.model.UiColor;
import dev.atui.model.UiElement;
import dev.atui.model.UiPage;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackMergerTest {

    @Test
    void smartMergesExternalPackFontsOverlaysAndCustomAssets(@TempDir Path tempDir) throws Exception {
        Logger logger = Logger.getLogger("PackMergerTest");
        Path dataDir = tempDir.resolve("atUI");
        Path mergeDir = dataDir.resolve("merge-packs");
        Files.createDirectories(mergeDir);

        // Create a mock third-party pack (e.g. Nexo/custom pack) with custom model, overlay, and shared font
        Path extZip = mergeDir.resolve("custom_nexo.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(extZip))) {
            writeEntry(zos, "pack.mcmeta", """
                    {
                      "pack": { "description": "External Pack", "min_format": 46, "max_format": 97 },
                      "overlays": { "entries": [ { "directory": "nexo_overlay", "min_format": 84, "max_format": 97 } ] }
                    }
                    """);
            writeEntry(zos, "assets/nexo/models/item/ruby_sword.json", "{\"parent\":\"minecraft:item/handheld\"}");
            writeEntry(zos, "assets/atui/font/ui.json", """
                    { "providers": [ { "type": "space", "advances": { "x": 4 } } ] }
                    """);
        }

        AtUiConfig config = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(false, "127.0.0.1", 8192, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 4, 8, 16),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true),
                new AtUiConfig.PackMergeConfig(true, false, List.of()),
                AtUiConfig.WorldScreenConfig.DEFAULT
        );

        UiPage hud = new UiPage(
                "merge_hud", "Merge HUD", PageMode.HUD, true, null, 10, 480, 270, true, false,
                List.of(
                        new UiElement.PanelElement("card", 10, 10, 80, 30, 1, null,
                                UiColor.DARK_CARD, null, UiColor.ACCENT_BLUE, 1, 4, false),
                        new UiElement.TextElement("lbl", 16, 16, 68, 8, 2, null,
                                "Merged!", "SansSerif", 8, TextAlign.LEFT, UiColor.WHITE, false, true)
                )
        );

        ResourcePackBuilder builder = new ResourcePackBuilder(logger, dataDir);
        BuiltPack pack = builder.build(config, List.of(hud));

        assertEquals(1, pack.mergeReport().mergedSources().size());
        assertEquals(3, pack.mergeReport().importedEntries());
        assertTrue(pack.mergeReport().mergedJsonFiles() >= 2, "Expected pack.mcmeta and ui.json to smart-merge");

        Map<String, String> textEntries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(pack.zipBytes()))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                if (ze.getName().endsWith(".json") || ze.getName().equals("pack.mcmeta")) {
                    textEntries.put(ze.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }

        // External custom model preserved
        assertNotNull(textEntries.get("assets/nexo/models/item/ruby_sword.json"));

        // Shared font providers concatenated instead of clobbered
        JsonObject uiFont = JsonParser.parseString(textEntries.get("assets/atui/font/ui.json")).getAsJsonObject();
        assertTrue(uiFont.getAsJsonArray("providers").size() >= 2);

        // pack.mcmeta preserved external overlays & expanded format range
        JsonObject mcmeta = JsonParser.parseString(textEntries.get("pack.mcmeta")).getAsJsonObject();
        assertEquals(46, mcmeta.getAsJsonObject("pack").get("min_format").getAsInt());
        assertEquals(120, mcmeta.getAsJsonObject("pack").get("max_format").getAsInt());
        assertEquals(1, mcmeta.getAsJsonObject("overlays").getAsJsonArray("entries").size());
    }

    private static void writeEntry(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
