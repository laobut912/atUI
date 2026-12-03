package dev.atui.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.atui.config.AtUiConfig;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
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
}
