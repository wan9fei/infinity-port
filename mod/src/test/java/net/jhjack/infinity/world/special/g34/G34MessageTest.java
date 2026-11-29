package net.jhjack.infinity.world.special.g34;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for 20w14inf's {@code G34} ({@code /warp message}): the fire-text bitmap, the block-coordinate
 * formulas and the dimension registration.
 *
 * <p>The glyph table is transcribed from the snapshot's {@code chars.bin}; a few glyphs are pinned
 * byte for byte here so a future edit of the table cannot silently garble the message. The block
 * stamping itself needs a chunk and is verified on a real server (see {@code BATCH-F1-REPORT.md}).
 */
class G34MessageTest {

    @BeforeEach
    void reset() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    @AfterEach
    void clear() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    @Test
    @DisplayName("the message is the snapshot's string: 36 characters")
    void message() {
        assertEquals(" We apologise for the inconvenience.", G34FireFont.MESSAGE);
        assertEquals(36, G34FireFont.MESSAGE.length());
        assertEquals(36, G34FireFont.MESSAGE_CHUNKS);
        // One character per chunk in the z = 0 row.
        assertTrue(G34FireFont.isTextChunk(0, 0));
        assertTrue(G34FireFont.isTextChunk(35, 0));
        assertFalse(G34FireFont.isTextChunk(36, 0), "chunk 36 is past the message");
        assertFalse(G34FireFont.isTextChunk(0, 1), "only the z = 0 chunk row carries text");
        assertFalse(G34FireFont.isTextChunk(-1, 0));
    }

    @Test
    @DisplayName("glyph rows are the snapshot's bytes (MSB = leftmost column)")
    void glyphBytes() {
        // 'W' 0x57, 'e' 0x65, 'p' 0x70, 'o' 0x6f, space 0x20, '.' 0x2e - from 20w14's chars.bin.
        assertEquals(0x88888888A8D88800L, G34FireFont.glyph('W'));
        assertEquals(0x00007088F8807800L, G34FireFont.glyph('e'));
        assertEquals(0x0000B0C888F08080L, G34FireFont.glyph('p'));
        assertEquals(0x0000708888887000L, G34FireFont.glyph('o'));
        assertEquals(0L, G34FireFont.glyph(' '));
        assertEquals(0x0000000000008000L, G34FireFont.glyph('.'));

        assertEquals(0x88, G34FireFont.rowBits('W', 0));
        assertEquals(0x00, G34FireFont.rowBits('W', 7));
        assertEquals(0x70, G34FireFont.rowBits('e', 2));

        // MSB first: the 'W' legs are at columns 0 and 4.
        assertTrue(G34FireFont.pixel('W', 0, 0));
        assertFalse(G34FireFont.pixel('W', 0, 1));
        assertTrue(G34FireFont.pixel('W', 0, 4));
        // The period is a single bottom-left pixel.
        assertTrue(G34FireFont.pixel('.', 6, 0));
        assertEquals(1, G34FireFont.pixelCount('.'));
        assertEquals(0, G34FireFont.pixelCount(' '));
        assertEquals(17, G34FireFont.pixelCount('W'));
        assertEquals(15, G34FireFont.pixelCount('e'));
        assertThrows(IndexOutOfBoundsException.class, () -> G34FireFont.rowBits('W', 8));
        assertThrows(IndexOutOfBoundsException.class, () -> G34FireFont.pixel('W', 0, 8));
    }

    @Test
    @DisplayName("all 95 printable ASCII characters have a glyph")
    void printableAsciiCoverage() {
        for (char ch = G34FireFont.FIRST_CHAR; ch <= G34FireFont.LAST_CHAR; ch++) {
            assertTrue(G34FireFont.hasGlyph(ch), "missing glyph for U+" + Integer.toHexString(ch));
            if (ch != ' ') {
                assertTrue(G34FireFont.pixelCount(ch) > 0, "blank glyph for '" + ch + "'");
            }
        }
        // The space is the (only) all-zero glyph of the printable range.
        assertEquals(0, G34FireFont.pixelCount(' '));
        assertFalse(G34FireFont.hasGlyph((char) 0x1F));
        assertFalse(G34FireFont.hasGlyph((char) 0x7F));
        assertEquals(0L, G34FireFont.glyph((char) 0x7F));
    }

    @Test
    @DisplayName("the message has 361 lit pixels = 2888 fire blocks")
    void messagePixelCount() {
        assertEquals(361, G34FireFont.MESSAGE_PIXELS);
        assertEquals(361, G34FireFont.messagePixels());
        assertEquals(2888, G34FireFont.MESSAGE_FIRE_BLOCKS);
        assertEquals(G34FireFont.MESSAGE_PIXELS * 8, G34FireFont.MESSAGE_FIRE_BLOCKS);
        // 'W' is 17 pixels, and the five spaces are the only blank characters.
        int blank = 0;
        for (int i = 0; i < G34FireFont.MESSAGE.length(); i++) {
            if (G34FireFont.pixelCount(G34FireFont.MESSAGE.charAt(i)) == 0) {
                blank++;
            }
        }
        assertEquals(5, blank, "the message has five spaces");
    }

    @Test
    @DisplayName("each font pixel is a 2x2x2 cube at 2*coord + (2*v|100)")
    void blockCoordinates() {
        // x = 16 * charIndex + 2 * column, y = 100 - 2 * row, z = 0 (+1 for the second half).
        assertEquals(0, G34FireFont.pixelX(0, 0));
        assertEquals(2, G34FireFont.pixelX(0, 1));
        assertEquals(16, G34FireFont.pixelX(1, 0), "one character is exactly one chunk");
        assertEquals(16 * 35 + 2 * 7, G34FireFont.pixelX(35, 7));
        assertEquals(100, G34FireFont.pixelY(0));
        assertEquals(98, G34FireFont.pixelY(1));
        assertEquals(86, G34FireFont.pixelY(7));
        assertEquals(0, G34FireFont.pixelZ());

        assertEquals(2, G34FireFont.PIXEL_SCALE);
        assertEquals(16, G34FireFont.CHUNK_WIDTH);

        // Whole-message bounding box: x 0..575, y 86..101, z 0..1.
        assertEquals(0, G34FireFont.minX());
        assertEquals(575, G34FireFont.maxX());
        assertEquals(86, G34FireFont.minY());
        assertEquals(101, G34FireFont.maxY());
        assertEquals(575 - 0 + 1, 16 * 36);
        assertEquals(101 - 86 + 1, 16);
    }

    @Test
    @DisplayName("G34 registers as 'message' with a platform in front of the text")
    void registersThroughTheFrameworkTable() {
        assertEquals("net.jhjack.infinity.world.special.g34.G34Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G34));
        assertEquals("message", SpecialDimensionIds.name(SpecialDimensionIds.G34));
        assertEquals(2003598857, SpecialDimensionIds.G34);

        G34Dimension.register();
        SpecialDimension dimension = SpecialDimensions.forId(SpecialDimensionIds.G34);
        assertNotNull(dimension, "G34 must be registered by G34Dimension.register()");
        assertSame(G34Dimension.instance(), dimension);
        assertEquals("message", dimension.name());
        // The void world has no floor: a fixed spawn plus a 3x3 platform in front of the text.
        assertNotNull(dimension.spawn());
        assertTrue(dimension.platformAtSpawn());
        assertFalse(dimension.usesGeneratedBiomes(), "a void dimension must not pollute _generated");
        assertEquals(G34Dimension.SPAWN_X, dimension.spawn().getX());
        assertEquals(G34Dimension.SPAWN_Y, dimension.spawn().getY());
        assertEquals(G34Dimension.SPAWN_Z, dimension.spawn().getZ());
        // The platform is at the feet of the player, in the middle of the 86..101 text band.
        assertTrue(dimension.spawn().getY() > G34FireFont.minY());
        assertTrue(dimension.spawn().getY() < G34FireFont.maxY());
        assertEquals("message (2003598857)", dimension.describe());
    }
}
