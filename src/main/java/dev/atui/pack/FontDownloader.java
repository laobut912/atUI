package dev.atui.pack;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * On-demand downloader for curated SIL OFL open-source Vietnamese-ready TrueType fonts.
 * Keeps {@code atUI.jar} tiny (~300 KB) while allowing server admins to install crisp fonts
 * into {@code plugins/atUI/fonts/} with a single {@code /atui font download <preset>} command.
 */
public final class FontDownloader {

    private static final int MIN_FONT_BYTES = 256;
    private static final int MAX_FONT_BYTES = 8 * 1024 * 1024;
    private static final Pattern SAFE_FONT_FILENAME = Pattern.compile("^[a-zA-Z0-9._-]{1,64}\\.(ttf|otf)$");

    public record FontPreset(
            String id,
            String displayName,
            String license,
            String description,
            String fileName,
            String downloadUrl
    ) {}

    public record DownloadResult(
            boolean ok,
            Path file,
            long sizeBytes,
            String message
    ) {}

    private static final List<FontPreset> PRESETS = List.of(
            new FontPreset(
                    "bevietnam",
                    "Be Vietnam Pro Regular",
                    "SIL OFL 1.1",
                    "Thiết kế riêng cho Tiếng Việt, cực sắc nét trên HUD & Menu",
                    "bevietnam.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/bevietnampro/BeVietnamPro-Regular.ttf"
            ),
            new FontPreset(
                    "bevietnam-bold",
                    "Be Vietnam Pro SemiBold",
                    "SIL OFL 1.1",
                    "Nét đậm vừa phải, nổi bật cho tiêu đề & nút bấm",
                    "bevietnam-bold.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/bevietnampro/BeVietnamPro-SemiBold.ttf"
            ),
            new FontPreset(
                    "chakrapetch",
                    "Chakra Petch SemiBold",
                    "SIL OFL 1.1",
                    "Phong cách Sci-Fi / Gaming RPG, đầy đủ dấu Tiếng Việt",
                    "chakrapetch.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/chakrapetch/ChakraPetch-SemiBold.ttf"
            ),
            new FontPreset(
                    "barlow",
                    "Barlow SemiBold",
                    "SIL OFL 1.1",
                    "Gọn ngang, tối ưu bảng Scoreboard & HUD nhiều cột",
                    "barlow.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/barlow/Barlow-SemiBold.ttf"
            ),
            new FontPreset(
                    "kanit",
                    "Kanit Regular",
                    "SIL OFL 1.1",
                    "Hiện đại, dễ đọc ở cỡ chữ nhỏ (7–9px), hỗ trợ Tiếng Việt",
                    "kanit.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/kanit/Kanit-Regular.ttf"
            ),
            new FontPreset(
                    "ibmplexmono",
                    "IBM Plex Mono",
                    "SIL OFL 1.1",
                    "Font monospace độ rộng cố định cho tọa độ & số liệu",
                    "ibmplexmono.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/ibmplexmono/IBMPlexMono-Regular.ttf"
            ),
            new FontPreset(
                    "vt323",
                    "VT323 Pixel",
                    "SIL OFL 1.1",
                    "Phong cách pixel cổ điển đồng điệu Minecraft, có Tiếng Việt",
                    "vt323.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/vt323/VT323-Regular.ttf"
            ),
            new FontPreset(
                    "paytone",
                    "Paytone One",
                    "SIL OFL 1.1",
                    "Chữ tròn đậm cho tiêu đề banner & màn hình 3D lớn",
                    "paytone.ttf",
                    "https://raw.githubusercontent.com/google/fonts/main/ofl/paytoneone/PaytoneOne-Regular.ttf"
            )
    );

    private final Logger logger;
    private final Path fontsDir;
    private final HttpClient httpClient;

    public FontDownloader(Logger logger, Path fontsDir) {
        this.logger = logger;
        this.fontsDir = fontsDir;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public static List<FontPreset> presets() {
        return PRESETS;
    }

    public static Optional<FontPreset> findPreset(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        for (FontPreset p : PRESETS) {
            if (p.id().equals(norm)) {
                return Optional.of(p);
            }
        }
        return Optional.empty();
    }

    public boolean isInstalled(FontPreset preset) {
        return Files.isRegularFile(fontsDir.resolve(preset.fileName()));
    }

    public Path fontsDir() {
        return fontsDir;
    }

    /**
     * Downloads a curated OFL font preset synchronously (call from async scheduler).
     */
    public DownloadResult downloadPreset(FontPreset preset) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(preset.downloadUrl()))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "atUI-FontDownloader/1.6")
                    .GET()
                    .build();

            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                return new DownloadResult(false, null, 0,
                        "HTTP " + response.statusCode() + " khi tải " + preset.displayName());
            }

            byte[] bytes = response.body();
            Path saved = installFontBytes(fontsDir, preset.fileName(), bytes);
            logger.info("[FontDownloader] Installed font '" + preset.id() + "' -> " + saved.getFileName()
                    + " (" + (bytes.length / 1024) + " KB)");
            return new DownloadResult(true, saved, bytes.length,
                    "Đã tải " + preset.displayName() + " (" + (bytes.length / 1024) + " KB)");
        } catch (IllegalArgumentException ex) {
            return new DownloadResult(false, null, 0, ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new DownloadResult(false, null, 0, "Quá trình tải font bị gián đoạn.");
        } catch (IOException ex) {
            return new DownloadResult(false, null, 0, "Lỗi mạng/IO: " + ex.getMessage());
        }
    }

    /**
     * Validates font magic bytes and safe filename, then writes into {@code targetDir}.
     */
    public static Path installFontBytes(Path targetDir, String fileName, byte[] bytes) throws IOException {
        if (fileName == null || !SAFE_FONT_FILENAME.matcher(fileName).matches() || fileName.contains("..")) {
            throw new IllegalArgumentException("Tên file font không hợp lệ: " + fileName);
        }
        if (!isValidFontBytes(bytes)) {
            throw new IllegalArgumentException("Dữ liệu tải về không phải file font TrueType/OpenType hợp lệ.");
        }
        Files.createDirectories(targetDir);
        Path normalizedDir = targetDir.toAbsolutePath().normalize();
        Path target = normalizedDir.resolve(fileName).normalize();
        if (!target.startsWith(normalizedDir)) {
            throw new IllegalArgumentException("Đường dẫn file font không hợp lệ.");
        }
        Files.write(target, bytes);
        return target;
    }

    /**
     * Checks TrueType ({@code 00 01 00 00} / {@code true}), OpenType CFF ({@code OTTO}),
     * or TrueType Collection ({@code ttcf}) SFNT magic headers.
     */
    public static boolean isValidFontBytes(byte[] bytes) {
        if (bytes == null || bytes.length < MIN_FONT_BYTES || bytes.length > MAX_FONT_BYTES) {
            return false;
        }
        int b0 = bytes[0] & 0xFF;
        int b1 = bytes[1] & 0xFF;
        int b2 = bytes[2] & 0xFF;
        int b3 = bytes[3] & 0xFF;

        boolean ttf = (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00);
        boolean otto = (b0 == 'O' && b1 == 'T' && b2 == 'T' && b3 == 'O');
        boolean appleTrue = (b0 == 't' && b1 == 'r' && b2 == 'u' && b3 == 'e');
        boolean ttcf = (b0 == 't' && b1 == 't' && b2 == 'c' && b3 == 'f');
        return ttf || otto || appleTrue || ttcf;
    }
}
