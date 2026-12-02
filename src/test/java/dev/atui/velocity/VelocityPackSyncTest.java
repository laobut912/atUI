package dev.atui.velocity;

import dev.atui.config.AtUiConfig;
import dev.atui.pack.BuiltPack;
import dev.atui.pack.PackMerger;
import dev.atui.pack.VelocityPackPusher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VelocityPackSyncTest {

    @Test
    void mergesTwoBackendPacksViaHttpAndRejectsWrongSecret(@TempDir Path tempDir) throws Exception {
        Logger logger = Logger.getLogger("VelocityPackSyncTest");
        AtomicInteger updateNotifications = new AtomicInteger();

        VelocityPackHub hub = new VelocityPackHub(
                tempDir, "127.0.0.1", 0, "http://127.0.0.1", "super-secret-key",
                pack -> updateNotifications.incrementAndGet()
        );
        hub.start();
        try {
            int port = hub.getBoundPort();
            String proxyUrl = "http://127.0.0.1:" + port;
            VelocityPackPusher pusher = new VelocityPackPusher(logger);

            BuiltPack lobbyPack = fakeBuiltPack(tempDir, Map.of(
                    "pack.mcmeta", "{\"pack\":{\"min_format\":84,\"max_format\":120}}",
                    "assets/atui/textures/ui/lobby_logo.png", "LOBBY_PNG"
            ));
            BuiltPack survivalPack = fakeBuiltPack(tempDir, Map.of(
                    "pack.mcmeta", "{\"pack\":{\"min_format\":84,\"max_format\":120}}",
                    "assets/atui/textures/ui/survival_hud.png", "SURVIVAL_PNG"
            ));

            // 1. Wrong secret is rejected
            AtUiConfig.VelocityConfig wrongSecret = new AtUiConfig.VelocityConfig(true, proxyUrl, "wrong", "lobby");
            assertFalse(pusher.pushSync(wrongSecret, lobbyPack));

            // 2. Push both backends with valid secret
            assertTrue(pusher.pushSync(new AtUiConfig.VelocityConfig(true, proxyUrl, "super-secret-key", "lobby"), lobbyPack));
            assertTrue(pusher.pushSync(new AtUiConfig.VelocityConfig(true, proxyUrl, "super-secret-key", "survival"), survivalPack));

            assertEquals(2, updateNotifications.get());
            VelocityPackHub.NetworkPack merged = hub.currentPack();
            assertNotNull(merged);
            assertEquals(2, merged.backendCount());
            assertEquals(20, merged.sha1Bytes().length);

            // 3. Download merged pack from /pack/<sha1>.zip and verify both backend assets exist
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<byte[]> dl = client.send(
                    HttpRequest.newBuilder(URI.create(proxyUrl + "/pack/" + merged.sha1Hex().substring(0, 12) + ".zip")).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, dl.statusCode());

            Set<String> entries = new HashSet<>();
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(dl.body()))) {
                ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    entries.add(ze.getName());
                }
            }
            assertTrue(entries.contains("assets/atui/textures/ui/lobby_logo.png"));
            assertTrue(entries.contains("assets/atui/textures/ui/survival_hud.png"));
        } finally {
            hub.stop();
        }
    }

    private static BuiltPack fakeBuiltPack(Path tempDir, Map<String, String> files) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Map.Entry<String, String> e : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return new BuiltPack(
                tempDir.resolve("fake.zip"), baos.toByteArray(), "0123456789abcdef0123456789abcdef01234567",
                UUID.randomUUID(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                15, 2, 8, 48, 12, PackMerger.MergeReport.EMPTY
        );
    }
}
