package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Proves that the climate replay did not fall out of step with {@link DimensionSpec}.
 *
 * <p>{@code DimensionSpec} is the golden-verified transliteration of the 20w14 RNG stream. This test
 * replays 300 ids through both and requires the replayed biome ids and the extra-biome count to agree
 * — which can only happen if every single draw before step 18/19 matches.
 */
class BiomeClimatePlanTest {

    /** Enough ids to hit every branch: 0 biomes, 12 biomes, 0 extras, many extras, tints, … */
    private static final int[] IDS = sampleIds();

    private static int[] sampleIds() {
        int[] ids = new int[300];
        Random random = new Random(2024_11_11L);
        // A hand-picked set first, so the reported ids are the interesting ones from the task.
        ids[0] = 7;
        ids[1] = 4242;
        ids[2] = 1603202742;
        ids[3] = 123456789;
        ids[4] = 0;
        ids[5] = 1;
        ids[6] = -1;
        ids[7] = Integer.MAX_VALUE;
        ids[8] = Integer.MIN_VALUE + 1;
        for (int i = 9; i < ids.length; i++) {
            ids[i] = random.nextInt();
        }
        return ids;
    }

    @Test
    void replayedBiomeIdsMatchTheGoldenSpec() {
        for (int id : IDS) {
            DimensionSpec spec = DimensionSpec.from(id);
            BiomeClimatePlan plan = BiomeClimatePlan.from(id);
            assertEquals(spec.genSeed(), plan.genSeed(), "seed of id " + id);
            assertEquals(spec.biomeIds(), plan.biomeIds(), "step-18 biome ids of id " + id);
            assertEquals(spec.extraBiomes(), plan.extraCount(), "step-19 count of id " + id);
        }
    }

    @Test
    void climatePointsAreInTheOriginalRanges() {
        for (int id : IDS) {
            BiomeClimatePlan plan = BiomeClimatePlan.from(id);
            List<BiomeClimatePlan.BiomeClimate> all = plan.dimensionBiomes();
            for (BiomeClimatePlan.BiomeClimate biome : all) {
                assertFalse(biome.points().isEmpty(), "a biome always has at least one climate point");
                for (BiomeClimatePlan.ClimatePoint point : biome.points()) {
                    assertAxis(point.temperature(), "temperature", id);
                    assertAxis(point.humidity(), "humidity", id);
                    assertAxis(point.altitude(), "altitude", id);
                    assertAxis(point.weirdness(), "weirdness", id);
                    assertTrue(point.weight() >= 0.5F && point.weight() <= 1.0F,
                            "weight out of [0.5, 1] for id " + id + ": " + point.weight());
                }
            }
        }
    }

    private static void assertAxis(float value, String name, int id) {
        assertTrue(value >= -1.0F && value <= 1.0F,
                name + " out of [-1, 1] for id " + id + ": " + value);
    }

    @Test
    void replayIsDeterministic() {
        for (int id : new int[] {7, 4242, 1603202742, 123456789}) {
            BiomeClimatePlan first = BiomeClimatePlan.from(id);
            BiomeClimatePlan second = BiomeClimatePlan.from(id);
            assertEquals(first.biomeIds(), second.biomeIds());
            assertEquals(first.climateByBiomeId().keySet(), second.climateByBiomeId().keySet());
            for (int biomeId : first.climateByBiomeId().keySet()) {
                assertEquals(first.climateByBiomeId().get(biomeId),
                        second.climateByBiomeId().get(biomeId));
            }
        }
    }

    @Test
    void extraBiomesComeFromTheVanillaOrder() {
        List<Integer> order = BiomeClimatePlan.vanillaOrder();
        assertEquals(BiomeClimatePlan.VANILLA_BIOME_COUNT, order.size(),
                "Biomes.VANILLA_BIOMES has 81 entries in 20w14");
        assertEquals(0, order.get(0), "the first registered vanilla biome is minecraft:ocean");
        assertEquals(175, order.get(order.size() - 1), "the last one is 20w14's busy");
        Set<Integer> allowed = new HashSet<>(order);
        int extras = 0;
        for (int id : IDS) {
            for (BiomeClimatePlan.BiomeClimate extra : BiomeClimatePlan.from(id).extraBiomes()) {
                assertTrue(allowed.contains(extra.oldId()),
                        "extra biome " + extra.oldId() + " is not a vanilla 1.16 id");
                extras++;
            }
        }
        assertTrue(extras > 0, "no id in the sample drew an extra vanilla biome");
    }

    @Test
    void extrasOverwriteTheDimensionEntry() {
        // Any id whose step 19 repeats an id from step 18 would show it; rather than searching for
        // one, check the merge rule directly with a plan-shaped assertion over the merged map size.
        for (int id : IDS) {
            BiomeClimatePlan plan = BiomeClimatePlan.from(id);
            Map<Integer, List<BiomeClimatePlan.ClimatePoint>> merged = plan.climateByBiomeId();
            Set<Integer> expected = new HashSet<>(plan.biomeIds());
            for (BiomeClimatePlan.BiomeClimate extra : plan.extraBiomes()) {
                expected.add(extra.oldId());
            }
            assertEquals(expected, merged.keySet(), "merged table keys of id " + id);
            // Step 18 first-wins, step 19 overwrites in draw order: rebuild that rule independently
            // and require the plan to agree with it.
            java.util.LinkedHashMap<Integer, List<BiomeClimatePlan.ClimatePoint>> rebuilt =
                    new java.util.LinkedHashMap<>();
            for (BiomeClimatePlan.BiomeClimate biome : plan.dimensionBiomes()) {
                rebuilt.putIfAbsent(biome.oldId(), biome.points());
            }
            for (BiomeClimatePlan.BiomeClimate extra : plan.extraBiomes()) {
                rebuilt.put(extra.oldId(), extra.points());
            }
            assertEquals(rebuilt, merged, "merge rule of id " + id);
        }
    }

    @Test
    void derivedPointsAreStableAndInRange() {
        for (int oldId : new int[] {0, 1, 42, 4242, 123456789, -7}) {
            List<BiomeClimatePlan.ClimatePoint> first = BiomeClimatePlan.derivedPoints(oldId);
            List<BiomeClimatePlan.ClimatePoint> second = BiomeClimatePlan.derivedPoints(oldId);
            assertEquals(first, second, "derived points must be deterministic for " + oldId);
            assertEquals(1, first.size());
            BiomeClimatePlan.ClimatePoint point = first.get(0);
            assertAxis(point.temperature(), "temperature", oldId);
            assertTrue(point.weight() >= 0.5F && point.weight() <= 1.0F);
        }
        assertFalse(BiomeClimatePlan.derivedPoints(1).equals(BiomeClimatePlan.derivedPoints(2)),
                "different ids must derive different points");
    }
}
