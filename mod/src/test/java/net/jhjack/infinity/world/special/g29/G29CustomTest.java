package net.jhjack.infinity.world.special.g29;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Tests for 20w14inf's {@code G29} ({@code /warp custom}): the black/yellow hazard-stripe formula, the
 * two floating signs and the dimension registration.
 *
 * <p>The 16³ stripe cube itself needs a chunk; the formula below is the whole pattern, so the in-game
 * pass only has to prove that it is written at {@code y = 0..15} of every chunk.
 */
class G29CustomTest {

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
    @DisplayName("a block is black iff (x + y + z) & 2 == 0, i.e. a period-4 3D pattern")
    void stripeFormula() {
        // (0,0,0) is black; the pattern repeats every 4 blocks along every axis.
        assertTrue(G29CustomLayout.isBlack(0, 0, 0));
        assertTrue(G29CustomLayout.isBlack(1, 0, 0));
        assertFalse(G29CustomLayout.isBlack(2, 0, 0));
        assertFalse(G29CustomLayout.isBlack(3, 0, 0));
        assertTrue(G29CustomLayout.isBlack(4, 0, 0));
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    boolean black = G29CustomLayout.isBlack(x, y, z);
                    assertEquals(black, G29CustomLayout.isBlack(x + 4, y, z), "period 4 in x");
                    assertEquals(black, G29CustomLayout.isBlack(x, y + 4, z), "period 4 in y");
                    assertEquals(black, G29CustomLayout.isBlack(x, y, z + 4), "period 4 in z");
                    // +2 on the sum flips bit 1, so a diagonal step of (1,1,0) toggles black/yellow.
                    assertNotEquals(black, G29CustomLayout.isBlack(x + 1, y + 1, z),
                            "(x+1)+(y+1)+z = sum + 2 toggles the stripe");
                }
            }
        }
    }

    @Test
    @DisplayName("half of the 4096 blocks of a chunk are black, half yellow")
    void stripesAreHalfAndHalf() {
        int black = 0;
        int yellow = 0;
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    if (G29CustomLayout.isBlack(x, y, z)) {
                        black++;
                    } else {
                        yellow++;
                    }
                }
            }
        }
        assertEquals(4096, black + yellow);
        assertEquals(2048, black);
        assertEquals(2048, yellow);
        // Every column of the cube has exactly 8 black layers out of 16.
        assertEquals(8, blackLayersInColumn(7, 11));
    }

    private static int blackLayersInColumn(int x, int z) {
        int layers = 0;
        for (int y = 0; y < G29CustomLayout.STRIPE_HEIGHT; y++) {
            if (G29CustomLayout.isBlack(x, y, z)) {
                layers++;
            }
        }
        return layers;
    }

    @Test
    @DisplayName("the stripes fill y = 0..15 and nothing else")
    void stripeHeight() {
        assertEquals(16, G29CustomLayout.STRIPE_HEIGHT);
        assertTrue(G29CustomLayout.isStripeY(0));
        assertTrue(G29CustomLayout.isStripeY(15));
        assertFalse(G29CustomLayout.isStripeY(-1));
        assertFalse(G29CustomLayout.isStripeY(16));
        // The signs float above the terrain: 17 and 18 are two and three blocks above its top.
        assertEquals(15, G29CustomLayout.STRIPE_MAX_Y);
        assertEquals(G29CustomLayout.STRIPE_MAX_Y + 2, G29CustomLayout.SIGN_IOU_Y);
        assertEquals(G29CustomLayout.STRIPE_MAX_Y + 3, G29CustomLayout.SIGN_UNDER_Y);
    }

    @Test
    @DisplayName("the two signs: 'IOU 1x Custom Worlds' below 'UNDER CONSTRUCTION'")
    void signLayout() {
        assertEquals("IOU", G29CustomLayout.SIGN_IOU_LINE_1);
        assertEquals("1x Custom Worlds", G29CustomLayout.SIGN_IOU_LINE_2);
        assertEquals("UNDER", G29CustomLayout.SIGN_UNDER_LINE_1);
        assertEquals("CONSTRUCTION", G29CustomLayout.SIGN_UNDER_LINE_2);

        assertEquals(0, G29CustomLayout.iouSignPos().getX());
        assertEquals(17, G29CustomLayout.iouSignPos().getY());
        assertEquals(0, G29CustomLayout.iouSignPos().getZ());
        assertEquals(0, G29CustomLayout.underSignPos().getX());
        assertEquals(18, G29CustomLayout.underSignPos().getY());
        assertEquals(0, G29CustomLayout.underSignPos().getZ());
        assertEquals(G29CustomLayout.iouSignPos().above(), G29CustomLayout.underSignPos());

        assertTrue(G29CustomLayout.isSignChunk(0, 0));
        assertFalse(G29CustomLayout.isSignChunk(0, 1));
        assertFalse(G29CustomLayout.isSignChunk(1, 0));
    }

    @Test
    @DisplayName("the arrival point stands on the concrete surface, not 14 blocks above it")
    void spawnStandsOnTheTerrain() {
        assertEquals(G29CustomLayout.STRIPE_MAX_Y + 1, G29CustomLayout.SPAWN_Y);
        assertEquals(16, G29CustomLayout.spawn().getY());
        // Off the sign axis, so the player does not arrive inside a sign.
        assertTrue(G29CustomLayout.spawn().getX() != 0 || G29CustomLayout.spawn().getZ() != 0);
        // 1.16 void world of the hard-coded dimensions.
        assertEquals(0, G29CustomLayout.MIN_Y);
        assertEquals(256, G29CustomLayout.HEIGHT);
        assertEquals(1.0F, G29CustomLayout.AMBIENT_LIGHT, 0.0F);
        assertEquals(0.5F, G29CustomLayout.TIME_OF_DAY, 0.0F);
        assertEquals(30, G29CustomLayout.SPAWN_HEIGHT);
    }

    @Test
    @DisplayName("G29 registers as 'custom' through the framework class name")
    void registersThroughTheFrameworkTable() {
        assertEquals("net.jhjack.infinity.world.special.g29.G29Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G29));
        assertEquals("custom", SpecialDimensionIds.name(SpecialDimensionIds.G29));
        assertEquals(484336196, SpecialDimensionIds.G29);

        G29Dimension.register();
        SpecialDimension dimension = SpecialDimensions.forId(SpecialDimensionIds.G29);
        assertNotNull(dimension, "G29 must be registered by G29Dimension.register()");
        assertSame(G29Dimension.instance(), dimension);
        assertEquals("custom", dimension.name());
        assertEquals(G29CustomLayout.spawn(), dimension.spawn());
        assertFalse(dimension.platformAtSpawn(), "the concrete cube is the floor - no platform");
        assertFalse(dimension.usesGeneratedBiomes(), "G29 is a void dimension");
        assertEquals("custom (484336196)", dimension.describe());
    }
}
