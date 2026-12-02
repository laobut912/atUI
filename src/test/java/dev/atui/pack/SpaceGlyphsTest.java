package dev.atui.pack;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpaceGlyphsTest {

    @Test
    void zeroAdvanceProducesEmptyString() {
        assertEquals("", SpaceGlyphs.rawAdvance(0));
    }

    @Test
    void positiveAndNegativeOffsetsAreSymmetricalInLength() {
        for (int delta : new int[]{1, 7, 42, 128, 255, 480, 700}) {
            String pos = SpaceGlyphs.rawAdvance(delta);
            String neg = SpaceGlyphs.rawAdvance(-delta);
            assertEquals(pos.length(), neg.length(), "Length mismatch for delta " + delta);
            assertTrue(pos.length() <= 10);
        }
    }

    @Test
    void fontJsonContainsSpaceProvider() {
        var json = SpaceGlyphs.buildFontJson();
        var providers = json.getAsJsonArray("providers");
        assertEquals(1, providers.size());
        var provider = providers.get(0).getAsJsonObject();
        assertEquals("space", provider.get("type").getAsString());
        assertEquals(20, provider.getAsJsonObject("advances").size());
    }
}
