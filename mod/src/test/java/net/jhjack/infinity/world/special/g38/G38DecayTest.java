package net.jhjack.infinity.world.special.g38;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link G38Decay}: the distance → radius/count formulas of 20w14's decay dimension, and the
 * overflow that crashed the original.
 *
 * <p>These are the exact numbers the per-chunk swap loop uses; the swaps themselves need a
 * {@code WorldGenLevel} and are exercised on the server.
 */
class G38DecayTest {

    @Test
    @DisplayName("k = chunkX² + chunkZ², in 64-bit arithmetic")
    void distanceSquared() {
        assertEquals(0L, G38Decay.distanceSq(0, 0));
        assertEquals(1L, G38Decay.distanceSq(1, 0));
        assertEquals(1L, G38Decay.distanceSq(0, -1));
        assertEquals(2L, G38Decay.distanceSq(1, 1));
        assertEquals(2_000_000L, G38Decay.distanceSq(1_000, 1_000));
        // The spawn chunk is the only one with k = 0, so it is the only one that never decays.
        assertEquals(1, G38Decay.swapCountBound(G38Decay.distanceSq(0, 0)));
    }

    @Test
    @DisplayName("the swap radius is min(floor(sqrt(k) / 3 + 1), 16)")
    void swapRadiusMatchesTheFormula() {
        assertEquals(1, G38Decay.swapRadius(0), "sqrt(0)/3 + 1 = 1");
        assertEquals(1, G38Decay.swapRadius(1), "1/3 + 1 = 1.33 -> 1");
        assertEquals(1, G38Decay.swapRadius(8), "sqrt(8)=2.83 / 3 + 1 = 1.94 -> 1");
        assertEquals(2, G38Decay.swapRadius(9), "sqrt(9)/3 + 1 = 2");
        assertEquals(2, G38Decay.swapRadius(35), "sqrt(35)=5.9 / 3 + 1 = 2.97 -> 2");
        assertEquals(3, G38Decay.swapRadius(36), "sqrt(36)/3 + 1 = 3");
        assertEquals(5, G38Decay.swapRadius(144), "12/3 + 1 = 5");
        assertEquals(16, G38Decay.swapRadius(225 * 9), "capped at 16");
        assertEquals(16, G38Decay.swapRadius(Long.MAX_VALUE), "capped at 16, no overflow");
    }

    @Test
    @DisplayName("the swap count bound is max(1, min(k / 2 + 1, 32768))")
    void swapCountBoundMatchesTheFormula() {
        assertEquals(1, G38Decay.swapCountBound(0), "nextInt(1) = 0 swaps at the spawn chunk");
        assertEquals(1, G38Decay.swapCountBound(1));
        assertEquals(2, G38Decay.swapCountBound(2));
        assertEquals(51, G38Decay.swapCountBound(100));
        assertEquals(G38Decay.MAX_SWAPS, G38Decay.swapCountBound(1L << 20));
        assertEquals(G38Decay.MAX_SWAPS, G38Decay.swapCountBound(Long.MAX_VALUE));
        for (long k = 0; k < 5_000; k++) {
            int bound = G38Decay.swapCountBound(k);
            assertTrue(bound >= 1 && bound <= G38Decay.MAX_SWAPS, "bound " + bound + " for k=" + k);
        }
    }

    @Test
    @DisplayName("the original's int overflow no longer throws (46341 chunks = 741456 blocks)")
    void highCoordinatesDoNotCrash() {
        // int k = 46341² overflows to a negative number in the original; nextInt(negative) throws
        // IllegalArgumentException and kills the chunk generator. The port keeps the formula valid.
        int chunkX = 46_341;
        long k = G38Decay.distanceSq(chunkX, 0);
        assertTrue(k > Integer.MAX_VALUE, "the original's int would have overflowed here");
        assertEquals(16, G38Decay.swapRadius(k));
        assertEquals(G38Decay.MAX_SWAPS, G38Decay.swapCountBound(k));

        // Very large (but valid) chunk coordinates, including the int extremes.
        for (int x : new int[] {46_341, 100_000, 30_000_000, Integer.MAX_VALUE}) {
            for (int z : new int[] {-46_341, -100_000, -30_000_000, Integer.MIN_VALUE + 1}) {
                long distance = G38Decay.distanceSq(x, z);
                assertTrue(distance >= 0, "distanceSq(" + x + "," + z + ") = " + distance);
                assertTrue(G38Decay.swapRadius(distance) >= 1);
                assertTrue(G38Decay.swapCountBound(distance) >= 1);
            }
        }
    }

    @Test
    @DisplayName("drawSwapCount stays inside the bound and consumes the RNG")
    void drawSwapCount() {
        RandomSource random = RandomSource.create(0L);
        for (int i = 0; i < 200; i++) {
            long k = i * 37L;
            int bound = G38Decay.swapCountBound(k);
            int drawn = G38Decay.drawSwapCount(random, k);
            assertTrue(drawn >= 0 && drawn < bound, "drawn " + drawn + " not in [0, " + bound + ")");
        }
        assertEquals(0, G38Decay.drawSwapCount(RandomSource.create(1L), 0), "nextInt(1) is always 0");
    }

    @Test
    @DisplayName("the constants are the original's 16 and 32768")
    void originalConstants() {
        assertEquals(16, G38Decay.MAX_RADIUS);
        assertEquals(32768, G38Decay.MAX_SWAPS);
        assertEquals(5, G38Decay.HEIGHT_HEADROOM);
        assertEquals(16, G38Decay.CHUNK);
    }

    @Test
    @DisplayName("the vertical draw spans the whole column: minY + nextInt(height - minY + 5)")
    void verticalDrawCoversTheWholeColumn() {
        // 1.16: nextInt(height + 5) with the world bottom at 0.
        assertEquals(69, G38Decay.yRange(0, 64), "a 1.16 column: 64 + 5");
        assertEquals(1, G38Decay.yRange(0, -100), "the bound is never zero or negative");
        assertEquals(1, G38Decay.yRange(-64, -400));

        // 26.3: the world bottom is -64, so the same column spans the whole 384-high world.
        assertEquals(133, G38Decay.yRange(-64, 64), "64 - (-64) + 5");
        assertEquals(389, G38Decay.yRange(-64, 320), "a column at the build limit");

        RandomSource random = RandomSource.create(7L);
        boolean sawNegative = false;
        boolean sawSurface = false;
        for (int i = 0; i < 20_000; i++) {
            int y = G38Decay.swapY(random, -64, 64);
            assertTrue(y >= -64, "y below the world floor: " + y);
            assertTrue(y < 64 + 5, "y above the column: " + y);
            sawNegative |= y < 0;
            sawSurface |= y >= 60;
        }
        assertTrue(sawNegative, "the draw must reach the 26.3 world's lower half");
        assertTrue(sawSurface, "the draw must reach the surface");
    }
}
