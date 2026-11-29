package net.jhjack.infinity.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the enchanting-table book budget.
 *
 * <p>{@link EnchantTableBookCulling} touches no Minecraft type (block positions and camera
 * coordinates cross the API as {@code int}/{@code double}), so the radius boundary, the per-frame
 * cap arithmetic and the 32768-table fill scenario are testable on a plain JVM, without a GL
 * context or a running client.
 */
class EnchantTableBookCullingTest {

    @Test
    @DisplayName("defaults are the documented radius 8 / cap 64 / vanilla 64")
    void defaults() {
        assertEquals(8, EnchantTableBookCulling.DEFAULT_RADIUS);
        assertEquals(64, EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME);
        assertEquals(64, EnchantTableBookCulling.VANILLA_VIEW_DISTANCE,
                "26.3 BlockEntityRenderer#getViewDistance default");
        assertEquals(1024, EnchantTableBookCulling.MAX_RADIUS);
    }

    @Test
    @DisplayName("distance is measured to the block centre (+0.5), like Vec3.atCenterOf")
    void distanceIsToBlockCentre() {
        // A camera standing on the block centre sees distance 0.
        assertEquals(0.0, EnchantTableBookCulling.distanceSqrToCenter(7, 7, 7, 7.5, 7.5, 7.5));
        // Camera in the centre of the adjacent block: exactly one block away.
        assertEquals(1.0, EnchantTableBookCulling.distanceSqrToCenter(8, 7, 7, 7.5, 7.5, 7.5), 1.0e-9);
        // Camera at the block corner: 3 * 0.5² = 0.75.
        assertEquals(0.75, EnchantTableBookCulling.distanceSqrToCenter(7, 7, 7, 7.0, 7.0, 7.0), 1.0e-9);
        // One block per axis: 3 * 1² = 3.
        assertEquals(3.0, EnchantTableBookCulling.distanceSqrToCenter(1, 1, 1, 0.5, 0.5, 0.5), 1.0e-9);
    }

    @Test
    @DisplayName("books inside or exactly on the radius are kept")
    void keepsInsideAndBoundary() {
        assertFalse(EnchantTableBookCulling.isOutsideRadius(0.0, 8));
        assertFalse(EnchantTableBookCulling.isOutsideRadius(63.9999, 8), "just inside");
        assertFalse(EnchantTableBookCulling.isOutsideRadius(64.0, 8), "exactly on the boundary");
    }

    @Test
    @DisplayName("books strictly outside the radius are skipped")
    void skipsOutside() {
        assertTrue(EnchantTableBookCulling.isOutsideRadius(64.0001, 8), "just outside");
        assertTrue(EnchantTableBookCulling.isOutsideRadius(81.0, 8), "9 blocks away");
        assertTrue(EnchantTableBookCulling.isOutsideRadius(4225.0, 64), "65² = 4225 > 64² = 4096");
        assertTrue(EnchantTableBookCulling.isOutsideRadius(1_000_000.0, 8), "far away");
    }

    @Test
    @DisplayName("radius 0 (or negative) disables the radius stage")
    void disabledRadiusCullsNothing() {
        assertFalse(EnchantTableBookCulling.isOutsideRadius(1_000_000.0, 0));
        assertFalse(EnchantTableBookCulling.isOutsideRadius(1_000_000.0, -1));
    }

    @Test
    @DisplayName("the per-frame cap admits exactly maxPerFrame books")
    void budgetCap() {
        assertTrue(EnchantTableBookCulling.budgetAllows(0, 64));
        assertTrue(EnchantTableBookCulling.budgetAllows(63, 64));
        assertFalse(EnchantTableBookCulling.budgetAllows(64, 64), "64th book was the last one");
        assertFalse(EnchantTableBookCulling.budgetAllows(65, 64));
        assertTrue(EnchantTableBookCulling.budgetAllows(0, 1));
        assertFalse(EnchantTableBookCulling.budgetAllows(1, 1));
    }

    @Test
    @DisplayName("cap 0 (or negative) disables the budget stage")
    void disabledCapAllowsEverything() {
        assertTrue(EnchantTableBookCulling.budgetAllows(1_000_000, 0));
        assertTrue(EnchantTableBookCulling.budgetAllows(1_000_000, -1));
    }

    @Test
    @DisplayName("shouldSkip composes the radius first and then the budget")
    void shouldSkipComposesStages() {
        // Outside the radius: skipped regardless of the budget.
        assertTrue(EnchantTableBookCulling.shouldSkip(81.0, 8, 0, 64));
        assertTrue(EnchantTableBookCulling.shouldSkip(81.0, 8, 0, 0));
        // Inside the radius and under the cap: kept.
        assertFalse(EnchantTableBookCulling.shouldSkip(1.0, 8, 0, 64));
        // Inside the radius but the cap is exhausted: skipped.
        assertTrue(EnchantTableBookCulling.shouldSkip(1.0, 8, 64, 64));
        // Both stages off: nothing is skipped.
        assertFalse(EnchantTableBookCulling.shouldSkip(81.0, 0, 64, 0));
    }

    @Test
    @DisplayName("visibleBookCount is min(candidates, cap), and the cap-off case keeps all")
    void visibleBookCount() {
        assertEquals(0, EnchantTableBookCulling.visibleBookCount(0, 64));
        assertEquals(0, EnchantTableBookCulling.visibleBookCount(-5, 64), "defensive: negative count");
        assertEquals(50, EnchantTableBookCulling.visibleBookCount(50, 64), "under the cap");
        assertEquals(50, EnchantTableBookCulling.visibleBookCount(50, 0), "cap off keeps all 50");
        assertEquals(64, EnchantTableBookCulling.visibleBookCount(100, 64), "over the cap");
        assertEquals(100, EnchantTableBookCulling.visibleBookCount(100, 0), "cap off keeps all 100");
        assertEquals(100, EnchantTableBookCulling.visibleBookCount(100, -1), "negative cap = off");
    }

    @Test
    @DisplayName("skippedBookCount is candidates - visibleBookCount")
    void skippedBookCount() {
        assertEquals(36, EnchantTableBookCulling.skippedBookCount(100, 64));
        assertEquals(0, EnchantTableBookCulling.skippedBookCount(100, 0), "cap off skips nothing");
        assertEquals(0, EnchantTableBookCulling.skippedBookCount(10, 64), "under the cap skips nothing");
        assertEquals(0, EnchantTableBookCulling.skippedBookCount(-5, 64), "defensive: negative count");
    }

    @Test
    @DisplayName("isEnabled is true when either stage is configured")
    void isEnabled() {
        assertTrue(EnchantTableBookCulling.isEnabled(8, 64));
        assertTrue(EnchantTableBookCulling.isEnabled(8, 0));
        assertTrue(EnchantTableBookCulling.isEnabled(0, 64));
        assertFalse(EnchantTableBookCulling.isEnabled(0, 0));
    }

    @Test
    @DisplayName("the reported 32768-table fill: 2176 books inside radius 8, 64 drawn, 2112 capped")
    void fill32768Scenario() {
        // A 32x32x32 = 32768 solid fill centred on the camera at (16, 16, 16): every table is
        // within 28 blocks, i.e. inside 26.3's own 64-block shouldRender test, so vanilla draws
        // all 32768 books (~5.5M vertices/frame). The mod's default budget keeps 2176 of them
        // inside the 8-block radius and draws at most 64.
        int total = 32768;
        int insideRadius = 0;
        double cameraX = 16.0;
        double cameraY = 16.0;
        double cameraZ = 16.0;
        for (int x = 0; x < 32; x++) {
            for (int y = 0; y < 32; y++) {
                for (int z = 0; z < 32; z++) {
                    double distanceSqr = EnchantTableBookCulling.distanceSqrToCenter(x, y, z, cameraX, cameraY, cameraZ);
                    if (!EnchantTableBookCulling.isOutsideRadius(distanceSqr, EnchantTableBookCulling.DEFAULT_RADIUS)) {
                        insideRadius++;
                    }
                }
            }
        }
        assertEquals(2176, insideRadius, "gridded sphere of radius 8 in a 32³ fill");
        assertEquals(30592, total - insideRadius, "books skipped by the radius alone");
        assertEquals(64, EnchantTableBookCulling.visibleBookCount(insideRadius,
                EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME));
        assertEquals(2112, EnchantTableBookCulling.skippedBookCount(insideRadius,
                EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME), "skipped by the cap");
        assertEquals(total,
                (total - insideRadius)
                        + EnchantTableBookCulling.skippedBookCount(insideRadius,
                                EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME)
                        + EnchantTableBookCulling.visibleBookCount(insideRadius,
                                EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME),
                "the three populations partition the fill");
    }
}
