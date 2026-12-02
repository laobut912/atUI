package dev.atui.editor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageRegistry;
import dev.atui.pack.PackHttpServer;
import net.kyori.adventure.bossbar.BossBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebEditorApiTest {

    @Test
    void supportsFullAuthenticatedEditorWorkflow(@TempDir Path tempDir) throws Exception {
        Logger logger = Logger.getLogger("WebEditorApiTest");
        PageRegistry registry = new PageRegistry();
        EditorTokenManager tokens = new EditorTokenManager();
        AtomicInteger publishCount = new AtomicInteger();

        AtUiConfig config = new AtUiConfig(
                new AtUiConfig.PackConfig(true, true, false, "atUI",
                        new AtUiConfig.SelfHostConfig(true, "127.0.0.1", 0, "127.0.0.1", ""), ""),
                new AtUiConfig.RenderingConfig(BossBar.Color.WHITE, 480, 270, 12, "SansSerif", 2, 8, 48),
                new AtUiConfig.CursorConfig(1.0, 56.0, 34.0, "minecraft:ui.button.click", 1.8f, "minecraft:ui.button.click", 1.15f, 1),
                new AtUiConfig.DebugConfig(false, false),
                new AtUiConfig.EditorConfig(true, 30, true)
        );

        WebEditorHandler handler = new WebEditorHandler(
                logger,
                tempDir,
                "1.1.0",
                registry,
                tokens,
                () -> config,
                () -> {
                    publishCount.incrementAndGet();
                    return CompletableFuture.completedFuture(
                            new WebEditorHandler.PublishResult(true, "OK", registry.size(), 12, "abcdef123456")
                    );
                }
        );

        PackHttpServer server = new PackHttpServer(logger);
        server.attachEditorHandler(handler);
        server.startOrRebind(config.pack().selfHost(), null);

        try {
            int port = server.getBoundPort();
            assertTrue(port > 0);
            String base = "http://127.0.0.1:" + port;
            HttpClient client = HttpClient.newHttpClient();

            // 1. Editor HTML served at /editor
            HttpResponse<String> htmlRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/editor")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, htmlRes.statusCode());
            assertTrue(htmlRes.body().contains("atUI Studio"));

            // 2. Unauthorized without token
            HttpResponse<String> unauth = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/state")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(401, unauth.statusCode());

            // 3. Issue token & fetch state
            String token = tokens.issueToken("TestAdmin", Duration.ofMinutes(15)).token();
            HttpResponse<String> stateRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/state"))
                            .header("X-AtUi-Token", token)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, stateRes.statusCode());
            JsonObject stateJson = JsonParser.parseString(stateRes.body()).getAsJsonObject();
            assertTrue(stateJson.get("ok").getAsBoolean());
            assertEquals("TestAdmin", stateJson.get("actor").getAsString());

            // 4. Save a new page via API (including v1.6 shared/maxPlayers/maxScroll fields)
            String pageBody = """
                    {
                      "id": "welcome_hud",
                      "title": "Welcome HUD",
                      "mode": "HUD",
                      "autoOpen": true,
                      "refreshTicks": 10,
                      "canvasWidth": 480,
                      "canvasHeight": 270,
                      "maxScroll": 3,
                      "shared": true,
                      "maxPlayers": 4,
                      "elements": [
                        { "id": "lbl", "type": "text", "x": 10, "y": 10, "zIndex": 1, "text": "Xin chào!", "fontSize": 9, "align": "LEFT", "color": "#FFFFFFFF" }
                      ]
                    }
                    """;
            HttpResponse<String> saveRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/pages/save"))
                            .header("X-AtUi-Token", token)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(pageBody))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, saveRes.statusCode());
            assertTrue(registry.get("welcome_hud").isPresent());
            assertEquals(3, registry.get("welcome_hud").get().maxScroll());
            assertTrue(registry.get("welcome_hud").get().shared());
            assertEquals(4, registry.get("welcome_hud").get().maxPlayers());
            assertTrue(Files.isRegularFile(tempDir.resolve("pages/hud/welcome_hud.yml")));

            // 4b. List curated OFL fonts via Web Editor API
            HttpResponse<String> fontsRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/fonts"))
                            .header("X-AtUi-Token", token)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, fontsRes.statusCode());
            JsonObject fontsJson = JsonParser.parseString(fontsRes.body()).getAsJsonObject();
            assertTrue(fontsJson.get("ok").getAsBoolean());
            assertTrue(fontsJson.getAsJsonArray("presets").size() >= 6);

            // 5. Reject invalid (non-PNG) image upload, then accept valid PNG
            String fakeUpload = "{\"filename\":\"bad.png\",\"dataBase64\":\""
                    + Base64.getEncoder().encodeToString("not a png".getBytes()) + "\"}";
            HttpResponse<String> badImg = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/images/upload"))
                            .header("X-AtUi-Token", token)
                            .POST(HttpRequest.BodyPublishers.ofString(fakeUpload))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(400, badImg.statusCode());

            BufferedImage bi = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            bi.setRGB(0, 0, Color.CYAN.getRGB());
            ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
            ImageIO.write(bi, "png", pngOut);
            String validUpload = "{\"filename\":\"badge.png\",\"dataBase64\":\"data:image/png;base64,"
                    + Base64.getEncoder().encodeToString(pngOut.toByteArray()) + "\"}";
            HttpResponse<String> okImg = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/images/upload"))
                            .header("X-AtUi-Token", token)
                            .POST(HttpRequest.BodyPublishers.ofString(validUpload))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, okImg.statusCode());

            HttpResponse<byte[]> fetchedImg = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/images/badge.png?token=" + token))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, fetchedImg.statusCode());
            assertEquals("image/png", fetchedImg.headers().firstValue("Content-Type").orElse(""));

            // 6. Trigger live publish
            HttpResponse<String> pubRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/publish"))
                            .header("X-AtUi-Token", token)
                            .POST(HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, pubRes.statusCode());
            assertEquals(1, publishCount.get());

            // 7. Delete page
            HttpResponse<String> delRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/pages/delete"))
                            .header("X-AtUi-Token", token)
                            .POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"welcome_hud\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, delRes.statusCode());
            assertFalse(registry.get("welcome_hud").isPresent());
            assertFalse(Files.exists(tempDir.resolve("pages/hud/welcome_hud.yml")));

            // 8. Revoke token immediately blocks further requests
            assertEquals(1, tokens.revokeAll());
            HttpResponse<String> revokedRes = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/editor/state"))
                            .header("X-AtUi-Token", token)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(401, revokedRes.statusCode());
        } finally {
            server.stop();
        }
    }
}
