package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import org.junit.jupiter.api.Test;

/**
 * The M36.8 gravity-block freeze decisions.
 *
 * <p>Regression guard for the M36.7 incident: {@code dim_905125888} (preset {@code caves},
 * {@code ground=sand}) started 28,559 {@code FallingBlockEntity}s and 60,075 block ticks the moment
 * the player's chunks began ticking, and the 60 s watchdog killed the server. The freeze removes the
 * <b>generation/promotion side</b> of that tick population while leaving player physics untouched.
 *
 * <p>Everything asserted here is a pure decision or a plain list filter - no Minecraft level, no
 * registry bootstrap.
 */
class GravityTickGuardTest {

    /** Anything implementing the vanilla marker interface; only {@code instanceof Fallable} matters. */
    private static final class FallableStub implements Fallable {}

    private static final class PlainBlockStub {}

    @Test
    void freezingNeedsBothTheSwitchAndARandomDimension() {
        assertTrue(GravityTickGuard.shouldFreeze(true, true));
        assertFalse(GravityTickGuard.shouldFreeze(false, true), "switch off must not freeze");
        assertFalse(GravityTickGuard.shouldFreeze(true, false), "vanilla dimensions are untouched");
        assertFalse(GravityTickGuard.shouldFreeze(false, false));
    }

    @Test
    void onlyFallableBlockTicksAreFrozen() {
        FallableStub falling = new FallableStub();
        PlainBlockStub plain = new PlainBlockStub();
        // sand / gravel / concrete powder / suspicious sand / stalactites are all Fallable
        assertTrue(GravityTickGuard.shouldDropFallable(true, true, falling));
        // a fluid tick (and every ordinary block) is never dropped by this policy
        assertFalse(GravityTickGuard.shouldDropFallable(true, true, plain));
        assertFalse(GravityTickGuard.shouldDropFallable(true, true, null));
        // switch off / other dimension -> allow
        assertFalse(GravityTickGuard.shouldDropFallable(false, true, falling));
        assertFalse(GravityTickGuard.shouldDropFallable(true, false, falling));
    }

    @Test
    void theThawRadiusIsBounded() {
        assertEquals(0, GravityTickGuard.clampThawRadius(-4));
        assertEquals(0, GravityTickGuard.clampThawRadius(0));
        assertEquals(3, GravityTickGuard.clampThawRadius(3));
        assertEquals(GravityTickGuard.MAX_THAW_RADIUS,
                GravityTickGuard.clampThawRadius(GravityTickGuard.MAX_THAW_RADIUS));
        assertEquals(GravityTickGuard.MAX_THAW_RADIUS,
                GravityTickGuard.clampThawRadius(1_000_000),
                "a typo must not make the player edit scan the whole level");

        assertFalse(GravityTickGuard.shouldThaw(true, true, 0), "radius 0 = vanilla six neighbours only");
        assertTrue(GravityTickGuard.shouldThaw(true, true, 1));
        assertFalse(GravityTickGuard.shouldThaw(false, true, 3));
        assertFalse(GravityTickGuard.shouldThaw(true, false, 3));
    }

    @Test
    void aChunkDropsItsPendingGravityTicksAndKeepsEverythingElse() {
        // The pending list of a chunk that starts ticking mixes generation ticks and saved ticks.
        // The filter must remove only the Fallable ones (the fluid tick and the ordinary block tick
        // are owned by other policies and must survive).
        List<SavedTick<?>> pending = new ArrayList<>();
        PlainBlockStub ordinary = new PlainBlockStub();
        PlainBlockStub savedOrdinary = new PlainBlockStub();
        pending.add(new SavedTick<>(new FallableStub(), new net.minecraft.core.BlockPos(1, 64, 1), 2,
                TickPriority.NORMAL));
        pending.add(new SavedTick<>(ordinary, new net.minecraft.core.BlockPos(2, 64, 2), 2,
                TickPriority.NORMAL));
        pending.add(new SavedTick<>(savedOrdinary, new net.minecraft.core.BlockPos(3, 64, 3), 0,
                TickPriority.HIGH));
        pending.add(new SavedTick<>(new FallableStub(), new net.minecraft.core.BlockPos(4, 64, 4), 1,
                TickPriority.LOW));

        GravityTickContainer.Filtered result = GravityTickContainer.filter(pending);
        assertEquals(2, result.dropped());
        assertEquals(2, result.kept().size());
        // The filter must not mutate its input: a saved chunk's list is immutable (see below).
        assertEquals(4, pending.size(), "the filter must not remove from the caller's list");
        // The two survivors are the non-Fallable entries, in their original order.
        assertEquals(ordinary, result.kept().get(0).type());
        assertEquals(savedOrdinary, result.kept().get(1).type());

        // Regression for the 2026-11-23 live "Chunk load failure" reports: LevelChunkTicks receives
        // its pending list from the chunk deserialiser, which hands it List.copyOf(...). M36.8 filtered
        // it in place with Iterator#remove(), so unpackTicks threw
        // UnsupportedOperationException: ImmutableCollections.ListItr.remove and the chunk failed to
        // load (ten reports between 00:32 and 00:54). List.copyOf produces exactly that immutable
        // implementation, so this case must keep working.
        List<SavedTick<?>> immutableSource = new ArrayList<>();
        immutableSource.add(new SavedTick<>(new FallableStub(), new net.minecraft.core.BlockPos(5, 64, 5),
                2, TickPriority.NORMAL));
        immutableSource.add(new SavedTick<>(ordinary, new net.minecraft.core.BlockPos(6, 64, 6),
                0, TickPriority.HIGH));
        List<SavedTick<?>> immutable = List.copyOf(immutableSource);
        GravityTickContainer.Filtered fromImmutable = GravityTickContainer.filter(immutable);
        assertEquals(1, fromImmutable.dropped());
        assertEquals(1, fromImmutable.kept().size());
        assertEquals(ordinary, fromImmutable.kept().get(0).type());
        assertEquals(2, immutable.size(), "the immutable list itself must stay untouched");

        // Null / empty lists are a no-op (a chunk that never had ticks).
        assertFalse(GravityTickContainer.filter(null).changed());
        assertEquals(0, GravityTickContainer.filter(null).dropped());
        assertEquals(0, GravityTickContainer.filter(new ArrayList<>()).dropped());
        assertEquals(0, GravityTickContainer.filter(List.of()).dropped());

    }

    @Test
    void theDefaultConfigIsSane() {
        assertEquals("gravityBlocksFreezeOnWorldgen", InfinityConfig.GRAVITY_FREEZE_KEY);
        assertEquals("infinity.gravityBlocksFreezeOnWorldgen", InfinityConfig.GRAVITY_FREEZE_PROPERTY);
        assertEquals("gravityThawRadius", InfinityConfig.GRAVITY_THAW_RADIUS_KEY);
        assertEquals("infinity.gravityThawRadius", InfinityConfig.GRAVITY_THAW_RADIUS_PROPERTY);
        assertEquals(0, InfinityConfig.DEFAULT_GRAVITY_THAW_RADIUS);
        assertEquals(GravityTickGuard.DEFAULT_THAW_RADIUS, InfinityConfig.DEFAULT_GRAVITY_THAW_RADIUS);
        assertEquals(GravityTickGuard.MAX_THAW_RADIUS, InfinityConfig.MAX_GRAVITY_THAW_RADIUS);
        // The unconfigured test JVM has no Fabric config dir, so the documented defaults must resolve.
        assertTrue(InfinityConfig.gravityBlocksFreezeOnWorldgen());
        assertEquals(InfinityConfig.DEFAULT_GRAVITY_THAW_RADIUS, InfinityConfig.gravityThawRadius());
        assertFalse(GravityTickGuard.shouldThaw(true, true, InfinityConfig.gravityThawRadius()),
                "default thaw radius 0 must keep vanilla six-neighbour NC updates only");
        // The M36.7 budget is kept as the last-resort backstop.
        assertEquals(256, InfinityConfig.DEFAULT_FALLING_BLOCK_MAX_PER_TICK);
    }

    @Test
    void theEvidenceCountersStartAtZeroAndSummarise() {
        GravityTickGuard.clear();
        assertEquals(0L, GravityTickGuard.droppedTotal());
        assertEquals(0L, GravityTickGuard.thawedTotal());
        assertEquals(0L, GravityTickGuard.droppedBy(GravityTickGuard.Source.GENERATION));
        String summary = GravityTickGuard.summary();
        assertTrue(summary.contains("dropped=0"), summary);
        assertTrue(summary.contains("generation=0"), summary);
        assertTrue(summary.contains("postprocess=0"), summary);
        assertTrue(summary.contains("loaded=0"), summary);
        assertTrue(summary.contains("thawed=0"), summary);
    }
}
