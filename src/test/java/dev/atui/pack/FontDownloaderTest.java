package dev.atui.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FontDownloaderTest {

    @Test
    void presetsCatalogIsValidAndLookupWorks() {
        assertFalse(FontDownloader.presets().isEmpty());
        assertTrue(FontDownloader.findPreset("bevietnam").isPresent());
        assertTrue(FontDownloader.findPreset("CHAKRAPETCH").isPresent());
        assertTrue(FontDownloader.findPreset("unknown_font").isEmpty());

        for (FontDownloader.FontPreset p : FontDownloader.presets()) {
            assertTrue(p.fileName().endsWith(".ttf") || p.fileName().endsWith(".otf"));
            assertTrue(p.downloadUrl().startsWith("https://"));
            assertFalse(p.displayName().isBlank());
        }
    }

    @Test
    void validatesFontMagicHeadersAndRejectsInvalidInput(@TempDir Path tempDir) throws Exception {
        byte[] validTtf = new byte[512];
        validTtf[0] = 0x00;
        validTtf[1] = 0x01;
        validTtf[2] = 0x00;
        validTtf[3] = 0x00;
        assertTrue(FontDownloader.isValidFontBytes(validTtf));

        byte[] validOtf = new byte[512];
        validOtf[0] = 'O';
        validOtf[1] = 'T';
        validOtf[2] = 'T';
        validOtf[3] = 'O';
        assertTrue(FontDownloader.isValidFontBytes(validOtf));

        byte[] htmlErrorPage = "<html>404 Not Found</html>".repeat(20).getBytes();
        assertFalse(FontDownloader.isValidFontBytes(htmlErrorPage));
        assertFalse(FontDownloader.isValidFontBytes(new byte[]{0, 1, 0, 0})); // too small

        Path saved = FontDownloader.installFontBytes(tempDir, "bevietnam.ttf", validTtf);
        assertTrue(Files.isRegularFile(saved));
        assertEquals(512, Files.size(saved));

        assertThrows(IllegalArgumentException.class,
                () -> FontDownloader.installFontBytes(tempDir, "../evil.ttf", validTtf));
        assertThrows(IllegalArgumentException.class,
                () -> FontDownloader.installFontBytes(tempDir, "script.sh", validTtf));
        assertThrows(IllegalArgumentException.class,
                () -> FontDownloader.installFontBytes(tempDir, "broken.ttf", htmlErrorPage));
    }
}
