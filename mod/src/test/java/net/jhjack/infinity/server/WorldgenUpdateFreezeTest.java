package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.InfinityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M38 generated-block/fluid freeze.
 *
 * <h2>The symptom this pins</h2>
 * The 2026-11-23 stress test found that a random dimension's generated water was still <b>flowing</b>
 * and support-dependent blocks (carpet, doors, lanterns, ...) were still popping off, even though
 * {@code worldgenSilentUpdates} and {@code worldgenSilentFluidTicks} were on. The explanation is the
 * same as for the falling-block gap: a live-level path that runs <b>after</b> the write (chunk
 * promotion, a neighbour update from a later feature step, a foreign mod's rewrite) is outside the
 * generation scope, so the generation-time filters never see it.
 *
 * <p>The fix is positional: at the two funnels ({@code updateShape} for support blocks,
 * {@code FluidState#tick} for fluids) the behaviour is frozen while no player is within the radius.
 * These tests pin the decisions, including the deliberately narrow scope ("only the air answer of a
 * shape update is replaced, so stairs/fences/redstone keep working").
 */
class WorldgenUpdateFreezeTest {

    @Test
    @DisplayName("only the 'cannot survive → air' answer is replaced, and only far from players")
    void onlyThePopOffIsFrozen() {
        // The actual symptom: a carpet decides it cannot survive and answers air.
        assertTrue(WorldgenUpdateFreeze.keepBlock(true, true, 64, true, false,
                Double.POSITIVE_INFINITY),
                "a generated support block must not vanish while nobody is near");
        assertTrue(WorldgenUpdateFreeze.keepBlock(true, true, 64, true, false, 65.0 * 65.0),
                "just outside the radius still counts as unobserved");
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, 64, true, false, 10.0),
                "a player standing next to it may see it pop, like vanilla");
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, 64, true, false, 64.0 * 64.0),
                "exactly at the radius is observed");

        // Every other shape answer must stay vanilla: stairs, fences, walls, redstone dust all
        // answer with a *non-air* state, and replacing that would stop them connecting.
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, 64, false, false,
                Double.POSITIVE_INFINITY),
                "a legitimate non-air shape result must never be replaced");
        // Air answered for air is not a pop-off (nothing to preserve).
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, 64, true, true,
                Double.POSITIVE_INFINITY));
    }

    @Test
    @DisplayName("the freeze honours the switch, the dimension kind and the radius")
    void theGuardsApply() {
        assertFalse(WorldgenUpdateFreeze.keepBlock(false, true, 64, true, false,
                Double.POSITIVE_INFINITY), "worldgenUpdateFreeze=false must disable the shape freeze");
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, false, 64, true, false,
                Double.POSITIVE_INFINITY),
                "the overworld / nether / end / G dimensions keep vanilla behaviour");
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, 0, true, false,
                Double.POSITIVE_INFINITY), "radius 0 is the documented A/B switch");
        assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, -5, true, false,
                Double.POSITIVE_INFINITY), "a negative radius must behave like 0");

        assertTrue(WorldgenUpdateFreeze.freezeFluidTick(true, true, 64, Double.POSITIVE_INFINITY),
                "generated water far from every player must not tick");
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, true, 64, 10.0),
                "water next to a player flows normally");
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(false, true, 64,
                Double.POSITIVE_INFINITY));
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, false, 64,
                Double.POSITIVE_INFINITY));
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, true, 0,
                Double.POSITIVE_INFINITY));
    }

    @Test
    @DisplayName("the two funnels share one radius, and the radius is view-sized")
    void theRadiusIsSharedAndViewSized() {
        // The shape and fluid decisions must agree on the radius, otherwise a player could see a
        // lantern pop while the water next to it is still frozen.
        for (int radius : new int[] {1, 16, 64, 256, 512}) {
            assertTrue(WorldgenUpdateFreeze.freezeFluidTick(true, true, radius,
                    (double) radius * radius + 1.0));
            assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, true, radius,
                    (double) radius * radius));
            assertTrue(WorldgenUpdateFreeze.keepBlock(true, true, radius, true, false,
                    (double) radius * radius + 1.0));
            assertFalse(WorldgenUpdateFreeze.keepBlock(true, true, radius, true, false,
                    (double) radius * radius));
        }

        assertEquals(64, InfinityConfig.DEFAULT_WORLDGEN_FREEZE_RADIUS);
        assertEquals(512, InfinityConfig.MAX_WORLDGEN_FREEZE_RADIUS);
        assertTrue(InfinityConfig.DEFAULT_WORLDGEN_FREEZE_RADIUS
                        > InfinityConfig.DEFAULT_GRAVITY_THAW_RADIUS,
                "the freeze radius is a *view* radius, the thaw radius is an *edit* radius");
    }

    @Test
    @DisplayName("the shipped defaults are on, with the documented keys")
    void theDefaults() {
        assertEquals("worldgenUpdateFreeze", InfinityConfig.WORLDGEN_UPDATE_FREEZE_KEY);
        assertEquals("infinity.worldgenUpdateFreeze",
                InfinityConfig.WORLDGEN_UPDATE_FREEZE_PROPERTY);
        assertEquals("worldgenFreezeRadius", InfinityConfig.WORLDGEN_FREEZE_RADIUS_KEY);
        assertEquals("infinity.worldgenFreezeRadius",
                InfinityConfig.WORLDGEN_FREEZE_RADIUS_PROPERTY);

        // The unconfigured test JVM has no config file, so the documented defaults must resolve.
        assertTrue(InfinityConfig.worldgenUpdateFreeze());
        assertEquals(64, InfinityConfig.worldgenFreezeRadius());
    }

    @Test
    @DisplayName("natural single cave springs and flowing streams are not frozen outside view radius")
    void caveSingleSourcesAndFlowingStreamsAreExempt() {
        assertTrue(WorldgenUpdateFreeze.freezeFluidTick(true, true, 64,
                Double.POSITIVE_INFINITY, true, false),
                "non-isolated sources (oceans/lakes) far from players must remain frozen");
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, true, 64,
                Double.POSITIVE_INFINITY, true, true),
                "natural single cave springs must be allowed to flow even outside view radius");
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, true, 64,
                Double.POSITIVE_INFINITY, false, false),
                "downstream flowing streams from cave springs must continue to flow");
        assertFalse(WorldgenUpdateFreeze.freezeFluidTick(true, true, 64,
                10.0, true, false),
                "sources near a player must flow normally");
    }

    @Test
    @DisplayName("the counters are safe with no server")
    void theCounters() {
        WorldgenUpdateFreeze.reset();
        assertEquals(0L, WorldgenUpdateFreeze.shapeFrozen());
        assertEquals(0L, WorldgenUpdateFreeze.fluidFrozen());
        // The in-game entry points must tolerate a null / foreign level instead of throwing.
        assertFalse(WorldgenUpdateFreeze.keepBlock(null, null, null, null));
        assertFalse(WorldgenUpdateFreeze.freezeFluid(null, null));
    }
}
