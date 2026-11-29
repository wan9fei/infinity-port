package net.jhjack.infinity.world.special.g07;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for the two embedded 20w14 assets of the {@code credits} dimension: {@link G07Credits}
 * (the jar's {@code /credits.txt}) and {@link G07Font} (the glyph subset of {@code /chars.bin}).
 *
 * <p>The geometry assertions are the ones that matter: the original prints one 8×8 glyph per
 * character at {@code y = 20}, so a wrong row/column order would rotate or mirror the whole text.
 * The expected span {@code x 0..1972, z 0..3423} and the block count {@code 61131} were computed
 * directly from the two jar assets with the original algorithm, and the wiki's "ends at
 * (1972, 20, 3422)" for the dimension matches the {@code x} end exactly.
 */
class G07CreditsTest {

    @Test
    @DisplayName("the credits text is the jar's /credits.txt: 428 lines, 247 columns wide")
    void textIsTheOriginalCredits() {
        assertEquals(428, G07Credits.lineCount());
        assertEquals("============", G07Credits.line(0));
        assertEquals("Minecraft Team", G07Credits.line(1));
        assertEquals("============", G07Credits.line(2));
        assertEquals("", G07Credits.line(3));
        assertNull(G07Credits.line(-1));
        assertNull(G07Credits.line(G07Credits.lineCount()));

        int longest = 0;
        for (int line = 0; line < G07Credits.lineCount(); line++) {
            longest = Math.max(longest, G07Credits.line(line).length());
        }
        assertEquals(247, longest, "the widest line is the closing quote (247 characters)");
        assertEquals(247, G07Credits.line(G07Credits.lineCount() - 1).length());
        assertTrue(G07Credits.line(G07Credits.lineCount() - 1).endsWith("\" - Unknown"));
    }

    @Test
    @DisplayName("cells map to characters, with 0 outside the text")
    void cellsMapToCharacters() {
        assertEquals('=', G07Credits.cellChar(0, 0));
        assertEquals('M', G07Credits.cellChar(0, 1));
        assertEquals('i', G07Credits.cellChar(1, 1));
        assertEquals(0, G07Credits.cellChar(12, 0), "line 0 is 12 characters wide");
        assertEquals(0, G07Credits.cellChar(-1, 0));
        assertEquals(0, G07Credits.cellChar(0, G07Credits.lineCount()));
        assertEquals(0, G07Credits.cellChar(0, -1));
    }

    @Test
    @DisplayName("the embedded font covers the 73 characters the credits use")
    void fontCoversTheText() {
        assertEquals(73, G07Font.size());
        for (int line = 0; line < G07Credits.lineCount(); line++) {
            for (char character : G07Credits.line(line).toCharArray()) {
                assertTrue(G07Font.glyph(character) != null,
                        "no glyph for U+" + Integer.toHexString(character));
                assertEquals(G07Font.GLYPH_BYTES, G07Font.glyph(character).length);
            }
        }
        assertNull(G07Font.glyph('\u0000'), "characters outside the font have no glyph");
        assertNull(G07Font.glyph('\u20ac'));
    }

    @Test
    @DisplayName("glyphs are the original /chars.bin records, bit 128 = west")
    void glyphsMatchTheOriginalRecords() {
        // '=' : rows 2 and 5 are the two bars (0xF8 = the five west-most pixels).
        assertArrayEquals(new byte[] {0, 0, (byte) 0xF8, 0, 0, (byte) 0xF8, 0, 0},
                G07Font.glyph('='));
        // 'M' : #...# / ##.## / #.#.# / #...#
        assertArrayEquals(new byte[] {(byte) 0x88, (byte) 0xD8, (byte) 0xA8, (byte) 0x88,
                (byte) 0x88, (byte) 0x88, (byte) 0x88, 0}, G07Font.glyph('M'));
        // 'A'
        assertArrayEquals(new byte[] {0x70, (byte) 0x88, (byte) 0xF8, (byte) 0x88,
                (byte) 0x88, (byte) 0x88, (byte) 0x88, 0}, G07Font.glyph('A'));
        // The space is a record of eight zero rows (it does exist in chars.bin).
        assertArrayEquals(new byte[8], G07Font.glyph(' '));

        // Rows and columns: the mask of 'M' as ASCII art, in the original bit order.
        String[] m = {"#...#...", "##.##...", "#.#.#...", "#...#...", "#...#...", "#...#...",
                "#...#...", "........"};
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                assertEquals(m[row].charAt(col) == '#', G07Font.isLit('M', row, col),
                        "M pixel (" + row + "," + col + ")");
            }
        }
        assertFalse(G07Font.isLit('M', 8, 0), "out of range rows are not lit");
        assertFalse(G07Font.isLit('M', 0, 8), "out of range columns are not lit");
        assertFalse(G07Font.isLit(' ', 3, 3), "the space prints nothing");
    }

    @Test
    @DisplayName("the printed text spans x 0..1972 and z 0..3423 and counts 61131 blocks")
    void textGeometryMatchesTheOriginal() {
        int blocks = 0;
        int maxX = -1;
        int minX = Integer.MAX_VALUE;
        int maxZ = -1;
        int minZ = Integer.MAX_VALUE;
        for (int cellZ = 0; cellZ < G07Credits.lineCount(); cellZ++) {
            String line = G07Credits.line(cellZ);
            for (int cellX = 0; cellX < line.length(); cellX++) {
                if (G07Font.glyph(line.charAt(cellX)) == null) {
                    continue;
                }
                for (int row = 0; row < G07Font.GLYPH_HEIGHT; row++) {
                    for (int col = 0; col < G07Font.GLYPH_WIDTH; col++) {
                        if (!G07Font.isLit(line.charAt(cellX), row, col)) {
                            continue;
                        }
                        int x = G07Credits.CELL_BLOCKS * cellX + col;
                        int z = G07Credits.CELL_BLOCKS * cellZ + row;
                        assertTrue(G07Credits.isBlock(x, G07Credits.LAYER_Y, z),
                                "isBlock disagrees with the glyph at (" + x + "," + z + ")");
                        blocks++;
                        maxX = Math.max(maxX, x);
                        minX = Math.min(minX, x);
                        maxZ = Math.max(maxZ, z);
                        minZ = Math.min(minZ, z);
                    }
                }
            }
        }
        assertEquals(61131, blocks, "the whole credits text is 61131 netherite blocks");
        assertEquals(0, minX);
        assertEquals(1972, maxX, "the wiki's 'ends at x=1972'");
        assertEquals(2, minZ, "no glyph uses rows 0 and 1");
        assertEquals(3423, maxZ);
    }

    @Test
    @DisplayName("only the y = 20 layer carries blocks")
    void onlyTheCreditsLayerIsSolid() {
        assertEquals(20, G07Credits.LAYER_Y);
        assertTrue(G07Credits.isBlock(0, 20, 2), "the first lit pixel of '='");
        for (int y = 0; y < 40; y++) {
            if (y == G07Credits.LAYER_Y) {
                continue;
            }
            assertFalse(G07Credits.isBlock(0, y, 2), "y=" + y + " must be empty");
        }
        // Outside the text there is nothing either.
        assertFalse(G07Credits.isBlock(-1, 20, 2));
        assertFalse(G07Credits.isBlock(0, 20, -1));
        assertFalse(G07Credits.isBlock(8 * 247, 20, 0), "past the widest line");
        assertFalse(G07Credits.isBlock(0, 20, 8 * 428), "past the last line");
    }

    @Test
    @DisplayName("the arrival point sits on the first lit pixel of the first line")
    void spawnIsOnTheFirstGlyph() {
        int[] spawn = G07Credits.spawn();
        assertArrayEquals(new int[] {0, G07Credits.LAYER_Y + 1, 2}, spawn);
        assertTrue(G07Credits.isBlock(spawn[0], spawn[1] - 1, spawn[2]),
                "the spawn must stand on a credits block");
        assertFalse(G07Credits.isBlock(spawn[0], spawn[1], spawn[2]),
                "the spawn itself must be free");
        // '=' has empty rows 0 and 1, so the block at z=2 is the first one of the whole text.
        assertFalse(G07Credits.isBlock(0, G07Credits.LAYER_Y, 0));
        assertFalse(G07Credits.isBlock(0, G07Credits.LAYER_Y, 1));
    }
}
