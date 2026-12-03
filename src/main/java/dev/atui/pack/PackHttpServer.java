package dev.atui.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.atui.config.AtUiConfig;
import dev.atui.editor.WebEditorHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Lightweight embedded HTTP server built on JDK 25's {@link HttpServer} to self-host
 * both the generated atUI resource pack and the self-hosted Web Visual Editor.
 */
public final class PackHttpServer {

    private final Logger logger;
    private final AtomicReference<BuiltPack> activePack = new AtomicReference<>();
    private final AtomicReference<WebEditorHandler> editorHandler = new AtomicReference<>();
    private HttpServer server;
    private AtUiConfig.SelfHostConfig boundConfig;

    public PackHttpServer(Logger logger) {
        this.logger = logger;
    }

    public void attachEditorHandler(WebEditorHandler handler) {
        editorHandler.set(handler);
    }

    public synchronized void startOrRebind(AtUiConfig.SelfHostConfig cfg, BuiltPack pack) {
        activePack.set(pack);
        if (!cfg.enabled()) {
            stop();
            return;
        }
        if (server != null && boundConfig != null
                && boundConfig.bindAddress().equals(cfg.bindAddress())
                && boundConfig.port() == cfg.port()) {
            boundConfig = cfg;
            return;
        }
        stop();
        try {
            String bind = cfg.bindAddress() == null ? "" : cfg.bindAddress().trim();
            InetSocketAddress bindAddr = (bind.isEmpty() || bind.equals("0.0.0.0") || bind.equals("::"))
                    ? new InetSocketAddress(cfg.port())
                    : new InetSocketAddress(bind, cfg.port());
            HttpServer http = HttpServer.create(bindAddr, 32);
            http.createContext("/pack/", this::handlePackRequest);
            http.createContext("/editor", this::dispatchEditorHtml);
            http.createContext("/api/editor", this::dispatchEditorApi);
            http.createContext("/health", exchange -> {
                byte[] ok = "OK".getBytes();
                exchange.sendResponseHeaders(200, ok.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(ok);
                }
            });
            http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            http.start();
            this.server = http;
            this.boundConfig = cfg;
            logger.info("atUI HTTP server listening on " + cfg.bindAddress() + ":" + http.getAddress().getPort());
        } catch (IOException ex) {
            logger.severe("Failed to bind atUI HTTP server on port " + cfg.port() + ": " + ex.getMessage());
        }
    }

    public void updatePack(BuiltPack pack) {
        activePack.set(pack);
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            boundConfig = null;
        }
    }

    public synchronized int getBoundPort() {
        return server != null ? server.getAddress().getPort() : -1;
    }

    public String buildDownloadUrl(AtUiConfig.PackConfig packConfig, BuiltPack pack) {
        return buildDownloadUrl(packConfig, pack, null);
    }

    public String buildDownloadUrl(AtUiConfig.PackConfig packConfig, BuiltPack pack, String detectedHost) {
        if (packConfig.externalUrl() != null && !packConfig.externalUrl().isBlank()) {
            return packConfig.externalUrl().trim();
        }
        if (packConfig.selfHost().enabled() && server != null) {
            return packConfig.selfHost().resolveBaseUrl(detectedHost) + "/pack/" + pack.sha1Hex().substring(0, 12) + ".zip";
        }
        return null;
    }

    public String buildEditorUrl(AtUiConfig.PackConfig packConfig, String token) {
        return buildEditorUrl(packConfig, token, null);
    }

    public String buildEditorUrl(AtUiConfig.PackConfig packConfig, String token, String detectedHost) {
        if (!packConfig.selfHost().enabled() || server == null) {
            return null;
        }
        return packConfig.selfHost().resolveBaseUrl(detectedHost) + "/editor?token=" + token;
    }

    public boolean isRunning() {
        return server != null;
    }

    private void dispatchEditorHtml(HttpExchange exchange) throws IOException {
        WebEditorHandler handler = editorHandler.get();
        if (handler == null) {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
            return;
        }
        handler.handleEditorHtml(exchange);
    }

    private void dispatchEditorApi(HttpExchange exchange) throws IOException {
        WebEditorHandler handler = editorHandler.get();
        if (handler == null) {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
            return;
        }
        handler.handleApi(exchange);
    }

    private void handlePackRequest(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            BuiltPack pack = activePack.get();
            if (pack == null) {
                exchange.sendResponseHeaders(503, -1);
                return;
            }
            byte[] data = pack.zipBytes();
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(data.length));
            exchange.getResponseHeaders().set("Accept-Ranges", "none");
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
}
