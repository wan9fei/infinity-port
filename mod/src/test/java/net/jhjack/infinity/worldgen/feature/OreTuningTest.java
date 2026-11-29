package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The {@code ore.*} tuning keys: defaults, overrides, range repair and profile parsing.
 *
 * <p>Every key is registered through {@link TuningSupport#define} so the first read appends it to
 * {@code config/infinity.properties}; this test pins each key's default and its override path so a
 * renamed key fails here instead of silently doing nothing in a live server. The
 * {@link TuningSupport#override}/{@link TuningSupport#clearOverrides} hooks are used instead of a
 * config file, i.e. the test never depends on the dev JVM's config directory.
 */
class OreTuningTest {

    @BeforeEach
    @AfterEach
    void clearTuningOverrides() {
        TuningSupport.clearOverrides();
    }

    @Test
    @DisplayName("the documented defaults produce small, medium and large veins with random blocks")
    void theDefaultsAreTheDocumentedOnes() {
        assertEquals(OreTuning.VeinModel.VANILLA, OreTuning.veinModel(),
                "the shape/randomisation fix must be the default; legacy is the fallback");
        OreTuning.SizePlan plan = OreTuning.sizePlan();
        assertEquals(4, plan.minSize());
        assertEquals(20, plan.maxSize());
        // The seven vanilla size tiers of the requirement (4/8/9/10/12/17/20), weighted so the
        // default mix is 1/16 small, 11/16 medium, 4/16 large.
        assertEquals(List.of(4, 8, 9, 10, 12, 17, 20), plan.sizes());
        assertEquals(List.of(1, 3, 3, 2, 3, 2, 2), plan.weights());
        assertFalse(plan.uniform(), "the default is the weighted vanilla profile");
        int[] placements = OreTuning.placements();
        assertEquals(12, placements[0]);
        assertEquals(24, placements[1]);
        int[] depths = OreTuning.depths();
        assertEquals(12, depths[0], "deeper than the old 4: the largest vein is 5 blocks tall");
        assertEquals(60, depths[1]);
        assertEquals(768, OreTuning.maxBlocksPerChunk());
        assertEquals(OrePool.Kind.GROUND, OreTuning.pool(),
                "the default pool is the dimension's own ground palette, not the 16 real ores");
        assertEquals(OrePool.Scope.PER_BLOCK, OreTuning.scope());
        assertEquals(1.0, OreTuning.replacementChance());
        assertEquals(0.0, OreTuning.dyedChance());
        assertEquals(0.0, OreTuning.discardOnAirExposure());
    }

    @Test
    @DisplayName("every ore.* key can be overridden with a non-default value")
    void everyKeyCanBeOverridden() {
        TuningSupport.override(OreTuning.VEIN_MODEL_KEY, "legacy");
        TuningSupport.override(OreTuning.SIZE_MIN_KEY, "6");
        TuningSupport.override(OreTuning.SIZE_MAX_KEY, "18");
        TuningSupport.override(OreTuning.SIZE_PROFILES_KEY, "6:1,12:2");
        TuningSupport.override(OreTuning.PLACEMENTS_MIN_KEY, "3");
        TuningSupport.override(OreTuning.PLACEMENTS_MAX_KEY, "5");
        TuningSupport.override(OreTuning.DEPTH_MIN_KEY, "20");
        TuningSupport.override(OreTuning.DEPTH_MAX_KEY, "30");
        TuningSupport.override(OreTuning.MAX_BLOCKS_PER_CHUNK_KEY, "128");
        TuningSupport.override(OreTuning.POOL_KEY, "safe");
        TuningSupport.override(OreTuning.SCOPE_KEY, "per_vein");
        TuningSupport.override(OreTuning.REPLACEMENT_CHANCE_KEY, "0.25");
        TuningSupport.override(OreTuning.DYED_CHANCE_KEY, "0.5");
        TuningSupport.override(OreTuning.DISCARD_ON_AIR_EXPOSURE_KEY, "0.3");

        assertEquals(OreTuning.VeinModel.LEGACY, OreTuning.veinModel());
        OreTuning.SizePlan plan = OreTuning.sizePlan();
        assertEquals(6, plan.minSize());
        assertEquals(18, plan.maxSize());
        assertEquals(List.of(6, 12), plan.sizes());
        assertEquals(List.of(1, 2), plan.weights());
        int[] placements = OreTuning.placements();
        assertEquals(3, placements[0]);
        assertEquals(5, placements[1]);
        int[] depths = OreTuning.depths();
        assertEquals(20, depths[0]);
        assertEquals(30, depths[1]);
        assertEquals(128, OreTuning.maxBlocksPerChunk());
        assertEquals(OrePool.Kind.SAFE, OreTuning.pool());
        assertEquals(OrePool.Scope.PER_VEIN, OreTuning.scope());
        assertEquals(0.25, OreTuning.replacementChance());
        assertEquals(0.5, OreTuning.dyedChance());
        assertEquals(0.3, OreTuning.discardOnAirExposure());
    }

    @Test
    @DisplayName("a min > max pair is repaired to min <= max, like the plan/world tuning")
    void invertedRangesAreRepaired() {
        TuningSupport.override(OreTuning.SIZE_MIN_KEY, "30");
        TuningSupport.override(OreTuning.SIZE_MAX_KEY, "10");
        OreTuning.SizePlan plan = OreTuning.sizePlan();
        assertEquals(10, plan.minSize(), "the inverted band must be swapped, not silently emptied");
        assertEquals(30, plan.maxSize());
        // The default profile's 4/8/9 entries are outside the repaired band and must be dropped.
        assertEquals(List.of(10, 12, 17, 20), plan.sizes());
        assertEquals(List.of(2, 3, 2, 2), plan.weights());

        TuningSupport.override(OreTuning.PLACEMENTS_MIN_KEY, "40");
        TuningSupport.override(OreTuning.PLACEMENTS_MAX_KEY, "2");
        int[] placements = OreTuning.placements();
        assertEquals(2, placements[0]);
        assertEquals(40, placements[1]);

        TuningSupport.override(OreTuning.DEPTH_MIN_KEY, "100");
        TuningSupport.override(OreTuning.DEPTH_MAX_KEY, "10");
        int[] depths = OreTuning.depths();
        assertEquals(10, depths[0]);
        assertEquals(100, depths[1]);
    }

    @Test
    @DisplayName("out-of-range numbers are clamped and percentage knobs stay in 0..1")
    void outOfRangeValuesAreClamped() {
        TuningSupport.override(OreTuning.MAX_BLOCKS_PER_CHUNK_KEY, "-5");
        assertEquals(0, OreTuning.maxBlocksPerChunk(), "a negative budget becomes 0 (unlimited)");
        TuningSupport.override(OreTuning.MAX_BLOCKS_PER_CHUNK_KEY, "999999");
        assertEquals(1 << 16, OreTuning.maxBlocksPerChunk());

        TuningSupport.override(OreTuning.REPLACEMENT_CHANCE_KEY, "2.0");
        assertEquals(1.0, OreTuning.replacementChance());
        TuningSupport.override(OreTuning.REPLACEMENT_CHANCE_KEY, "-1.0");
        assertEquals(0.0, OreTuning.replacementChance());
        TuningSupport.override(OreTuning.DYED_CHANCE_KEY, "1.5");
        assertEquals(1.0, OreTuning.dyedChance());
        TuningSupport.override(OreTuning.DISCARD_ON_AIR_EXPOSURE_KEY, "-0.5");
        assertEquals(0.0, OreTuning.discardOnAirExposure());
        TuningSupport.override(OreTuning.SIZE_MIN_KEY, "-9");
        assertEquals(1, OreTuning.sizePlan().minSize());
    }

    @Test
    @DisplayName("the profile parser drops malformed/out-of-band tokens and keeps weights honest")
    void theProfileParserIsDefensive() {
        TuningSupport.override(OreTuning.SIZE_PROFILES_KEY, "4:2, 9, 12:oops, 99:1, 8:0");
        OreTuning.SizePlan plan = OreTuning.sizePlan();
        assertEquals(List.of(4, 9, 8), plan.sizes(),
                "malformed token 12:oops dropped, 99 outside 4..20 dropped, bare 9 weight 1");
        assertEquals(List.of(2, 1, 1), plan.weights(), "non-positive weight is repaired to 1");

        // Nothing survives the band -> uniform fallback over min..max, never an empty vein set.
        TuningSupport.override(OreTuning.SIZE_PROFILES_KEY, "99:1");
        OreTuning.SizePlan empty = OreTuning.sizePlan();
        assertTrue(empty.uniform());
        assertEquals(List.of(), empty.sizes());
    }

    @Test
    @DisplayName("the weighted size draw reaches every default tier and stays in the band")
    void theWeightedSizeDrawReachesEveryTier() {
        TuningSupport.clearOverrides();
        OreTuning.SizePlan plan = OreTuning.sizePlan();
        RandomSource random = RandomSource.create(2026_11_24L);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 8_000; i++) {
            int size = plan.draw(random);
            assertTrue(size >= plan.minSize() && size <= plan.maxSize(), "size out of band: " + size);
            seen.add(size);
        }
        assertEquals(new HashSet<>(plan.sizes()), seen,
                "every weighted tier must be reachable, reached " + seen);

        // A profile whose entries are all outside the band becomes the uniform fallback.
        TuningSupport.override(OreTuning.SIZE_PROFILES_KEY, "99:1");
        TuningSupport.override(OreTuning.SIZE_MIN_KEY, "8");
        TuningSupport.override(OreTuning.SIZE_MAX_KEY, "20");
        OreTuning.SizePlan uniform = OreTuning.sizePlan();
        assertTrue(uniform.uniform(), "an empty profile is the uniform fallback");
        Set<Integer> uniformSeen = new HashSet<>();
        RandomSource again = RandomSource.create(7L);
        for (int i = 0; i < 2_000; i++) {
            uniformSeen.add(uniform.draw(again));
        }
        assertEquals(13, uniformSeen.size(), "8..20 must be reached entirely, was " + uniformSeen);
    }

    @Test
    @DisplayName("unknown enum-ish values fall back to the documented defaults")
    void unknownNamesFallBack() {
        TuningSupport.override(OreTuning.VEIN_MODEL_KEY, "custom");
        assertEquals(OreTuning.VeinModel.VANILLA, OreTuning.veinModel());
        TuningSupport.override(OreTuning.POOL_KEY, "dirt");
        assertEquals(OrePool.Kind.GROUND, OreTuning.pool());
        TuningSupport.override(OreTuning.SCOPE_KEY, "whatever");
        assertEquals(OrePool.Scope.PER_BLOCK, OreTuning.scope());
    }
}
