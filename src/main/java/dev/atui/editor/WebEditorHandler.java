package dev.atui.editor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import dev.atui.config.AtUiConfig;
import dev.atui.model.PageRegistry;
import dev.atui.model.PageSerializer;
import dev.atui.model.UiPage;
import dev.atui.pack.FontDownloader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Self-hosted HTTP handler powering the atUI Web Visual Editor UI ({@code /editor})
 * and authenticated JSON REST API ({@code /api/editor/*}).
 */
public final class WebEditorHandler {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final int MAX_BODY_BYTES = 6 * 1024 * 1024; // 6 MB for base64 PNG/GIF uploads
    private static final int MAX_PNG_BYTES = 4 * 1024 * 1024;  // 4 MB raw media limit
    private static final byte[] PNG_MAGIC = { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A };
    private static final Pattern SAFE_IMAGE_NAME = Pattern.compile("^[a-z0-9][a-z0-9_/-]{0,60}\\.(png|gif)$");

    public record PublishResult(boolean ok, String message, int pagesCount, int packSizeKb, String sha1) {}

    @FunctionalInterface
    public interface PublishCallback {
        CompletableFuture<PublishResult> publish();
    }

    private final Logger logger;
    private final Path dataFolder;
    private final String pluginVersion;
    private final PageRegistry registry;
    private final EditorTokenManager tokens;
    private final Supplier<AtUiConfig> configSupplier;
    private final PublishCallback publishCallback;
    private final FontDownloader fontDownloader;
    private final byte[] editorHtmlBytes;

    public WebEditorHandler(
            Logger logger,
            Path dataFolder,
            String pluginVersion,
            PageRegistry registry,
            EditorTokenManager tokens,
            Supplier<AtUiConfig> configSupplier,
            PublishCallback publishCallback
    ) {
        this.logger = logger;
        this.dataFolder = dataFolder;
        this.pluginVersion = pluginVersion;
        this.registry = registry;
        this.tokens = tokens;
        this.configSupplier = configSupplier;
        this.publishCallback = publishCallback;
        this.fontDownloader = new FontDownloader(logger, dataFolder.resolve("fonts"));
        this.editorHtmlBytes = loadEditorHtml();
    }

    public void handleEditorHtml(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!configSupplier.get().editor().enabled()) {
                sendText(exchange, 403, "atUI Web Editor is disabled in config.yml");
                return;
            }
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, editorHtmlBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(editorHtmlBytes);
            }
        }
    }

    public void handleApi(HttpExchange exchange) throws IOException {
        try (exchange) {
            try {
                if (!configSupplier.get().editor().enabled()) {
                    sendError(exchange, 403, "Web Editor is disabled in config.yml");
                    return;
                }

                Optional<EditorTokenManager.EditorSession> sessionOpt = authenticate(exchange);
                if (sessionOpt.isEmpty()) {
                    sendError(exchange, 401, "Invalid or expired editor token. Run /atui editor in-game to generate a new link.");
                    return;
                }
                EditorTokenManager.EditorSession session = sessionOpt.get();

                String path = exchange.getRequestURI().getPath();
                String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);

                if (path.equals("/api/editor/state") && method.equals("GET")) {
                    handleGetState(exchange, session);
                } else if (path.equals("/api/editor/pages/save") && method.equals("POST")) {
                    handleSavePage(exchange, session);
                } else if (path.equals("/api/editor/pages/yaml") && method.equals("POST")) {
                    handlePreviewYaml(exchange);
                } else if (path.equals("/api/editor/pages/delete") && method.equals("POST")) {
                    handleDeletePage(exchange, session);
                } else if (path.equals("/api/editor/publish") && method.equals("POST")) {
                    handlePublish(exchange, session);
                } else if (path.equals("/api/editor/images/upload") && method.equals("POST")) {
                    handleImageUpload(exchange, session);
                } else if (path.startsWith("/api/editor/images/") && method.equals("GET")) {
                    String rel = path.substring("/api/editor/images/".length());
                    handleServeImage(exchange, rel);
                } else if (path.equals("/api/editor/fonts") && method.equals("GET")) {
                    handleListFonts(exchange);
                } else if (path.equals("/api/editor/fonts/download") && method.equals("POST")) {
                    handleDownloadFont(exchange, session);
                } else {
                    sendError(exchange, 404, "Unknown endpoint: " + method + " " + path);
                }
            } catch (IllegalArgumentException ex) {
                sendError(exchange, 400, ex.getMessage());
            } catch (Exception ex) {
                logger.warning("Web Editor API error: " + ex.getMessage());
                sendError(exchange, 500, "Internal error: " + ex.getMessage());
            }
        }
    }

    private void handleGetState(HttpExchange exchange, EditorTokenManager.EditorSession session) throws IOException {
        AtUiConfig cfg = configSupplier.get();
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("pluginVersion", pluginVersion);
        out.addProperty("actor", session.actorName());
        out.addProperty("defaultFont", cfg.rendering().defaultFont());
        out.addProperty("canvasWidth", cfg.rendering().canvasWidth());
        out.addProperty("canvasHeight", cfg.rendering().canvasHeight());
        out.addProperty("allowImageUpload", cfg.editor().allowImageUpload());

        JsonArray pagesArr = new JsonArray();
        for (UiPage page : registry.all()) {
            pagesArr.add(PageJsonCodec.encodePage(page));
        }
        out.add("pages", pagesArr);

        JsonArray imagesArr = new JsonArray();
        listFiles(dataFolder.resolve("images"), ".png", ".gif").forEach(imagesArr::add);
        out.add("images", imagesArr);

        JsonArray fontsArr = new JsonArray();
        fontsArr.add(cfg.rendering().defaultFont());
        listFontNames(dataFolder.resolve("fonts")).forEach(f -> {
            if (!f.equalsIgnoreCase(cfg.rendering().defaultFont())) {
                fontsArr.add(f);
            }
        });
        out.add("fonts", fontsArr);

        sendJson(exchange, 200, out);
    }

    private void handleSavePage(HttpExchange exchange, EditorTokenManager.EditorSession session) throws IOException {
        JsonObject body = readJsonBody(exchange);
        String defaultFont = configSupplier.get().rendering().defaultFont();
        UiPage decoded = PageJsonCodec.decodePage(body, defaultFont);

        // Preserve existing theme definitions & @token bindings if present on the page
        UiPage page = registry.get(decoded.id())
                .filter(prev -> !prev.themes().isEmpty())
                .map(prev -> new UiPage(
                        decoded.id(), decoded.title(), decoded.mode(), decoded.autoOpen(),
                        decoded.permission(), decoded.refreshTicks(), decoded.canvasWidth(),
                        decoded.canvasHeight(), decoded.closeOnSneak(), decoded.dimBackground(),
                        decoded.elements(), prev.movable(), prev.themes(), prev.colorBindings(),
                        decoded.maxScroll(), decoded.shared(), decoded.maxPlayers()
                ))
                .orElse(decoded);

        Path pagesRoot = dataFolder.resolve("pages");
        Path existing = registry.getSourcePath(page.id()).orElse(null);
        Path savedPath = PageSerializer.saveToDisk(pagesRoot, existing, page);
        registry.register(page, savedPath);

        logger.info("[WebEditor] " + session.actorName() + " saved page '" + page.id() + "' (" + page.elements().size() + " elements)");

        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.add("page", PageJsonCodec.encodePage(page));
        out.addProperty("yaml", PageSerializer.toYamlString(page));
        sendJson(exchange, 200, out);
    }

    private void handlePreviewYaml(HttpExchange exchange) throws IOException {
        JsonObject body = readJsonBody(exchange);
        UiPage page = PageJsonCodec.decodePage(body, configSupplier.get().rendering().defaultFont());
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("yaml", PageSerializer.toYamlString(page));
        sendJson(exchange, 200, out);
    }

    private void handleDeletePage(HttpExchange exchange, EditorTokenManager.EditorSession session) throws IOException {
        JsonObject body = readJsonBody(exchange);
        String id = body.has("id") ? body.get("id").getAsString().trim().toLowerCase(Locale.ROOT) : "";
        if (!PageJsonCodec.VALID_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid page id: " + id);
        }

        Optional<Path> pathOpt = registry.remove(id);
        boolean deletedFile = false;
        if (pathOpt.isPresent()) {
            Path pagesRoot = dataFolder.resolve("pages").toAbsolutePath().normalize();
            Path file = pathOpt.get().toAbsolutePath().normalize();
            if (file.startsWith(pagesRoot) && Files.isRegularFile(file)) {
                Files.delete(file);
                deletedFile = true;
            }
        }

        logger.info("[WebEditor] " + session.actorName() + " deleted page '" + id + "' (fileDeleted=" + deletedFile + ")");

        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("deletedId", id);
        sendJson(exchange, 200, out);
    }

    private void handlePublish(HttpExchange exchange, EditorTokenManager.EditorSession session) throws IOException {
        logger.info("[WebEditor] " + session.actorName() + " triggered live Publish...");
        try {
            PublishResult result = publishCallback.publish().get(30, TimeUnit.SECONDS);
            JsonObject out = new JsonObject();
            out.addProperty("ok", result.ok());
            out.addProperty("message", result.message());
            out.addProperty("pagesCount", result.pagesCount());
            out.addProperty("packSizeKb", result.packSizeKb());
            out.addProperty("sha1", result.sha1() == null ? "" : result.sha1());
            sendJson(exchange, result.ok() ? 200 : 500, out);
        } catch (Exception ex) {
            sendError(exchange, 500, "Publish failed: " + ex.getMessage());
        }
    }

    private void handleImageUpload(HttpExchange exchange, EditorTokenManager.EditorSession session) throws IOException {
        if (!configSupplier.get().editor().allowImageUpload()) {
            sendError(exchange, 403, "Image upload is disabled in config.yml");
            return;
        }
        JsonObject body = readJsonBody(exchange);
        String rawName = body.has("filename") ? body.get("filename").getAsString().trim().toLowerCase(Locale.ROOT) : "";
        rawName = rawName.replace('\\', '/');
        if (!SAFE_IMAGE_NAME.matcher(rawName).matches() || rawName.contains("..")) {
            throw new IllegalArgumentException("Invalid filename. Use lowercase letters, digits, '_', '-', '/' ending with .png or .gif");
        }

        String data = body.has("dataBase64") ? body.get("dataBase64").getAsString().trim() : "";
        int comma = data.indexOf(',');
        if (comma >= 0) {
            data = data.substring(comma + 1);
        }
        byte[] bytes = Base64.getDecoder().decode(data);
        if (bytes.length < 8 || bytes.length > MAX_PNG_BYTES) {
            throw new IllegalArgumentException("Image size must be between 8 bytes and 4 MB");
        }
        boolean isGif = rawName.endsWith(".gif");
        if (isGif) {
            if (!isGifMagic(bytes)) {
                throw new IllegalArgumentException("Uploaded file is not a valid GIF animation");
            }
        } else {
            for (int i = 0; i < PNG_MAGIC.length; i++) {
                if (bytes[i] != PNG_MAGIC[i]) {
                    throw new IllegalArgumentException("Uploaded file is not a valid PNG image");
                }
            }
        }

        Path imagesRoot = dataFolder.resolve("images").toAbsolutePath().normalize();
        Path target = imagesRoot.resolve(rawName).normalize();
        if (!target.startsWith(imagesRoot)) {
            throw new IllegalArgumentException("Invalid image path");
        }
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);

        logger.info("[WebEditor] " + session.actorName() + " uploaded image '" + rawName + "' (" + (bytes.length / 1024) + " KB)");

        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("filename", rawName);
        sendJson(exchange, 200, out);
    }

    private void handleListFonts(HttpExchange exchange) throws IOException {
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);

        JsonArray presetsArr = new JsonArray();
        for (FontDownloader.FontPreset p : FontDownloader.presets()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", p.id());
            item.addProperty("displayName", p.displayName());
            item.addProperty("license", p.license());
            item.addProperty("description", p.description());
            item.addProperty("fileName", p.fileName());
            item.addProperty("installed", fontDownloader.isInstalled(p));
            presetsArr.add(item);
        }
        out.add("presets", presetsArr);
        out.add("fonts", buildFontsJsonArray(configSupplier.get().rendering().defaultFont()));
        sendJson(exchange, 200, out);
    }

    private void handleDownloadFont(HttpExchange exchange, EditorTokenManager.EditorSession session) throws IOException {
        JsonObject body = readJsonBody(exchange);
        String presetId = body.has("presetId") ? body.get("presetId").getAsString().trim() : "";
        Optional<FontDownloader.FontPreset> opt = FontDownloader.findPreset(presetId);
        if (opt.isEmpty()) {
            throw new IllegalArgumentException("Unknown font preset: " + presetId);
        }
        FontDownloader.FontPreset preset = opt.get();
        FontDownloader.DownloadResult res = fontDownloader.downloadPreset(preset);
        if (!res.ok()) {
            sendError(exchange, 502, res.message());
            return;
        }
        logger.info("[WebEditor] " + session.actorName() + " downloaded font preset '" + preset.id() + "'");
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("fontId", preset.id());
        out.addProperty("fileName", preset.fileName());
        out.addProperty("sizeKb", res.sizeBytes() / 1024);
        out.addProperty("message", res.message());
        out.add("fonts", buildFontsJsonArray(configSupplier.get().rendering().defaultFont()));
        sendJson(exchange, 200, out);
    }

    private JsonArray buildFontsJsonArray(String defaultFont) {
        JsonArray fontsArr = new JsonArray();
        fontsArr.add(defaultFont);
        listFontNames(dataFolder.resolve("fonts")).forEach(f -> {
            if (!f.equalsIgnoreCase(defaultFont)) {
                fontsArr.add(f);
            }
        });
        return fontsArr;
    }

    private void handleServeImage(HttpExchange exchange, String relPath) throws IOException {
        String decoded = URLDecoder.decode(relPath, StandardCharsets.UTF_8).replace('\\', '/');
        String lower = decoded.toLowerCase(Locale.ROOT);
        if (decoded.contains("..") || (!lower.endsWith(".png") && !lower.endsWith(".gif"))) {
            sendError(exchange, 400, "Invalid image path");
            return;
        }
        Path imagesRoot = dataFolder.resolve("images").toAbsolutePath().normalize();
        Path target = imagesRoot.resolve(decoded).normalize();
        if (!target.startsWith(imagesRoot) || !Files.isRegularFile(target)) {
            sendError(exchange, 404, "Image not found");
            return;
        }
        byte[] bytes = Files.readAllBytes(target);
        exchange.getResponseHeaders().set("Content-Type", lower.endsWith(".gif") ? "image/gif" : "image/png");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static boolean isGifMagic(byte[] b) {
        return b.length >= 6
                && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8'
                && (b[4] == '7' || b[4] == '9') && b[5] == 'a';
    }

    private Optional<EditorTokenManager.EditorSession> authenticate(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("X-AtUi-Token");
        if (header != null && !header.isBlank()) {
            return tokens.validate(header);
        }
        String query = exchange.getRequestURI().getRawQuery();
        if (query != null) {
            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0 && part.substring(0, eq).equals("token")) {
                    String val = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);
                    return tokens.validate(val);
                }
            }
        }
        return Optional.empty();
    }

    private JsonObject readJsonBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody()) {
            byte[] raw = is.readNBytes(MAX_BODY_BYTES + 1);
            if (raw.length > MAX_BODY_BYTES) {
                throw new IllegalArgumentException("Request body too large");
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Expected JSON object body");
            }
            return parsed.getAsJsonObject();
        }
    }

    private static java.util.List<String> listFiles(Path root, String... exts) {
        if (!Files.exists(root)) {
            return java.util.List.of();
        }
        try (Stream<Path> stream = Files.walk(root)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        for (String ext : exts) {
                            if (lower.endsWith(ext)) return true;
                        }
                        return false;
                    })
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        } catch (IOException ex) {
            return java.util.List.of();
        }
    }

    private static java.util.List<String> listFontNames(Path fontsDir) {
        if (!Files.exists(fontsDir)) {
            return java.util.List.of();
        }
        try (Stream<Path> stream = Files.list(fontsDir)) {
            return stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> {
                        String l = n.toLowerCase(Locale.ROOT);
                        return l.endsWith(".ttf") || l.endsWith(".otf");
                    })
                    .map(n -> n.substring(0, n.lastIndexOf('.')))
                    .sorted()
                    .toList();
        } catch (IOException ex) {
            return java.util.List.of();
        }
    }

    private static void sendJson(HttpExchange exchange, int status, JsonObject body) throws IOException {
        byte[] bytes = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendError(HttpExchange exchange, int status, String message) throws IOException {
        JsonObject err = new JsonObject();
        err.addProperty("ok", false);
        err.addProperty("error", message);
        sendJson(exchange, status, err);
    }

    private static void sendText(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private byte[] loadEditorHtml() {
        try (InputStream is = WebEditorHandler.class.getResourceAsStream("/editor/index.html")) {
            if (is != null) {
                return is.readAllBytes();
            }
        } catch (IOException ex) {
            logger.warning("Failed to load embedded editor/index.html: " + ex.getMessage());
        }
        return "<!doctype html><html><body><h1>atUI Web Editor asset missing</h1></body></html>"
                .getBytes(StandardCharsets.UTF_8);
    }
}
