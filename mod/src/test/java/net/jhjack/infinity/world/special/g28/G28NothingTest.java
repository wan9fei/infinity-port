package net.jhjack.infinity.world.special.g28;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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
 * Tests for 20w14inf's {@code G28} ({@code /warp nothing}): the pi-derived easter-egg coordinates, the
 * sign text and the dimension registration.
 *
 * <p>Only the pure layout is exercised here; the in-game behaviour (a void world with one grass block
 * and one acacia sign at chunk {@code 31415/92653}) is verified on a real server and reported in
 * {@code BATCH-F1-REPORT.md}.
 */
class G28NothingTest {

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
    @DisplayName("the chunk coordinates are the first ten decimals of pi")
    void chunkCoordinatesArePi() {
        assertEquals(31415, G28NothingLayout.CHUNK_X);
        assertEquals(92653, G28NothingLayout.CHUNK_Z);

        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            digits.append(G28NothingLayout.piDigit(i));
        }
        // pi = 3.1415926535...: the two coordinates are the first and the next five of those digits,
        // so concatenating them gives the first ten digits of pi (with the leading 3).
        assertEquals("1415926535", digits.toString());
        assertEquals("3141592653", ("3" + digits).substring(0, 10));
        assertEquals(G28NothingLayout.CHUNK_X, Integer.parseInt(("3" + digits).substring(0, 5)));
        assertEquals(G28NothingLayout.CHUNK_Z, Integer.parseInt(digits.substring(4, 9)));
    }

    @Test
    @DisplayName("the block coordinates are chunk * 16: (502640, ?, 1482448)")
    void blockCoordinatesAreChunkTimesSixteen() {
        assertEquals(502640, G28NothingLayout.BLOCK_X);
        assertEquals(1482448, G28NothingLayout.BLOCK_Z);
        assertEquals(G28NothingLayout.CHUNK_X * 16, G28NothingLayout.BLOCK_X);
        assertEquals(G28NothingLayout.CHUNK_Z * 16, G28NothingLayout.BLOCK_Z);

        assertEquals(502640, G28NothingLayout.grassPos().getX());
        assertEquals(99, G28NothingLayout.grassPos().getY());
        assertEquals(1482448, G28NothingLayout.grassPos().getZ());

        assertEquals(502640, G28NothingLayout.signPos().getX());
        assertEquals(100, G28NothingLayout.signPos().getY());
        assertEquals(1482448, G28NothingLayout.signPos().getZ());

        // The sign sits directly on the grass block.
        assertEquals(G28NothingLayout.GRASS_Y + 1, G28NothingLayout.SIGN_Y);
        assertEquals(G28NothingLayout.grassPos().above(), G28NothingLayout.signPos());
    }

    @Test
    @DisplayName("the sign says 'Ha! I lied!' / 'This isn't nothing!'")
    void signText() {
        assertEquals("Ha! I lied!", G28NothingLayout.SIGN_LINE_1);
        assertEquals("This isn't nothing!", G28NothingLayout.SIGN_LINE_2);
        assertNotEquals(G28NothingLayout.SIGN_LINE_1, G28NothingLayout.SIGN_LINE_2);
    }

    @Test
    @DisplayName("only chunk (31415, 92653) carries the easter egg")
    void onlyTheOneChunkIsSpecial() {
        assertTrue(G28NothingLayout.isEasterEggChunk(31415, 92653));
        assertFalse(G28NothingLayout.isEasterEggChunk(92653, 31415));
        assertFalse(G28NothingLayout.isEasterEggChunk(31415, 92654));
        assertFalse(G28NothingLayout.isEasterEggChunk(31416, 92653));
        assertFalse(G28NothingLayout.isEasterEggChunk(0, 0));
    }

    @Test
    @DisplayName("the arrival point is the grass block, so the player does not fall")
    void spawnIsOnTheGrassBlock() {
        assertEquals(G28NothingLayout.BLOCK_X, G28NothingLayout.spawn().getX());
        assertEquals(G28NothingLayout.SIGN_Y, G28NothingLayout.spawn().getY());
        assertEquals(G28NothingLayout.BLOCK_Z, G28NothingLayout.spawn().getZ());
        assertEquals(G28NothingLayout.grassPos().above(), G28NothingLayout.spawn());
        // The 1.16 void world is 256 blocks high and starts at 0.
        assertEquals(0, G28NothingLayout.MIN_Y);
        assertEquals(256, G28NothingLayout.HEIGHT);
        assertEquals(256, G28NothingLayout.LOGICAL_HEIGHT);
        // SpecialDimensionBase(level, type, 1.5F)
        assertEquals(1.5F, G28NothingLayout.AMBIENT_LIGHT, 0.0F);
    }

    @Test
    @DisplayName("G28 registers as 'nothing' through the framework class name")
    void registersThroughTheFrameworkTable() {
        assertEquals("net.jhjack.infinity.world.special.g28.G28Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G28));
        assertEquals("nothing", SpecialDimensionIds.name(SpecialDimensionIds.G28));
        assertEquals(1036032341, SpecialDimensionIds.G28);

        G28Dimension.register();
        SpecialDimension dimension = SpecialDimensions.forId(SpecialDimensionIds.G28);
        assertNotNull(dimension, "G28 must be registered by G28Dimension.register()");
        assertSame(G28Dimension.instance(), dimension);
        assertEquals("nothing", dimension.name());
        assertEquals(G28NothingLayout.spawn(), dimension.spawn());
        assertFalse(dimension.platformAtSpawn(), "the grass block is the floor - no platform");
        assertFalse(dimension.usesGeneratedBiomes(), "a void dimension must not pollute _generated");
        assertFalse(dimension.holes());
        assertEquals("nothing (1036032341)", dimension.describe());
    }

    @Test
    @DisplayName("register() is idempotent and first-wins")
    void registrationIsIdempotent() {
        assertTrue(SpecialDimensionRegistry.register(G28Dimension.instance()));
        // A second registration of the same id is refused (first wins).
        assertFalse(SpecialDimensionRegistry.register(G28Dimension.instance()));
        assertEquals(1, SpecialDimensionRegistry.size());
        assertNull(SpecialDimensions.forId(SpecialDimensionIds.G01));
    }
}
