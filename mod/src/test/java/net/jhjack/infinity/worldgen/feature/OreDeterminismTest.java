package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end determinism of the whole vein policy without a world.
 *
 * <p>One "vein" is simulated exactly the way {@link VanillaShapeOreFeature#place} consumes its RNG:
 * size draw -> {@link OreShape#shape} -> {@link OreShape#nodes} -> one pick per rasterised block. The
 * assertion the user cares about is "same dimension seed generates the same shapes and the same
 * blocks": two independently seeded {@code RandomSource}s with the same seed must produce identical
 * shapes, identical block positions and identical written states, and a different seed must not.
 */
class OreDeterminismTest {

    private static final BlockPos ORIGIN = new BlockPos(-31, 40, 297);

    @BeforeAll
    static void bootstrap() {
        OreTestSupport.bootstrap();
    }

    @BeforeEach
    @AfterEach
    void clearTuningOverrides() {
        net.jhjack.infinity.config.TuningSupport.clearOverrides();
    }

    /** size -> shape -> nodes -> raster, the exact RNG order of {@code place()}. */
    private static List<BlockPos> positions(int size, long seed) {
        RandomSource random = RandomSource.create(seed);
        OreShape.VeinShape shape = OreShape.shape(ORIGIN, size, random);
        List<OreShape.Node> nodes = OreShape.nodes(shape, random);
        return OreShape.rasterize(shape, nodes);
    }

    /** The written states: one {@link VanillaShapeOreFeature#pick} per rasterised block. */
    private static List<BlockState> writtenStates(VanillaShapeOreFeature feature, int size,
                                                  List<BlockPos> blocks, long seed) {
        RandomSource random = RandomSource.create(seed);
        // The production RNG order of place(): size draw, preamble, nodes, then one pick per block.
        feature.size(random);
        OreShape.VeinShape shape = OreShape.shape(ORIGIN, size, random);
        OreShape.nodes(shape, random);
        List<BlockState> states = new ArrayList<>(blocks.size());
        List<BlockState> pool = OrePool.forDimension(42, OrePool.Kind.GROUND);
        for (int i = 0; i < blocks.size(); i++) {
            states.add(feature.pick(random, pool).state());
        }
        return states;
    }

    private static VanillaShapeOreFeature standardOre() {
        return VanillaShapeOreFeature.fromTuning();
    }

    @Test
    @DisplayName("same seed: identical shape, node sequence, block positions and written states")
    void theSameSeedProducesTheSameVeinTwice() {
        VanillaShapeOreFeature feature = standardOre();
        for (int size : List.of(4, 8, 9, 10, 12, 17, 20)) {
            List<BlockPos> first = positions(size, 424_242L);
            List<BlockPos> second = positions(size, 424_242L);
            assertEquals(first, second, "raster must be identical for size " + size);
            RandomSource rngA = RandomSource.create(424_242L);
            OreShape.VeinShape shapeA = OreShape.shape(ORIGIN, size, rngA);
            List<OreShape.Node> nodesA = OreShape.nodes(shapeA, rngA);
            RandomSource rngB = RandomSource.create(424_242L);
            OreShape.VeinShape shapeB = OreShape.shape(ORIGIN, size, rngB);
            List<OreShape.Node> nodesB = OreShape.nodes(shapeB, rngB);
            assertEquals(shapeA, shapeB, "preamble must be identical for size " + size);
            assertEquals(nodesA, nodesB, "nodes must be identical for size " + size);
            if (!first.isEmpty()) {
                assertEquals(writtenStates(feature, size, first, 424_242L),
                        writtenStates(standardOre(), size, first, 424_242L),
                        "written blocks must be identical for size " + size
                                + " (two freshly built feature instances must not share state)");
            }
        }
    }

    @Test
    @DisplayName("a different seed produces a different shape and a different block sequence")
    void aDifferentSeedProducesADifferentVein() {
        VanillaShapeOreFeature feature = standardOre();
        List<BlockPos> a = positions(12, 1L);
        List<BlockPos> b = positions(12, 2L);
        assertFalse(a.equals(b), "different seeds must not produce the same vein");
        assertEquals(writtenStates(feature, 12, a, 1L).size(), a.size());
        assertFalse(writtenStates(feature, 12, a, 1L).equals(
                        writtenStates(feature, 12, b, 2L)),
                "the random block sequence must depend on the seed");
    }

    @Test
    @DisplayName("the per_vein scope is a single colour across all blocks and all seeds")
    void thePerVeinScopeIsSingleColoured() {
        net.jhjack.infinity.config.TuningSupport.override(OreTuning.SCOPE_KEY, "per_vein");
        VanillaShapeOreFeature feature = standardOre();
        List<BlockState> pool = OrePool.forDimension(42, OrePool.Kind.GROUND);
        for (long seed = 0; seed < 10; seed++) {
            RandomSource random = RandomSource.create(seed);
            List<VanillaShapeOreFeature.Pick> picks = feature.sample(random, pool, 40);
            assertEquals(1, picks.stream().map(VanillaShapeOreFeature.Pick::state)
                    .distinct().count(),
                    "per_vein must write one state per vein (seed " + seed + ")");
            assertTrue(picks.get(0).replacement(), "chance=1 default must replace");
        }
    }
}
