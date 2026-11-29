package net.jhjack.infinity.world.special.lastpage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link LastPageFont}: the snapshot's embedded 8×8 block font.
 *
 * <p>The glyph table is extracted from the snapshot's own {@code /chars.bin}, so these tests pin the
 * bit order (bit {@code 0x80} = leftmost column), the fallback and the {@code U+2122} glyph the
 * message needs.
 */
class LastPageFontTest {

    @Test
    @DisplayName("the font knows the printable ASCII range plus the trade mark sign")
    void coverage() {
        for (char c = 0x20; c <= 0x7E; c++) {
            assertTrue(LastPageFont.hasGlyph(c), "missing glyph for U+" + Integer.toHexString(c));
            assertEquals(8, LastPageFont.glyph(c).length, "a glyph is 8 rows");
        }
        assertTrue(LastPageFont.hasGlyph('\u2122'), "the message says Minecraft(TM)");
        assertFalse(LastPageFont.hasGlyph('\t'));
        assertFalse(LastPageFont.hasGlyph('\u0000'));
        assertFalse(LastPageFont.hasGlyph('\u00e9'), "the message has no accented characters");
    }

    @Test
    @DisplayName("bit 0x80 of a row is the leftmost column, as in CharFeature")
    void bitOrder() {
        // 'H' row 0 is 0x88 = #...#...
        assertEquals(0x88, LastPageFont.glyph('H')[0]);
        assertTrue(LastPageFont.pixel('H', 0, 0), "leftmost column");
        assertFalse(LastPageFont.pixel('H', 1, 0));
        assertFalse(LastPageFont.pixel('H', 2, 0));
        assertFalse(LastPageFont.pixel('H', 3, 0));
        assertTrue(LastPageFont.pixel('H', 4, 0));
        assertFalse(LastPageFont.pixel('H', 5, 0));

        // 'H' row 2 is 0xF8 = #####...
        assertEquals(0xF8, LastPageFont.glyph('H')[2]);
        for (int column = 0; column < 5; column++) {
            assertTrue(LastPageFont.pixel('H', column, 2), "'H' crossbar column " + column);
        }
        assertFalse(LastPageFont.pixel('H', 5, 2));
    }

    @Test
    @DisplayName("space is empty, '?' is the fallback")
    void spaceAndFallback() {
        assertArrayEquals(new int[8], LastPageFont.glyph(' '), "space has no pixels");
        for (int row = 0; row < LastPageFont.HEIGHT; row++) {
            for (int column = 0; column < LastPageFont.WIDTH; column++) {
                assertFalse(LastPageFont.pixel(' ', column, row));
            }
        }
        assertArrayEquals(LastPageFont.glyph('?'), LastPageFont.glyph('\t'),
                "unknown characters fall back to '?'");
        assertArrayEquals(LastPageFont.glyph('?'), LastPageFont.glyph('\u00e9'));
    }

    @Test
    @DisplayName("pixel() is bounds safe")
    void pixelBounds() {
        assertFalse(LastPageFont.pixel('H', -1, 0));
        assertFalse(LastPageFont.pixel('H', 8, 0));
        assertFalse(LastPageFont.pixel('H', 0, -1));
        assertFalse(LastPageFont.pixel('H', 0, 8));
    }

    @Test
    @DisplayName("glyph() returns a copy, so callers cannot corrupt the table")
    void glyphIsACopy() {
        int[] first = LastPageFont.glyph('A');
        int[] second = LastPageFont.glyph('A');
        assertNotSame(first, second);
        first[0] = 0;
        assertEquals(0x70, LastPageFont.glyph('A')[0], "'A' row 0 of the snapshot font");
    }

    @Test
    @DisplayName("the trade mark glyph is the snapshot's, not a replacement")
    void tradeMarkGlyph() {
        assertArrayEquals(new int[] {0xF1, 0x5B, 0x55, 0x51, 0x00, 0x00, 0x00, 0x00},
                LastPageFont.glyph('\u2122'));
        assertFalse(java.util.Arrays.equals(LastPageFont.glyph('?'),
                LastPageFont.glyph('\u2122')), "TM must not fall back");
    }
}
