package dev.atui.velocity;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.atui.pack.ExternalPackDetector;
import dev.atui.pack.PackMerger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Platform-neutral HTTP hub running on Velocity proxy: receives backend atUI resource packs,
 * merges them into one unified network pack via {@link PackMerger}, and serves the merged ZIP.
 */
public final class VelocityPackHub {

    private static final Gson GSON = new Gson();
    private static final int MAX_UPLOAD_BYTES = 48 * 1024 * 1024; // 48 MB
    private static final Pattern SAFE_SERVER_NAME = Pattern.compile("^[a-z0-9_-]{1,32}$");

    public record NetworkPack(
            byte[] zipBytes,
            byte[] sha1Bytes,
            String sha1Hex,
            UUID packUuid,
            int backendCount,
            PackMerger.MergeReport report
    ) {}

    private final Path dataDir;
    private final Path backendsDir;
    private final String bindAddress;
    private final int port;
    private final String baseUrl;
    private final String secret;
    private final Consumer<NetworkPack> onPackUpdated;

    private final AtomicReference<NetworkPack> activePack = new AtomicReference<>();
    private HttpServer server;

    public VelocityPackHub(
            Path dataDir,
            String bindAddress,
            int port,
            String baseUrl,
            String secret,
            Consumer<NetworkPack> onPackUpdated
    ) {
        this.dataDir = dataDir;
        this.backendsDir = dataDir.resolve("backends");
        this.bindAddress = bindAddress;
        this.port = port;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.secret = secret == null ? "" : secret;
        this.onPackUpdated = onPackUpdated;
    }

    public synchronized void start() throws IOException {
        Files.createDirectories(backendsDir);
        mergeAllBackends();

        HttpServer http = HttpServer.create(new InetSocketAddress(bindAddress, port), 32);
        http.createContext("/api/velocity/upload", this::handleUpload);
        http.createContext("/pack/", this::handleDownload);
        http.createContext("/health", ex -> {
            try (ex) {
                byte[] ok = "OK".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, ok.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(ok);
                }
            }
        });
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.start();
        this.server = http;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    public synchronized int getBoundPort() {
        return server != null ? server.getAddress().getPort() : -1;
    }

    public NetworkPack currentPack() {
        return activePack.get();
    }

    public String downloadUrl(NetworkPack pack) {
        if (pack == null) return null;
        return baseUrl + "/pack/" + pack.sha1Hex().substring(0, 12) + ".zip";
    }

    public synchronized NetworkPack mergeAllBackends() throws IOException {
        Files.createDirectories(backendsDir);
        List<ExternalPackDetector.DetectedPack> sources = new ArrayList<>();
        try (Stream<Path> stream = Files.list(backendsDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                    .sorted()
                    .forEach(p -> {
                        String name = p.getFileName().toString();
                        String stem = name.substring(0, name.length() - 4);
                        sources.add(new ExternalPackDetector.DetectedPack(stem, p, true, true));
                    });
        }
        if (sources.isEmpty()) {
            activePack.set(null);
            return null;
        }

        PackMerger.MergeResult merged = PackMerger.merge(Map.of(), sources, null);
        byte[] zipBytes = writeZipBytes(merged.entries());
        Files.write(dataDir.resolve("network-pack.zip"), zipBytes);

        byte[] sha1Bytes = sha1Bytes(zipBytes);
        String sha1Hex = toHex(sha1Bytes);
        UUID uuid = UUID.nameUUIDFromBytes(("atui-net-pack-" + sha1Hex).getBytes(StandardCharsets.UTF_8));

        NetworkPack pack = new NetworkPack(zipBytes, sha1Bytes, sha1Hex, uuid, sources.size(), merged.report());
        activePack.set(pack);
        return pack;
    }

    private void handleUpload(HttpExchange exchange) throws IOException {
        try (exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendJsonError(exchange, 405, "Method not allowed");
                    return;
                }
                String provided = exchange.getRequestHeaders().getFirst("X-AtUi-Secret");
                if (secret.isBlank() || provided == null
                        || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8))) {
                    sendJsonError(exchange, 401, "Invalid Velocity sync secret");
                    return;
                }

                String serverName = parseQueryParam(exchange.getRequestURI().getRawQuery(), "server");
                if (serverName == null) {
                    serverName = "backend";
                }
                serverName = serverName.trim().toLowerCase(Locale.ROOT);
                if (!SAFE_SERVER_NAME.matcher(serverName).matches()) {
                    sendJsonError(exchange, 400, "Invalid server name");
                    return;
                }

                byte[] body;
                try (InputStream is = exchange.getRequestBody()) {
                    body = is.readNBytes(MAX_UPLOAD_BYTES + 1);
                }
                if (body.length < 4 || body.length > MAX_UPLOAD_BYTES
                        || body[0] != 0x50 || body[1] != 0x4B) {
                    sendJsonError(exchange, 400, "Body must be a valid ZIP archive <= 48 MB");
                    return;
                }

                Files.createDirectories(backendsDir);
                Files.write(backendsDir.resolve(serverName + ".zip"), body);

                NetworkPack merged = mergeAllBackends();
                if (merged != null && onPackUpdated != null) {
                    onPackUpdated.accept(merged);
                }

                JsonObject ok = new JsonObject();
                ok.addProperty("ok", true);
                ok.addProperty("server", serverName);
                ok.addProperty("backendsCount", merged != null ? merged.backendCount() : 0);
                ok.addProperty("sizeKb", merged != null ? merged.zipBytes().length / 1024 : 0);
                ok.addProperty("sha1", merged != null ? merged.sha1Hex() : "");
                sendJson(exchange, 200, ok);
            } catch (Exception ex) {
                sendJsonError(exchange, 500, "Upload failed: " + ex.getMessage());
            }
        }
    }

    private void handleDownload(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            NetworkPack pack = activePack.get();
            if (pack == null) {
                exchange.sendResponseHeaders(503, -1);
                return;
            }
            byte[] data = pack.zipBytes();
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "public, max-age=3600");
            exchange.getResponseHeaders().set("ETag", "\"" + pack.sha1Hex() + "\"");
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(data);
            }
        }
    }

    private static String parseQueryParam(String query, String key) {
        if (query == null) return null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static void sendJson(HttpExchange exchange, int status, JsonObject obj) throws IOException {
        byte[] bytes = GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendJsonError(HttpExchange exchange, int status, String msg) throws IOException {
        JsonObject err = new JsonObject();
        err.addProperty("ok", false);
        err.addProperty("error", msg);
        sendJson(exchange, status, err);
    }

    private static byte[] writeZipBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(entry.getKey());
                ze.setTime(0L);
                zos.putNextEntry(ze);
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static byte[] sha1Bytes(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 unavailable", ex);
        }
    }

    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
