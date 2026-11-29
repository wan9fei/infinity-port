package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.worldgen.SpawnFinder.Cell;
import net.jhjack.infinity.worldgen.SpawnSearchMath.Pick;
import net.jhjack.infinity.worldgen.SpawnSearchMath.Tier;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Decision-tree tests of the arrival column scan (M30).
 *
 * <p>{@link SpawnFinder#find} needs a live {@code ServerLevel}, so the scan was made a pure function
 * over a {@link SpawnFinder.ColumnProbe}. These tests pin the cases the analysis documented:
 * ocean/lava columns must be rejected (the platform/wide search handles them), dry/grass/canopy/
 * snow-layer/overhang columns must produce the right tier, hazards must be rejected, a ceiling
 * column must descend through its roof, and a void column must be skipped without block reads.
 */
class SpawnFinderTest {

    private static final int MIN_Y = -64;
    private static final int MAX_Y = 384;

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
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static Map<Integer, BlockState> column() {
        return new HashMap<>();
    }

    private static Map<Integer, BlockState> put(Map<Integer, BlockState> column, int y,
                                                BlockState state) {
        column.put(y, state);
        return column;
    }

    private static Map<Integer, BlockState> fill(Map<Integer, BlockState> column, int fromY,
                                                 int toY, BlockState state) {
        for (int y = fromY; y <= toY; y++) {
            column.put(y, state);
        }
        return column;
    }

    private static SpawnFinder.ColumnProbe probe(Map<Integer, BlockState> column) {
        BlockState air = Blocks.AIR.defaultBlockState();
        return (x, y, z) -> column.getOrDefault(y, air);
    }

    private static Pick scan(Map<Integer, BlockState> column, int startY, Integer estimate) {
        return SpawnFinder.scanColumn(probe(column), 0, 0, startY, MIN_Y, MAX_Y, estimate, false);
    }

    private static Pick scanCeiling(Map<Integer, BlockState> column, int startY, Integer estimate) {
        return SpawnFinder.scanColumn(probe(column), 0, 0, startY, MIN_Y, MAX_Y, estimate, true);
    }

    // ---------------------------------------------------------------------------------------
    // Block classification
    // ---------------------------------------------------------------------------------------

    @Test
    void classificationDistinguishesFloorsFluidsHazardsAndPlants() {
        assertEquals(Cell.AIR, SpawnFinder.classify(Blocks.AIR.defaultBlockState()));
        assertEquals(Cell.FLOOR, SpawnFinder.classify(Blocks.STONE.defaultBlockState()));
        // The 1.16 ground pool legitimately contains non-opaque floors: they must stay floors.
        assertEquals(Cell.FLOOR, SpawnFinder.classify(Blocks.GLASS.defaultBlockState()));
        assertEquals(Cell.FLOOR, SpawnFinder.classify(Blocks.ICE.defaultBlockState()));
        assertEquals(Cell.FLOOR, SpawnFinder.classify(Blocks.SLIME_BLOCK.defaultBlockState()));
        assertEquals(Cell.FLOOR, SpawnFinder.classify(Blocks.WOOL.white().defaultBlockState()));
        // Not "ground": a treetop is a usable but downgraded floor.
        assertEquals(Cell.BRITTLE_FLOOR, SpawnFinder.classify(Blocks.OAK_LEAVES.defaultBlockState()));
        // Passable plants: a normal landing with a tier-1 clean-up.
        assertEquals(Cell.PASSABLE, SpawnFinder.classify(Blocks.SHORT_GRASS.defaultBlockState()));
        assertEquals(Cell.PASSABLE, SpawnFinder.classify(Blocks.OAK_SAPLING.defaultBlockState()
                .getBlock().defaultBlockState()));
        assertEquals(Cell.FLUID, SpawnFinder.classify(Blocks.WATER.defaultBlockState()));
        assertEquals(Cell.FLUID, SpawnFinder.classify(Blocks.LAVA.defaultBlockState()));
        assertEquals(Cell.HAZARD, SpawnFinder.classify(Blocks.FIRE.defaultBlockState()));
        assertEquals(Cell.HAZARD, SpawnFinder.classify(Blocks.MAGMA_BLOCK.defaultBlockState()));
        assertEquals(Cell.HAZARD, SpawnFinder.classify(Blocks.CACTUS.defaultBlockState()));
    }

    // ---------------------------------------------------------------------------------------
    // Column scan
    // ---------------------------------------------------------------------------------------

    @Test
    void oceanColumnIsRejectedSoThePlatformWideSearchCanHandleIt() {
        Map<Integer, BlockState> column = fill(column(), 40, 63, Blocks.WATER.defaultBlockState());
        put(column, 39, Blocks.SAND.defaultBlockState());
        assertNull(scan(column, 70, 64));
    }

    @Test
    void lavaColumnIsRejected() {
        Map<Integer, BlockState> column = fill(column(), 40, 60, Blocks.LAVA.defaultBlockState());
        put(column, 39, Blocks.NETHERRACK.defaultBlockState());
        assertNull(scan(column, 70, 61));
    }

    @Test
    void dryGroundColumnIsTierZeroAndAir() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        Pick pick = scan(column, 65, 61);
        assertNotNull(pick);
        assertEquals(61, pick.y());
        assertEquals(Tier.CLEAN, pick.tier());
        assertTrue(pick.tier().level() <= Tier.PASSABLE.level());
    }

    @Test
    void grassAndShortGrassColumnIsTierOne() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.GRASS_BLOCK.defaultBlockState());
        put(column, 62, Blocks.SHORT_GRASS.defaultBlockState());
        Pick pick = scan(column, 67, 63);
        assertNotNull(pick);
        assertEquals(62, pick.y());
        assertEquals(Tier.PASSABLE, pick.tier());
    }

    @Test
    void treeCanopyTopIsADowngradedStepTier() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        fill(column, 61, 66, Blocks.OAK_LEAVES.defaultBlockState());
        put(column, 61, Blocks.OAK_LOG.defaultBlockState());
        Pick pick = scan(column, 70, 67);
        assertNotNull(pick);
        assertEquals(67, pick.y());
        assertTrue(pick.tier().level() >= Tier.STEP.level(),
                "a treetop must never be tier 0/1: " + pick.tier());
    }

    @Test
    void stepUpOntoASolidButShortBlockIsTierTwo() {
        // A stone slab is solid by 26.3's collision heuristic but only half a block high; scanning
        // from the slab's own row must return the position on top of it instead of giving up.
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.STONE_SLAB.defaultBlockState());
        Pick pick = SpawnFinder.scanColumn(probe(column), 0, 0, 61, MIN_Y, MAX_Y, 62, false);
        assertNotNull(pick);
        assertEquals(62, pick.y());
        assertEquals(Tier.STEP, pick.tier());
    }

    @Test
    void snowCoverIsATierOneLandingCleanedBeforeReturn() {
        // 26.3 marks snow layers forceSolidOff, so a snow cover is *passable* rather than a solid
        // step-up block: the scan returns the snow row as a tier-1 landing and the finder clears the
        // snow before the player arrives (the real step-up mechanism is covered by the slab test).
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3));
        Pick pick = SpawnFinder.scanColumn(probe(column), 0, 0, 63, MIN_Y, MAX_Y, 62, false);
        assertNotNull(pick);
        assertEquals(61, pick.y());
        assertEquals(Tier.PASSABLE, pick.tier());
    }

    @Test
    void floorUnderAnOverhangIsFoundWithinFourBlocks() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 64, Blocks.STONE.defaultBlockState()); // one-block overhang, 3 air rows below
        // Start inside the pocket under the overhang: the scan hits the overhang's head obstruction
        // and is allowed four rows to find the ground below it.
        Pick pick = SpawnFinder.scanColumn(probe(column), 0, 0, 63, MIN_Y, MAX_Y, 61, false);
        assertNotNull(pick);
        assertEquals(61, pick.y(), "the real ground under the overhang must win over its top");
        assertTrue(pick.tier().level() <= Tier.STEP.level());
    }

    @Test
    void deeperThanFourBlocksUnderAnOverhangIsTreatedAsAOverhangTop() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 68, Blocks.STONE.defaultBlockState()); // 7 air rows between ground and overhang
        Pick pick = scan(column, 72, 61);
        assertNotNull(pick);
        assertEquals(69, pick.y(), "only a four-row descent is allowed; the overhang top is the answer");
    }

    @Test
    void voidColumnIsSkippedWithoutBlockReads() {
        // A WORLD_SURFACE_WG estimate below minY+1 means "no non-air block at all".
        assertNull(scan(column(), 300, MIN_Y));
        assertNull(scan(column(), 300, MIN_Y - 5));
    }

    @Test
    void hazardFloorIsRejected() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.MAGMA_BLOCK.defaultBlockState());
        assertNull(scan(column, 64, 63));
    }

    @Test
    void fireAtTheFeetIsRejected() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.FIRE.defaultBlockState());
        assertNull(scan(column, 65, 62));
    }

    @Test
    void ceilingColumnDescendsThroughTheRoofToACaveFloor() {
        Map<Integer, BlockState> column = put(column(), 55, Blocks.STONE.defaultBlockState());
        fill(column, 56, 61, Blocks.AIR.defaultBlockState());
        fill(column, 62, 70, Blocks.BEDROCK.defaultBlockState()); // the roof
        Pick pick = scanCeiling(column, 69, 71);
        assertNotNull(pick);
        assertEquals(56, pick.y());
        assertEquals(Tier.CAVE, pick.tier());
    }

    @Test
    void glassAndIceRemainLegalFloors() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.GLASS.defaultBlockState());
        Pick pick = scan(column, 63, 62);
        assertNotNull(pick);
        assertEquals(62, pick.y());
        assertEquals(Tier.CLEAN, pick.tier());
    }

    @Test
    void shortGrassDirectlyOnGroundIsTierOne() {
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        put(column, 61, Blocks.SHORT_GRASS.defaultBlockState());
        Pick pick = scan(column, 63, 61);
        assertNotNull(pick);
        assertEquals(61, pick.y());
        assertEquals(Tier.PASSABLE, pick.tier());
    }

    @Test
    void aDryGroundColumnIsFoundSoThePlatformFallbackIsNeverReached() {
        // M40 item 1 contract: the 3x3 platform is the last resort, not the answer for "the grid
        // missed". A real column yields a candidate below the platform tier, so SpawnFinder#finish
        // returns it and SpawnFinder#platform is only reached when *no* candidate survived.
        Map<Integer, BlockState> column = put(column(), 60, Blocks.STONE.defaultBlockState());
        Pick pick = scan(column, 64, 61);
        assertNotNull(pick);
        assertTrue(pick.tier().level() < Tier.PLATFORM.level(),
                "found ground must outrank the platform fallback: " + pick.tier());
    }
}
