package net.jhjack.infinity.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the particle radius limit.
 *
 * <p>{@link ParticleRadius} touches no Minecraft type, so the boundary semantics and the system
 * property parsing are testable without a client.
 */
class ParticleRadiusTest {

    @Test
    @DisplayName("the default radius is 24 blocks (below vanilla's 32-block cut-off)")
    void defaultRadius() {
        assertEquals(24.0, ParticleRadius.DEFAULT_RADIUS);
        assertEquals(24.0, ParticleRadius.parseRadius(null));
        assertEquals(24.0, ParticleRadius.parseRadius(""));
        assertEquals(24.0, ParticleRadius.parseRadius("   "));
    }

    @Test
    @DisplayName("the radius is parsed from the system property form")
    void parsesRadius() {
        assertEquals(24.0, ParticleRadius.parseRadius("24"));
        assertEquals(48.0, ParticleRadius.parseRadius("48"), "explicitly overriding the default");
        assertEquals(24.0, ParticleRadius.parseRadius(" 24 "));
        assertEquals(24.5, ParticleRadius.parseRadius("24.5"));
        assertEquals(0.0, ParticleRadius.parseRadius("0"));
        assertEquals(-3.0, ParticleRadius.parseRadius("-3"));
    }

    @Test
    @DisplayName("invalid values fall back to the default")
    void invalidValuesFallBack() {
        assertEquals(24.0, ParticleRadius.parseRadius("abc"));
        assertEquals(24.0, ParticleRadius.parseRadius("12 blocks"));
        assertEquals(24.0, ParticleRadius.parseRadius("NaN"));
        assertEquals(24.0, ParticleRadius.parseRadius("Infinity"));
        assertEquals(24.0, ParticleRadius.parseRadius("-Infinity"));
        assertEquals(24.0, ParticleRadius.parseRadius("1e400"));
    }

    @Test
    @DisplayName("particles inside or exactly on the boundary are kept")
    void keepsInsideAndBoundary() {
        assertFalse(ParticleRadius.isOutside(0, 0, 0, 0, 0, 0, 24.0), "centre");
        assertFalse(ParticleRadius.isOutside(24, 0, 0, 0, 0, 0, 24.0), "exactly on the boundary");
        assertFalse(ParticleRadius.isOutside(-24, 0, 0, 0, 0, 0, 24.0), "boundary, negative x");
        assertFalse(ParticleRadius.isOutside(0, 24, 0, 0, 0, 0, 24.0), "boundary, y");
        assertFalse(ParticleRadius.isOutside(0, 0, -24, 0, 0, 0, 24.0), "boundary, z");
        assertFalse(ParticleRadius.isOutside(10, 10, 10, 0, 0, 0, 24.0), "inside diagonal");
    }

    @Test
    @DisplayName("particles strictly outside the sphere are culled")
    void cullsOutside() {
        assertTrue(ParticleRadius.isOutside(24.0001, 0, 0, 0, 0, 0, 24.0), "just outside");
        assertTrue(ParticleRadius.isOutside(25, 0, 0, 0, 0, 0, 24.0), "one block outside");
        assertTrue(ParticleRadius.isOutside(0, -25, 0, 0, 0, 0, 24.0), "below");
        assertTrue(ParticleRadius.isOutside(15, 15, 15, 0, 0, 0, 24.0), "outside diagonal");
        assertTrue(ParticleRadius.isOutside(1000, 64, -1000, 0, 64, 0, 24.0), "far away");
    }

    @Test
    @DisplayName("the centre is the player's eyes, not the world origin")
    void usesSuppliedCentre() {
        assertFalse(ParticleRadius.isOutside(100, 64, 100, 100, 64, 100, 24.0), "on the player");
        assertTrue(ParticleRadius.isOutside(100, 64, 100, 0, 64, 0, 24.0), "100 blocks east");
        assertFalse(ParticleRadius.isOutside(100, 64, 100, 80, 64, 100, 24.0), "20 blocks east");
    }

    @Test
    @DisplayName("zero, negative and non-finite radii disable the limit")
    void disabledRadiiCullNothing() {
        assertFalse(ParticleRadius.isOutside(1000, 0, 0, 0, 0, 0, 0.0));
        assertFalse(ParticleRadius.isOutside(1000, 0, 0, 0, 0, 0, -1.0));
        assertFalse(ParticleRadius.isOutside(1000, 0, 0, 0, 0, 0, Double.NaN));
        assertFalse(ParticleRadius.isOutside(1000, 0, 0, 0, 0, 0, Double.POSITIVE_INFINITY));
    }

    @Test
    @DisplayName("squared distance is the squared Euclidean distance")
    void squaredDistance() {
        assertEquals(0.0, ParticleRadius.squaredDistance(1, 2, 3, 1, 2, 3));
        assertEquals(25.0, ParticleRadius.squaredDistance(4, 6, 3, 1, 2, 3), 1.0e-9);
        assertEquals(3 * 24.0 * 24.0,
                ParticleRadius.squaredDistance(24, 24, 24, 0, 0, 0), 1.0e-9);
    }
}
