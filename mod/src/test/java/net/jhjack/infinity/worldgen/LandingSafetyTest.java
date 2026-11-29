package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.worldgen.SpawnFinder.ColumnProbe;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * M40 item 1: the fluid-safety contract of arrivals and of the last-resort 3×3 platform.
 *
 * <p>The playtest bug this pins (report {@code docs/research/97-m40-arrival-lava.md}): a void preset
 * dimension with {@code fluid=lava} has the {@code NoiseBasedChunkGenerator} global fluid picker fill
 * the whole bottom of the world with lava (aquifers are disabled for a void preset), up to y=-1 —
 * and the old platform fallback placed the 3×3 stone pad at the drawn target y=-7, <b>inside</b> the
 * lava, with the player spawned in it.
 *
 * <p>Only pure functions are tested here: the block access goes through
 * {@link SpawnFinder.ColumnProbe} (the same seam {@code SpawnFinderTest} uses) and the height
 * arithmetic is {@link SpawnSearchMath}. The server-level wiring (cache re-validation, portal
 * search preference) is covered by the code contract and the log evidence, not by a live
 * {@code ServerLevel} in a unit test.
 */
class LandingSafetyTest {

    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Probes
    // ---------------------------------------------------------------------------------------

    private static Map<Long, BlockState> blocks() {
        return new HashMap<>();
    }

    private static void put(Map<Long, BlockState> blocks, int x, int y, int z, BlockState state) {
        blocks.put(BlockPos.asLong(x, y, z), state);
    }

    private static void fillColumn(Map<Long, BlockState> blocks, int x, int z, int fromY, int toY,
                                   BlockState state) {
        for (int y = fromY; y <= toY; y++) {
            put(blocks, x, y, z, state);
        }
    }

    private static ColumnProbe probe(Map<Long, BlockState> blocks) {
        BlockState air = Blocks.AIR.defaultBlockState();
        return (x, y, z) -> blocks.getOrDefault(BlockPos.asLong(x, y, z), air);
    }

    private static void fillArea(Map<Long, BlockState> blocks, int fromX, int toX, int fromZ,
                                 int toZ, int fromY, int toY, BlockState state) {
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                fillColumn(blocks, x, z, fromY, toY, state);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Pure height arithmetic: the highest fluid of a neighbourhood
    // ---------------------------------------------------------------------------------------

    @Test
    void highestFluidIgnoresDryColumnsAndPicksTheWettestOne() {
        assertEquals(SpawnSearchMath.NO_FLUID, SpawnSearchMath.highestFluidY());
        assertEquals(SpawnSearchMath.NO_FLUID,
                SpawnSearchMath.highestFluidY(SpawnSearchMath.NO_FLUID, SpawnSearchMath.NO_FLUID));
        assertEquals(31, SpawnSearchMath.highestFluidY(12, 31, 7));
        assertEquals(31,
                SpawnSearchMath.highestFluidY(SpawnSearchMath.NO_FLUID, 31, MIN_Y));
        // A fluid at the very bottom of the world still counts as the neighbourhood top.
        assertEquals(-64, SpawnSearchMath.highestFluidY(SpawnSearchMath.NO_FLUID, -64));
    }

    // ---------------------------------------------------------------------------------------
    // Pure height arithmetic: landing / platform dry rules
    // ---------------------------------------------------------------------------------------

    @Test
    void aLandingIsDryOnlyWhileTheHighestNeighbourhoodFluidIsBelowTheFeet() {
        assertTrue(SpawnSearchMath.landingDry(66, SpawnSearchMath.NO_FLUID));
        assertTrue(SpawnSearchMath.landingDry(66, 65), "a fluid below the feet cannot flow up");
        assertFalse(SpawnSearchMath.landingDry(66, 66), "a fluid at the feet row flows in");
        assertFalse(SpawnSearchMath.landingDry(66, 67), "a fluid at the head row flows in");
        assertFalse(SpawnSearchMath.landingDry(66, 90), "a fluid above the head flows down onto it");
    }

    @Test
    void aPlatformMustStandTwoBlocksAboveTheFluidSurface() {
        assertTrue(SpawnSearchMath.platformDry(100, SpawnSearchMath.NO_FLUID));
        assertTrue(SpawnSearchMath.platformDry(31, 29), "exactly two blocks of clearance");
        assertFalse(SpawnSearchMath.platformDry(30, 29),
                "one block above is inside the fluid's spread range");
        assertFalse(SpawnSearchMath.platformDry(29, 29), "the platform row itself is the fluid");
        assertFalse(SpawnSearchMath.platformDry(28, 29), "the platform row inside the fluid");
    }

    // ---------------------------------------------------------------------------------------
    // Pure height arithmetic: the platform feet y
    // ---------------------------------------------------------------------------------------

    @Test
    void aDryNeighbourhoodKeepsTheFamilyHeight() {
        assertEquals(64,
                SpawnSearchMath.platformFeetY(64, SpawnSearchMath.NO_FLUID, MIN_Y, MAX_Y).intValue());
        // A fluid far below the platform does not move it either: only the neighbourhood top matters.
        assertEquals(64, SpawnSearchMath.platformFeetY(64, 10, MIN_Y, MAX_Y).intValue());
    }

    @Test
    void theLavaOceanIncidentIsRaisedOutOfTheLava() {
        // The M40 incident (infinity:dim_1447498693): void preset with fluid=lava -> the global fluid
        // picker fills y < 0 with lava, so the 5x5 neighbourhood top is y=-1 while the drawn arrival
        // target was y=-7. The platform (feet - 1) must end two blocks above the lava top.
        Integer feet = SpawnSearchMath.platformFeetY(-7, -1, MIN_Y, MAX_Y);
        assertNotNull(feet);
        assertEquals(2, feet.intValue(), "feet = fluidTop + 1 + PLATFORM_FLUID_CLEARANCE");
        int platformY = feet.intValue() - 1;
        assertEquals(1, platformY, "the platform block row is one below the feet");
        assertTrue(SpawnSearchMath.platformDry(platformY, -1));
        assertFalse(SpawnSearchMath.platformDry(platformY - 1, -1),
                "one row lower would not have the required clearance");
    }

    @Test
    void aPlatformIsRaisedByTheMinimumAmountNeeded() {
        // A fluid at the platform's own row: exactly PLATFORM_FLUID_CLEARANCE rows are added.
        assertEquals(-4, SpawnSearchMath.platformFeetY(-7, -7, MIN_Y, MAX_Y).intValue());
        // A fluid three rows above the platform's row: same amount.
        assertEquals(-1, SpawnSearchMath.platformFeetY(-7, -4, MIN_Y, MAX_Y).intValue());
    }

    @Test
    void theRaisedPlatformStillHonoursTheBottomMargin() {
        int lowestFeet = MIN_Y + SpawnSearchMath.MIN_ABOVE_BOTTOM + 1;
        assertEquals(lowestFeet,
                SpawnSearchMath.platformFeetY(MIN_Y - 100, SpawnSearchMath.NO_FLUID, MIN_Y, MAX_Y)
                        .intValue());
        assertEquals(lowestFeet,
                SpawnSearchMath.platformFeetY(MIN_Y - 100, MIN_Y - 100, MIN_Y, MAX_Y).intValue());
    }

    @Test
    void aBoxWhoseTopIsFluidHasNoSafePlatformRow() {
        // fluidTop = maxY - 3 needs feet at maxY, the box can only offer maxY - 2 -> null.
        assertNull(SpawnSearchMath.platformFeetY(MAX_Y - 4, MAX_Y - 3, MIN_Y, MAX_Y));
        // A fluid at the very top of the box is just as hopeless.
        assertNull(SpawnSearchMath.platformFeetY(MAX_Y - 4, MAX_Y - 1, MIN_Y, MAX_Y));
        // One row lower and the top row is still usable (exactly the clearance).
        assertEquals(MAX_Y - 2,
                SpawnSearchMath.platformFeetY(MAX_Y - 4, MAX_Y - 5, MIN_Y, MAX_Y).intValue());
        // The top of the box is the hard limit of a dry platform.
        assertEquals(MAX_Y - 2,
                SpawnSearchMath.platformFeetY(MAX_Y + 100, SpawnSearchMath.NO_FLUID, MIN_Y, MAX_Y)
                        .intValue());
    }

    @Test
    void aBogusFluidTopCannotOverflowIntoASafeAnswer() {
        assertNull(SpawnSearchMath.platformFeetY(0, Integer.MAX_VALUE, MIN_Y, MAX_Y));
        assertEquals(MAX_Y - 2,
                SpawnSearchMath.platformFeetY(Integer.MAX_VALUE, SpawnSearchMath.NO_FLUID, MIN_Y,
                        MAX_Y).intValue());
    }

    // ---------------------------------------------------------------------------------------
    // The 5x5 dry-neighbourhood rule (pure over the block probe)
    // ---------------------------------------------------------------------------------------

    @Test
    void theDryNeighbourhoodRuleCoversThe3x3PadPlusItsRing() {
        Map<Long, BlockState> blocks = blocks();
        ColumnProbe probe = probe(blocks);
        assertTrue(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0), "an empty area is dry");

        // The 3x3 pad itself: a fluid at the head row is a flow-in source.
        put(blocks, 1, 67, 1, Blocks.LAVA.defaultBlockState());
        assertFalse(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0));

        // The one-block ring around the 3x3 pad counts too.
        blocks.clear();
        put(blocks, 2, 66, 0, Blocks.WATER.defaultBlockState());
        assertFalse(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0));

        // Three columns away is outside the 5x5 and is not a flow-in source for this tick.
        blocks.clear();
        put(blocks, 3, 66, 0, Blocks.LAVA.defaultBlockState());
        assertTrue(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0));

        // A fluid below the feet row is not part of the check (liquid cannot flow up).
        blocks.clear();
        put(blocks, 0, 65, 0, Blocks.LAVA.defaultBlockState());
        assertTrue(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0));
    }

    @Test
    void thePlatformAreaRuleChecksThePlatformRowAndTheTwoAirRows() {
        Map<Long, BlockState> blocks = blocks();
        ColumnProbe probe = probe(blocks);
        assertTrue(SpawnFinder.dryPlatformArea(probe, 0, 99, 0), "an empty area is dry");

        // A fluid under the platform row is allowed: the platform is solid, so it does not flow up.
        put(blocks, 0, 98, 0, Blocks.LAVA.defaultBlockState());
        assertTrue(SpawnFinder.dryPlatformArea(probe, 0, 99, 0));

        // A fluid in the platform's own row (in any of the 5x5 columns) is the "platform in lava" bug.
        put(blocks, 2, 99, -2, Blocks.LAVA.defaultBlockState());
        assertFalse(SpawnFinder.dryPlatformArea(probe, 0, 99, 0));

        // A fluid on the second air row above the platform is a flow-in source as well.
        blocks.clear();
        put(blocks, -1, 101, 1, Blocks.WATER.defaultBlockState());
        assertFalse(SpawnFinder.dryPlatformArea(probe, 0, 99, 0));

        // The row above the air rows is outside the placement and does not matter.
        blocks.clear();
        put(blocks, 0, 102, 0, Blocks.LAVA.defaultBlockState());
        assertTrue(SpawnFinder.dryPlatformArea(probe, 0, 99, 0));
    }

    // ---------------------------------------------------------------------------------------
    // The neighbourhood fluid scan
    // ---------------------------------------------------------------------------------------

    @Test
    void theFluidScanFindsAFluidInTheRingAndNotOneOutsideIt() {
        Map<Long, BlockState> blocks = blocks();
        ColumnProbe probe = probe(blocks);
        assertTrue(SpawnFinder.fluidTopAround(probe, 0, 0, MIN_Y, MAX_Y) == SpawnSearchMath.NO_FLUID,
                "a dry neighbourhood has no fluid top");

        // The platform column itself is dry; the lava is one column over (the ring), with its top
        // two blocks above it. This is exactly the "the 3x3 platform was placed in a lava sea" case
        // the old per-column guard missed.
        fillColumn(blocks, 2, 0, MIN_Y, 0, Blocks.LAVA.defaultBlockState());
        assertEquals(0, SpawnFinder.fluidTopAround(probe, 0, 0, MIN_Y, MAX_Y));

        // Two neighbouring columns: the higher top wins.
        blocks.clear();
        fillColumn(blocks, 1, 0, MIN_Y, 2, Blocks.LAVA.defaultBlockState());
        fillColumn(blocks, 0, -2, MIN_Y, 7, Blocks.WATER.defaultBlockState());
        assertEquals(7, SpawnFinder.fluidTopAround(probe, 0, 0, MIN_Y, MAX_Y));

        // A column three blocks away is outside the 5x5 neighbourhood.
        blocks.clear();
        fillColumn(blocks, 3, 0, MIN_Y, 300, Blocks.LAVA.defaultBlockState());
        assertEquals(SpawnSearchMath.NO_FLUID,
                SpawnFinder.fluidTopAround(probe, 0, 0, MIN_Y, MAX_Y));
    }

    @Test
    void aCachedLandingIsRejectedOnceAFluidReachesItsRows() {
        // The pure half of DimensionManager#spawnFor's cache re-validation: the pre-fix cache was
        // returned unconditionally, so a player who poured lava on the old arrival point still
        // arrived there. The re-check must answer "not dry" as soon as the fluid reaches the rows.
        Map<Long, BlockState> blocks = blocks();
        ColumnProbe probe = probe(blocks);
        assertTrue(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0), "the fresh cache hits first");

        put(blocks, 0, 66, 0, Blocks.LAVA.defaultBlockState());
        assertFalse(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0),
                "a fluid at the cached feet row must invalidate the cache");

        blocks.clear();
        put(blocks, 1, 67, 0, Blocks.LAVA.defaultBlockState());
        assertFalse(SpawnFinder.dryNeighbourhood(probe, 0, 66, 0),
                "a fluid at the cached head row must invalidate the cache too");
        assertFalse(SpawnSearchMath.landingDry(66, 67));
    }

    @Test
    void aFakeFloorDecorationIsNotARealFloor() {
        // 26.3's "solid" is forceSolidOn-aware: sculk vein / glow lichen report solid while having
        // noCollision, so a player falls straight through them. The M40 relay hop landed on exactly
        // that (a sculk vein two above a lava ocean, 21:30:47 dim_227993281) and took lava damage.
        assertFalse(SpawnFinder.isRealFloor(Blocks.SCULK_VEIN.defaultBlockState(),
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO), "sculk vein is noCollision");
        assertFalse(SpawnFinder.isRealFloor(Blocks.AIR.defaultBlockState(),
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        assertFalse(SpawnFinder.isRealFloor(Blocks.WATER.defaultBlockState(),
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO));

        // Glass/ice/slime are legal floors (collision shape but not opaque) — the 1.16 ground pool.
        assertTrue(SpawnFinder.isRealFloor(Blocks.GLASS.defaultBlockState(),
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        assertTrue(SpawnFinder.isRealFloor(Blocks.STONE.defaultBlockState(),
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        // A leaf canopy has a collision shape; "brittle" is a separate rule applied by the searches.
        assertTrue(SpawnFinder.isRealFloor(Blocks.OAK_LEAVES.defaultBlockState(),
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }

    // ---------------------------------------------------------------------------------------
    // Neighbourhood arithmetic against the real void-preset fluid picker
    // ---------------------------------------------------------------------------------------

    @Test
    void theVoidPresetFluidPickerShapeIsRaisedSafely() {
        // 26.3's NoiseBasedChunkGenerator#createFluidPicker: y < min(-54, seaLevel) -> lava at the
        // bottom, else y < seaLevel -> default fluid. A void preset forces seaLevel=0, so with a lava
        // default fluid everything below y=0 (and below -54 regardless) is lava. The scan over the
        // real shape must report -1 as the neighbourhood top and the platform must leave.
        Map<Long, BlockState> blocks = blocks();
        fillArea(blocks, -2, 2, -2, 2, MIN_Y, -55, Blocks.LAVA.defaultBlockState());
        fillArea(blocks, -2, 2, -2, 2, -54, -1, Blocks.LAVA.defaultBlockState());
        ColumnProbe probe = probe(blocks);
        int fluidTop = SpawnFinder.fluidTopAround(probe, 0, 0, MIN_Y, MAX_Y);
        assertEquals(-1, fluidTop);
        Integer feet = SpawnSearchMath.platformFeetY(-7, fluidTop, MIN_Y, MAX_Y);
        assertNotNull(feet);
        assertEquals(2, feet.intValue());
    }

    // ---------------------------------------------------------------------------------------
    // "Clear the two landing rows, then gate" (M40 review R1 / finding H1)
    // ---------------------------------------------------------------------------------------

    @Test
    void thePostClearPlatformGateNeedsTwoBlocksOfFluidClearance() {
        // H1: after clearing the pad's feet/head rows, the only remaining conditions are the
        // platform clearance and the feet row — pure numbers, so the final gate is testable.
        assertTrue(SpawnSearchMath.platformLandingDryAfterClear(1, -1),
                "the M40 incident platform row (lava top -1, pad at 1)");
        assertTrue(SpawnSearchMath.platformLandingDryAfterClear(31, 29));
        assertTrue(SpawnSearchMath.platformLandingDryAfterClear(1, SpawnSearchMath.NO_FLUID));
        assertFalse(SpawnSearchMath.platformLandingDryAfterClear(30, 29),
                "one block above the fluid is not enough");
        assertFalse(SpawnSearchMath.platformLandingDryAfterClear(2, 1),
                "a fluid at the feet row (feet = platform + 1) flows onto the pad");
        assertFalse(SpawnSearchMath.platformLandingDryAfterClear(1, 0),
                "a fluid at the feet row flows onto the pad");
    }

    @Test
    void clearingTheTwoRowsTurnsAShapeFilledColumnIntoADryLanding() {
        // H1: a random shape/feature can fill the pad's feet/head rows. The clearing rule replaces
        // only non-air, non-fluid blocks — the exact semantic of DimensionManager#clearLandingRows
        // (fluids are kept; the raise/refuse decision handles them instead of digging a fluid open).
        assertFalse(SpawnSearchMath.needsLandingClear(true, false), "air stays");
        assertFalse(SpawnSearchMath.needsLandingClear(false, true),
                "a fluid is never cleared");
        assertTrue(SpawnSearchMath.needsLandingClear(false, false), "a shape block is cleared");

        // Construct the H1 scenario on the block probe: a platform at y=99 whose feet/head rows
        // (100/101) are occupied by shape stone, above a lava ocean whose top is y=97. Clearing
        // those rows (rule above) leaves a dry pad: air over our stone in the two rows, lava below.
        Map<Long, BlockState> blocks = blocks();
        fillArea(blocks, -1, 1, -1, 1, 100, 101, Blocks.STONE.defaultBlockState());
        ColumnProbe probe = probe(blocks);
        assertTrue(SpawnFinder.dryNeighbourhood(probe, 0, 100, 0),
                "the shape blocks are solid, not fluid: the dry rule alone cannot see the H1 problem");
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockState state = probe.stateAt(dx, 100 + dy, dz);
                    if (SpawnSearchMath.needsLandingClear(state.isAir(),
                            !state.getFluidState().isEmpty())) {
                        put(blocks, dx, 100 + dy, dz, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        assertTrue(SpawnFinder.dryNeighbourhood(probe(blocks), 0, 100, 0),
                "after clearing, the pad's two rows are dry");
        assertTrue(SpawnSearchMath.platformDry(99, 97), "the stone pad row clears the lava top");
        assertTrue(SpawnSearchMath.platformLandingDryAfterClear(99, 97),
                "the post-clear platform gate passes");
        assertFalse(SpawnSearchMath.platformLandingDryAfterClear(98, 97),
                "one row lower would be inside the fluid's spread range");
    }
}
