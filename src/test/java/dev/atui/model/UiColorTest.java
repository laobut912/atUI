package dev.atui.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UiColorTest {

    @Test
    void parsesHexFormatsCorrectly() {
        assertEquals(0xFF38BDF8, UiColor.parse("#38BDF8", UiColor.BLACK).argb());
        assertEquals(0xDC0F172A, UiColor.parse("#DC0F172A", UiColor.BLACK).argb());
        assertEquals(0xFFFF00AA, UiColor.parse("#F0A", UiColor.BLACK).argb());
        assertEquals(0x88FF00AA, UiColor.parse("#8F0A", UiColor.BLACK).argb());
        assertEquals(0x00000000, UiColor.parse("transparent", UiColor.WHITE).argb());
    }
}
