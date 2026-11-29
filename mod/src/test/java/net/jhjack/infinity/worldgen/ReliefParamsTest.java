package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for the pure parameter mapping of the relief rebuild.
 *
 * <p>{@link ReliefTuning} needs a live registry, but the mapping that decides "how much of the
 * mountain remains" is pure arithmetic and is the part the user complained about; it is pinned
 * here so a later tweak cannot silently turn {@code gentle=0.45} into a flat world again.
 */
class ReliefParamsTest {

    @Test
    @DisplayName("gentle=0 is the identity; the router is not rebuilt")
    void gentleZeroIsIdentity() {
        assertTrue(ReliefParams.fromGentle(0.0D).isIdentity());
        assertTrue(ReliefParams.NONE.isIdentity());
        assertEquals(1.0F, ReliefParams.NONE.relief());
    }

    @Test
    @DisplayName("gentle=0.45 keeps 55% of the relief and smooths the noise")
    void gentle045() {
        ReliefParams p = ReliefParams.fromGentle(0.45D);
        assertEquals(0.55F, p.relief(), 1.0e-6F);
        assertEquals(4.60F, p.sharpness(), 1.0e-6F);
        assertEquals(0.55F, p.jaggedness(), 1.0e-6F);
        assertEquals(0.64F, p.baseFreq(), 1.0e-6F);
        assertEquals(2, p.cellXZ());
        assertEquals(4, p.cellY());
        assertTrue(p.caves(), "vanilla caves stay enabled");
    }

    @Test
    @DisplayName("gentle=0.8 stops at relief 0.4 instead of flattening the world")
    void gentleLimitsRelief() {
        assertEquals(0.40F, ReliefParams.fromGentle(0.8D).relief(), 1.0e-6F);
        assertEquals(0.40F, ReliefParams.fromGentle(0.95D).relief(), 1.0e-6F);
        // A 171-block mountain at relief 0.4 is ~106, not ~85: still a mountain.
        assertTrue(ReliefParams.fromGentle(0.95D).relief() >= 0.40F);
    }

    @Test
    @DisplayName("smooth is the aggressive preset: lower, broader and no jagged spline")
    void smoothPreset() {
        assertEquals(0.50F, ReliefParams.SMOOTH.relief(), 1.0e-6F);
        assertEquals(5.00F, ReliefParams.SMOOTH.sharpness(), 1.0e-6F);
        assertEquals(0.0F, ReliefParams.SMOOTH.jaggedness(), 1.0e-6F);
        assertEquals(0.50F, ReliefParams.SMOOTH.baseFreq(), 1.0e-6F);
        assertEquals(2, ReliefParams.SMOOTH.cellXZ());
        assertEquals(4, ReliefParams.SMOOTH.cellY());
        assertFalse(ReliefParams.SMOOTH.isIdentity());
    }

    @Test
    @DisplayName("caves=false is not the identity (the rebuild removes the vanilla cave graph)")
    void cavesArePartOfTheIdentity() {
        ReliefParams noCaves = new ReliefParams(1.0F, 1.0F, 1.0F, 1.0F, 1.0F, false);
        assertFalse(noCaves.isIdentity());
        assertNotEquals(ReliefParams.NONE, noCaves);
    }

    @Test
    @DisplayName("the key tag distinguishes jagged=0 from the default and from the old 1/1000 tag")
    void tagsAreDistinct() {
        ReliefParams noJag = new ReliefParams(1.0F, 1.0F, 0.0F, 1.0F, 1.0F, true);
        ReliefParams tinyJag = new ReliefParams(1.0F, 1.0F, 0.001F, 1.0F, 1.0F, true);
        assertNotEquals(noJag.tag(), tinyJag.tag());
        assertTrue(noJag.tag().contains("_jg0"));
        assertTrue(tinyJag.tag().contains("_jg1"));
    }
}
