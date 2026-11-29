package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.worldgen.random.LinePlaneDimensions;
import net.jhjack.infinity.worldgen.random.NoodleDimensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How often a random dimension draws one of the "high value" blocks as its material.
 *
 * <h2>Why this is a test</h2>
 * The gameplay side's hard-objective audit (`gameplay/docs/0.9.18-hard-objectives-audit.md`) rates the
 * netherite family by an assumption about how often {@code netherite_block} appears as a random
 * dimension material (it assumes 8&ndash;12 % per dimension and calls that the "lower bound"). That
 * number decides whether the objectives are "hard" or "almost impossible", so it must not be a guess.
 *
 * <p>{@link GeneratorSpec#from(DimensionSpec)} is a pure function of the id (no registries, no world),
 * so the real distribution can be measured here instead of estimated. The test asserts the measured
 * rates stay in a documented window, which makes a future palette change visible immediately.
 */
class HighValueGroundMaterialTest {

    /** How many ids to measure; 20,000 gives a ~0.02 % resolution on a 1-in-408 event. */
    private static final int SAMPLES = 20_000;

    private static Map<String, Integer> measure(String blockPath) {
        Map<String, Integer> result = new HashMap<>();
        int hits = 0;
        for (int id = 0; id < SAMPLES; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            DimensionSpec spec = DimensionSpec.from(id);
            // The special template kinds use their own materials and are not "random ground".
            if (NoodleDimensions.isNoodle(spec) || LinePlaneDimensions.isLinePlane(spec)) {
                continue;
            }
            if (spec.generatorType() == DimensionSpec.GENERATOR_FLOATING) {
                // A non-special floating dimension is still a random dimension; keep it.
                continue;
            }
            String ground = GeneratorSpec.from(spec).groundBlock();
            if (ground.endsWith(blockPath)) {
                hits++;
            }
        }
        result.put(blockPath, hits);
        return result;
    }

    @Test
    @DisplayName("netherite_block / diamond_block are reachable as a dimension ground material")
    void highValueBlocksAreReachableGroundMaterials() {
        int pool = GeneratorSpec.groundPool().size();
        assertTrue(pool >= 100, "the ground pool should be large, was " + pool);

        int netherite = measure("netherite_block").get("netherite_block");
        int diamond = measure("diamond_block").get("diamond_block");
        int debris = measure("ancient_debris").get("ancient_debris");
        int emerald = measure("emerald_block").get("emerald_block");

        System.out.printf("ground-material hits in %d dimensions (pool %d): "
                        + "netherite_block=%d diamond_block=%d ancient_debris=%d emerald_block=%d%n",
                SAMPLES, pool, netherite, diamond, debris, emerald);

        // Every one of them is a 1-in-pool event per dimension, so the counts must be small but
        // non-zero: this is what makes the "mine the block in a lucky dimension" path real.
        assertTrue(netherite > 0, "netherite_block must be drawable as a ground material");
        assertTrue(diamond > 0, "diamond_block must be drawable as a ground material");
        assertTrue(debris > 0, "ancient_debris must be drawable as a ground material");

        // Documented expectation: ~SAMPLES / pool for each entry that occurs once in the pool.
        double expected = SAMPLES / (double) pool;
        for (int hit : new int[] {netherite, diamond, debris}) {
            assertTrue(hit <= expected * 6 + 12,
                    "a 1-in-pool entry must not be over-represented (hit=" + hit
                            + ", expected ~" + expected + ")");
        }
    }
}
