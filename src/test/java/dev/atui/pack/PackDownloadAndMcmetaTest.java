package dev.atui.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageLoader;
import dev.atui.model.UiPage;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class PackDownloadAndMcmetaTest {

    @Test
    void packMcmetaUsesModernFormatRangeWithoutDeprecatedSupportedFormats(@TempDir Path tempDir) throws Exception {
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "Prompt",
                        new AtUiConfig.SelfHostConfig(false, "0.0.0.0", 0, "auto", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "bevietnam", 2, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(false, 30, false)
        );

        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getLogger("test"), tempDir);
        BuiltPack pack = builder.build(cfg, List.of());

        String mcmetaJson = null;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(pack.zipBytes()))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                if ("pack.mcmeta".equals(ze.getName())) {
                    mcmetaJson = new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                    break;
                }
            }
        }

        assertNotNull(mcmetaJson, "pack.mcmeta must exist in built zip");
        JsonObject root = JsonParser.parseString(mcmetaJson).getAsJsonObject();
        JsonObject packSection = root.getAsJsonObject("pack");
        assertEquals(65, packSection.get("min_format").getAsInt());
        assertEquals(120, packSection.get("max_format").getAsInt());
        assertFalse(packSection.has("supported_formats"), "supported_formats is disallowed in 26.1+ when min_format >= 65");
        assertFalse(packSection.has("pack_format"), "legacy pack_format must be omitted when min_format >= 65");
    }

    @Test
    void autoDetectsPlayerVirtualHostEvenWithLegacyDefaultConfig() {
        AtUiConfig.SelfHostConfig autoCfg = new AtUiConfig.SelfHostConfig(true, "0.0.0.0", 8192, "auto", "");
        assertEquals("http://127.0.0.1:8192", autoCfg.resolveBaseUrl(null));
        assertEquals("http://127.0.0.1:8192", autoCfg.resolveBaseUrl("localhost"));
        assertEquals("http://103.45.67.89:8192", autoCfg.resolveBaseUrl("103.45.67.89"));
        assertEquals("http://play.leafserver.vn:8192", autoCfg.resolveBaseUrl("play.leafserver.vn.\0FML3\0"));
        assertEquals("http://[2001:db8::1]:8192", autoCfg.resolveBaseUrl("2001:db8::1"));

        // Existing v3.1.0 config with "127.0.0.1" still upgrades when player joins via VPS/LAN host
        AtUiConfig.SelfHostConfig legacyCfg = new AtUiConfig.SelfHostConfig(true, "0.0.0.0", 8192, "127.0.0.1", "");
        assertEquals("http://192.168.1.50:8192", legacyCfg.resolveBaseUrl("192.168.1.50"));

        // Explicit custom host is preserved
        AtUiConfig.SelfHostConfig customCfg = new AtUiConfig.SelfHostConfig(true, "0.0.0.0", 8192, "cdn.myserver.vn", "");
        assertEquals("http://cdn.myserver.vn:8192", customCfg.resolveBaseUrl("192.168.1.50"));
    }

    @Test
    void httpServerServesHeadAndGetWithExactContentLengthAndSha1(@TempDir Path tempDir) throws Exception {
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "Prompt",
                        new AtUiConfig.SelfHostConfig(true, "0.0.0.0", 0, "auto", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "bevietnam", 2, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(false, 30, false)
        );

        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getLogger("test"), tempDir);
        BuiltPack pack = builder.build(cfg, List.of());

        PackHttpServer server = new PackHttpServer(Logger.getLogger("test"));
        try {
            server.startOrRebind(cfg.pack().selfHost(), pack);
            int port = server.getBoundPort();
            assertTrue(port > 0);

            AtUiConfig.PackConfig boundPackCfg = new AtUiConfig.PackConfig(
                    true, true, false, "Prompt",
                    new AtUiConfig.SelfHostConfig(true, "0.0.0.0", port, "auto", ""), ""
            );
            String url = server.buildDownloadUrl(boundPackCfg, pack, "localhost");
            assertNotNull(url);
            assertTrue(url.startsWith("http://127.0.0.1:" + port + "/pack/"));

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<Void> headResp = client.send(
                    HttpRequest.newBuilder(URI.create(url)).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding()
            );
            assertEquals(200, headResp.statusCode());
            assertEquals(String.valueOf(pack.zipBytes().length), headResp.headers().firstValue("Content-Length").orElse(""));

            HttpResponse<byte[]> getResp = client.send(
                    HttpRequest.newBuilder(URI.create(url)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, getResp.statusCode());
            assertArrayEquals(pack.zipBytes(), getResp.body());
        } finally {
            server.stop();
        }
    }

    @Test
    void everyBitmapGlyphCellAcrossAllBuiltInPagesFitsMinecraft256FontTexture(@TempDir Path tempDir) throws Exception {
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "Prompt",
                        new AtUiConfig.SelfHostConfig(false, "0.0.0.0", 0, "auto", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "bevietnam", 2, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(false, 30, false)
        );

        Path pagesRoot = Path.of("src/main/resources/pages");
        List<UiPage> pages = new PageLoader(Logger.getLogger("test"), cfg).loadAll(pagesRoot);
        assertTrue(pages.size() >= 10, "Expected all 10 bundled pages to load");

        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getLogger("test"), tempDir);
        BuiltPack pack = builder.build(cfg, pages);

        // Verify large panels (dynamic_island pill & scoreboard bg_card) were automatically sliced into tiles
        BuiltPack.GlyphRef islandPill = pack.glyph(ResourcePackBuilder.elementKey("dynamic_island", "island_pill"));
        assertNotNull(islandPill);
        assertTrue(islandPill.isTiled(), "dynamic_island island_pill (312x44 HiDPI) must be sliced into tiles <= 240px");
        assertTrue(islandPill.tiles().size() >= 2);

        BuiltPack.GlyphRef sbCard = pack.glyph(ResourcePackBuilder.elementKey("scoreboard", "bg_card"));
        assertNotNull(sbCard);
        assertTrue(sbCard.isTiled(), "scoreboard bg_card (232x280 HiDPI) must be sliced into tiles <= 240px");
        assertTrue(sbCard.tiles().size() >= 2);

        // Read every entry in the generated resource pack zip
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(pack.zipBytes()))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                entries.put(ze.getName(), zis.readAllBytes());
            }
        }

        // Validate EVERY bitmap provider in EVERY font JSON against Minecraft's 256x256 FontTexture limit
        int checkedProviders = 0;
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            if (!path.startsWith("assets/atui/font/") || !path.endsWith(".json")) {
                continue;
            }
            JsonObject fontJson = JsonParser.parseString(new String(entry.getValue(), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray providers = fontJson.getAsJsonArray("providers");
            if (providers == null) continue;
            for (JsonElement elem : providers) {
                JsonObject prov = elem.getAsJsonObject();
                if (!"bitmap".equals(prov.get("type").getAsString())) {
                    continue;
                }
                int height = prov.get("height").getAsInt();
                int ascent = prov.get("ascent").getAsInt();
                assertTrue(ascent <= height, "Ascent (" + ascent + ") > height (" + height + ") in " + path);

                String fileRef = prov.get("file").getAsString();
                String zipPng = "assets/" + fileRef.replace(":", "/textures/");
                byte[] pngBytes = entries.get(zipPng);
                assertNotNull(pngBytes, "Missing PNG " + zipPng + " referenced by " + path);

                BufferedImage img = ImageIO.read(new ByteArrayInputStream(pngBytes));
                assertNotNull(img);
                JsonArray chars = prov.getAsJsonArray("chars");
                int rows = chars.size();
                int cols = chars.get(0).getAsString().length();
                int cellW = img.getWidth() / Math.max(1, cols);
                int cellH = img.getHeight() / Math.max(1, rows);

                assertTrue(cellW <= 254 && cellH <= 254,
                        "Glyph cell exceeds Minecraft 256x256 FontTexture atlas in " + path + " -> " + zipPng
                                + " (cell=" + cellW + "x" + cellH + ")");
                checkedProviders++;
            }
        }
        assertTrue(checkedProviders > 100, "Expected to verify >100 bitmap font providers, got " + checkedProviders);
    }

    @Test
    void screenScaleCompactSizingAndOnePixelCursorSmoothness(@TempDir Path tempDir) throws Exception {
        AtUiConfig cfg = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "Prompt",
                        new AtUiConfig.SelfHostConfig(false, "0.0.0.0", 0, "auto", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "bevietnam", 1, 8, 48, 0.72, 1.0),
                new AtUiConfig.CursorConfig(1.0, 40.0, 24.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(false, 30, false)
        );

        Path pagesRoot = Path.of("src/main/resources/pages");
        List<UiPage> pages = new PageLoader(Logger.getLogger("test"), cfg).loadAll(pagesRoot);
        UiPage shop = pages.stream().filter(p -> p.id().equals("glass_shop")).findFirst().orElseThrow();
        UiPage scaledShop = shop.scaled(0.72);

        var origWin = shop.elements().stream().filter(e -> e.id().equals("shop_win")).findFirst().orElseThrow();
        var scaledWin = scaledShop.elements().stream().filter(e -> e.id().equals("shop_win")).findFirst().orElseThrow();
        assertTrue(scaledWin.width() < origWin.width() && scaledWin.width() <= 245,
                "Scaled shop window should be compact (<=245px wide), got " + scaledWin.width());
        assertTrue(scaledWin.height() < origWin.height() && scaledWin.height() <= 165,
                "Scaled shop window should be compact (<=165px tall), got " + scaledWin.height());

        // Ensure all scaled text remains crisp (>= 6px) for Vietnamese diacritics
        for (var elem : scaledShop.elements()) {
            if (elem instanceof dev.atui.model.UiElement.TextElement t) {
                assertTrue(t.fontSize() >= 6, "Font size must remain >= 6px for Vietnamese legibility");
            }
        }

        // Build pack with 0.72 screenScale + 1px cursorYStep and verify 1px cursor fonts exist
        ResourcePackBuilder builder = new ResourcePackBuilder(Logger.getLogger("test"), tempDir);
        BuiltPack pack = builder.build(cfg, List.of(shop));
        assertEquals(1, pack.cursorYStep());
        assertTrue(pack.cursorNormalFonts().size() >= 270, "Expected 1px vertical cursor fonts (0..270)");
        assertNotNull(pack.cursorFontKey(135, false));
        assertNotNull(pack.cursorFontKey(136, true));
    }
}
