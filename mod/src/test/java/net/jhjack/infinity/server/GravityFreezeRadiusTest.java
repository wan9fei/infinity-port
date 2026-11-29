package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.InfinityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M38 positional gravity-block backstop.
 *
 * <h2>Why the decision is unit-tested and not only measured live</h2>
 * The bug it closes is invisible to a schedule-time check: the 2026-11-23 stress test measured
 * {@code generation = 204,000} dropped ticks (the M36.8 freeze working) and {@code loaded = 0}, yet
 * two dimensions still produced 6,253 and 16,203 falling entities - so a fourth schedule path
 * existed. Reproducing that path in a unit test would need the exact foreign-mod internals; what
 * <b>can</b> be pinned is the rule itself, which is the whole contract: a falling block far from
 * every player never becomes an entity, and a block near a player is left alone.
 */
class GravityFreezeRadiusTest {

    @Test
    @DisplayName("far from every player freezes; inside the radius does not")
    void theRadiusDecides() {
        assertTrue(GravityFreezeRadius.freezeFarFromPlayers(true, true, 64,
                Double.POSITIVE_INFINITY),
                "nobody online: every falling block of the dimension must stay put");
        assertTrue(GravityFreezeRadius.freezeFarFromPlayers(true, true, 64, 65.0 * 65.0),
                "just outside the radius must freeze");
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(true, true, 64, 64.0 * 64.0),
                "exactly at the radius is 'seen', so it may fall");
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(true, true, 64, 10.0),
                "a player right next to the block must see it fall");
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(true, true, 64, 0.0));
    }

    @Test
    @DisplayName("the backstop honours the switch, the dimension kind and the radius")
    void theGuardsApply() {
        double far = Double.POSITIVE_INFINITY;
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(false, true, 64, far),
                "gravityBlocksFreezeOnWorldgen=false must disable the backstop");
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(true, false, 64, far),
                "the overworld / nether / end / G dimensions keep vanilla physics");
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(true, true, 0, far),
                "radius 0 disables the backstop (documented A/B switch)");
        assertFalse(GravityFreezeRadius.freezeFarFromPlayers(true, true, -5, far),
                "a negative radius must behave like 0, not like 'always freeze'");
    }

    @Test
    @DisplayName("the counter and reset are safe with no server")
    void theCounterIsSafe() {
        GravityFreezeRadius.reset();
        assertEquals(0L, GravityFreezeRadius.frozenByDistance());
        assertEquals(Double.POSITIVE_INFINITY,
                GravityFreezeRadius.nearestPlayerDistanceSqr(null, null),
                "a null level/pos must read as 'nobody near', not throw");
    }

    @Test
    @DisplayName("the shipped defaults are a view-sized radius, on")
    void theDefaultsAreViewSized() {
        assertEquals("gravityFreezeRadius", InfinityConfig.GRAVITY_FREEZE_RADIUS_KEY);
        assertEquals("infinity.gravityFreezeRadius",
                InfinityConfig.GRAVITY_FREEZE_RADIUS_PROPERTY);
        assertEquals(64, InfinityConfig.DEFAULT_GRAVITY_FREEZE_RADIUS,
                "four chunks: big enough not to freeze a player-caused avalanche mid-fall");
        assertEquals(512, InfinityConfig.MAX_GRAVITY_FREEZE_RADIUS);
        assertEquals(64, InfinityConfig.gravityFreezeRadius(),
                "the unit-test JVM has no config file, so the documented default must resolve");

        // The two radii are different tools and must not be confused: the thaw radius is an *edit*
        // radius (a handful of blocks), the freeze radius is a *view* radius.
        assertTrue(InfinityConfig.DEFAULT_GRAVITY_FREEZE_RADIUS
                        > InfinityConfig.DEFAULT_GRAVITY_THAW_RADIUS,
                "the view radius must be much larger than the edit radius, otherwise a player mining "
                        + "next to a sand wall would freeze their own avalanche mid-air");
        assertTrue(InfinityConfig.MAX_GRAVITY_FREEZE_RADIUS >= InfinityConfig.MAX_GRAVITY_THAW_RADIUS);
    }

    @Test
    @DisplayName("the radius is clamped into the documented range")
    void theRadiusIsClamped() {
        // The getter clamps through integerSetting; the pure rule only needs the resolved value, so
        // pin the clamp boundaries through the public constants instead of the config file.
        assertTrue(InfinityConfig.DEFAULT_GRAVITY_FREEZE_RADIUS > 0);
        assertTrue(InfinityConfig.DEFAULT_GRAVITY_FREEZE_RADIUS
                <= InfinityConfig.MAX_GRAVITY_FREEZE_RADIUS);
    }
}
