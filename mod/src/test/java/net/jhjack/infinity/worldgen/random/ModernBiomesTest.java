package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.worldgen.BiomeMap;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M36: the 26.3-only biomes a random dimension appends to its 20w14 climate table.
 *
 * <p>The choice is a pure function of {@code generatorSeed}, so everything below runs without a
 * server; only the {@code biomeTable} part needs {@code DimensionManager.biomePlan}, which is why the
 * test bootstraps the vanilla registry like {@link RandomWorldPlanTest} does.
 *
 * <p>What is pinned here:
 * <ul>
 *   <li>determinism and the 1–3 distinct picks;</li>
 *   <li>every candidate really exists in 26.3 ({@code data/minecraft/worldgen/biome/<id>.json} on the
 *       dev classpath) and no nether/end/void biome is in the pool;</li>
 *   <li>the switch {@code -Dinfinity.randomBiomes.modern=false} empties the suffix;</li>
 *   <li>{@code biomeTable} keeps the complete 20w14 table as a strict prefix and appends the modern
 *       entries with the reserved ids;</li>
 *   <li>the reserved ids ({@value RandomWorldPlan#MODERN_OLD_ID_BASE}+) can never collide with a
 *       1.16 biome id and never go through {@code ClimateBiomeSource.keyFor} (which would turn them
 *       into {@code _generated:100000}).</li>
 * </ul>
 */
class ModernBiomesTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    private static final long[] SEEDS = {0L, 1L, 7L, -1L, 42L, 4242L, 123456789L,
            -222302431L, 1603202742L, 1713739069L, Integer.MAX_VALUE, Integer.MIN_VALUE};

    // ---------------------------------------------------------------------------------------
    // The pure function
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the modern biome choice is a pure function of the generator seed")
    void choiceIsDeterministic() {
        for (long seed : SEEDS) {
            List<ResourceKey<Biome>> first = RandomWorldPlan.modernBiomeKeys(seed);
            List<ResourceKey<Biome>> second = RandomWorldPlan.modernBiomeKeys(seed);
            assertEquals(first, second, "same seed must pick the same biome list (seed " + seed + ")");
        }
    }

    @Test
    @DisplayName("every dimension gets 1, 2 or 3 distinct 26.3 biomes")
    void choiceIsOneToThreeDistinctKeys() {
        Set<ResourceKey<Biome>> pool = new HashSet<>(RandomWorldPlan.modernBiomeCandidates());
        for (int id = 1; id <= 3000; id++) {
            List<ResourceKey<Biome>> picked = RandomWorldPlan.modernBiomeKeys(id);
            assertTrue(picked.size() >= RandomWorldPlan.MODERN_BIOME_MIN_PICKS
                            && picked.size() <= RandomWorldPlan.MODERN_BIOME_MAX_PICKS,
                    "id " + id + " picked " + picked.size() + " modern biomes: " + picked);
            assertEquals(picked.size(), new HashSet<>(picked).size(),
                    "id " + id + " picked a duplicate: " + picked);
            for (ResourceKey<Biome> key : picked) {
                assertTrue(pool.contains(key), "id " + id + " picked a key outside the pool: " + key);
                assertEquals("minecraft", key.identifier().getNamespace(),
                        "modern biomes must be vanilla keys, not generated ones: " + key);
            }
        }
    }

    @Test
    @DisplayName("all 1, 2 and 3 counts occur and all fourteen candidates are reachable")
    void distributionCoversTheWholePool() {
        Set<Integer> counts = new HashSet<>();
        Set<ResourceKey<Biome>> seen = new LinkedHashSet<>();
        for (int id = 1; id <= 3000; id++) {
            List<ResourceKey<Biome>> picked = RandomWorldPlan.modernBiomeKeys(id);
            counts.add(picked.size());
            seen.addAll(picked);
        }
        assertEquals(Set.of(1, 2, 3), counts, "the 1..3 draw must reach all three counts");
        assertEquals(new HashSet<>(RandomWorldPlan.modernBiomeCandidates()), seen,
                "every candidate must be selectable, missing: " + missing(seen));
    }

    @Test
    @DisplayName("different seeds really choose different lists")
    void differentSeedsChooseDifferently() {
        Set<List<ResourceKey<Biome>>> distinct = new HashSet<>();
        for (int id = 1; id <= 200; id++) {
            distinct.add(RandomWorldPlan.modernBiomeKeys(id));
        }
        assertTrue(distinct.size() > 50,
                "200 seeds must produce many different lists, got " + distinct.size());
        assertNotEquals(RandomWorldPlan.modernBiomeKeys(1L),
                RandomWorldPlan.modernBiomeKeys(2L), "adjacent seeds must not be identical forever");
    }

    @Test
    @DisplayName("the pool is exactly the 14 curated 26.3-only biomes")
    void poolIsTheCuratedList() {
        assertEquals(14, RandomWorldPlan.MODERN_BIOME_IDS.size());
        assertEquals(14, RandomWorldPlan.modernBiomeCandidates().size());
        assertEquals(RandomWorldPlan.MODERN_BIOME_IDS.size(),
                new HashSet<>(RandomWorldPlan.MODERN_BIOME_IDS).size(),
                "the candidate ids must be unique");
        for (int i = 0; i < RandomWorldPlan.MODERN_BIOME_IDS.size(); i++) {
            ResourceKey<Biome> key = RandomWorldPlan.modernBiomeCandidates().get(i);
            assertEquals("minecraft:" + RandomWorldPlan.MODERN_BIOME_IDS.get(i),
                    key.identifier().toString(), "candidate order must match MODERN_BIOME_IDS");
            assertEquals(RandomWorldPlan.MODERN_OLD_ID_BASE + i, RandomWorldPlan.modernOldId(key),
                    "the reserved id is MODERN_OLD_ID_BASE + canonical pool index");
        }
        assertEquals(-1, RandomWorldPlan.modernOldId(
                ClimateBiomeSource.keyFor(1)), "a non-modern key has no reserved id");
    }

    // ---------------------------------------------------------------------------------------
    // The candidate pool versus 26.3
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("every candidate is a real 26.3 biome (data/minecraft/worldgen/biome)")
    void everyCandidateExistsIn263() throws IOException {
        for (String id : RandomWorldPlan.MODERN_BIOME_IDS) {
            String resource = "/data/minecraft/worldgen/biome/" + id + ".json";
            try (InputStream in = ModernBiomesTest.class.getResourceAsStream(resource)) {
                assertNotNull(in, "26.3 does not ship the biome resource " + resource
                        + " — the candidate pool must be filtered to existing biomes");
            }
        }
    }

    @Test
    @DisplayName("no nether, end or void biome is in the pool")
    void poolExcludesDimensionBiomes() {
        Set<String> dimensionOnly = Set.of(
                "nether_wastes", "soul_sand_valley", "crimson_forest", "warped_forest",
                "basalt_deltas",
                "the_end", "end_barrens", "end_highlands", "end_midlands", "small_end_islands",
                "the_void");
        for (String id : RandomWorldPlan.MODERN_BIOME_IDS) {
            assertFalse(dimensionOnly.contains(id),
                    "dimension-only biome in the modern overworld pool: " + id);
        }
        // The pool must also be disjoint from every 1.16 biome the 20w14 registry can draw.
        for (int i = 0; i < RandomWorldPlan.MODERN_BIOME_IDS.size(); i++) {
            String key = "minecraft:" + RandomWorldPlan.MODERN_BIOME_IDS.get(i);
            assertFalse(BiomeMap.entries().containsValue(key),
                    "a 1.16-mapped biome must not be in the 26.3-only pool: " + key);
        }
    }

    // ---------------------------------------------------------------------------------------
    // The switch
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("-Dinfinity.randomBiomes.modern=false empties the modern suffix")
    void switchOffYieldsNoModernBiomes() {
        List<ResourceKey<Biome>> enabled = withModern(true,
                () -> RandomWorldPlan.activeModernBiomeKeys(4242L));
        assertFalse(enabled.isEmpty(), "the default must append modern biomes");
        List<ResourceKey<Biome>> disabled = withModern(false,
                () -> RandomWorldPlan.activeModernBiomeKeys(4242L));
        assertTrue(disabled.isEmpty(), "the switch must empty the modern suffix, got " + disabled);
        // The pure coin itself stays available even when the switch is off (it does not read config).
        assertFalse(withModern(false, () -> RandomWorldPlan.modernBiomeKeys(4242L)).isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // biomeTable integration
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("biomeTable appends the modern biomes after an unchanged 20w14 table")
    void biomeTableAppendsModernBiomesWithoutTouchingThe20w14Entries() {
        withModern(true, () -> {
            for (int id : new int[] {7, 4242, 123456789, 1603202742}) {
                DimensionSpec spec = DimensionSpec.from(id);
                DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
                BiomeClimatePlan climate = BiomeClimatePlan.from(id);

                List<ClimateBiomeSource.KeyedClimate> base =
                        RandomWorldPlan.biomeTable(climate, plan.keys(), plan.oldIds());
                List<ClimateBiomeSource.KeyedClimate> extended =
                        RandomWorldPlan.biomeTable(climate, plan.keys(), plan.oldIds(),
                                spec.generatorSeed());
                List<ResourceKey<Biome>> modern =
                        RandomWorldPlan.activeModernBiomeKeys(spec.generatorSeed());

                assertFalse(base.isEmpty(), "the 20w14 table of id " + id + " must not be empty");
                assertEquals(base.size() + modern.size(), extended.size(),
                        "the modern entries must be a strict suffix of the table (id " + id + ")");
                // 1) every pre-M36 entry keeps its position, key, id and climate points.
                for (int i = 0; i < base.size(); i++) {
                    assertEquals(base.get(i), extended.get(i),
                            "20w14 entry " + i + " changed for id " + id);
                }
                // 2) the suffix is exactly the modern pool, in order, with the reserved ids.
                List<ResourceKey<Biome>> suffixKeys = new ArrayList<>();
                for (int i = base.size(); i < extended.size(); i++) {
                    suffixKeys.add(extended.get(i).key());
                }
                assertEquals(modern, suffixKeys, "the modern suffix must follow the coin (id " + id + ")");
                for (int i = base.size(); i < extended.size(); i++) {
                    ClimateBiomeSource.KeyedClimate entry = extended.get(i);
                    int oldId = RandomWorldPlan.modernOldId(entry.key());
                    assertEquals(oldId, entry.oldId(), "reserved id mismatch for " + entry.key());
                    assertTrue(oldId >= RandomWorldPlan.MODERN_OLD_ID_BASE,
                            "modern id must be >= MODERN_OLD_ID_BASE: " + oldId);
                    assertFalse(BiomeMap.isMapped(oldId),
                            "modern id must not be a mapped 1.16 id: " + oldId);
                    assertEquals(BiomeClimatePlan.derivedPoints(oldId), entry.points(),
                            "modern climate points must be the stable derivedPoints of the id");
                }
            }
            return null;
        });
    }

    @Test
    @DisplayName("with the switch off biomeTable is byte-identical to the 20w14 table")
    void biomeTableWithoutModernIsTheOldTable() {
        withModern(false, () -> {
            for (int id : new int[] {7, 4242}) {
                DimensionSpec spec = DimensionSpec.from(id);
                DimensionManager.BiomePlan plan = DimensionManager.biomePlan(spec);
                BiomeClimatePlan climate = BiomeClimatePlan.from(id);
                List<ClimateBiomeSource.KeyedClimate> base =
                        RandomWorldPlan.biomeTable(climate, plan.keys(), plan.oldIds());
                List<ClimateBiomeSource.KeyedClimate> extended =
                        RandomWorldPlan.biomeTable(climate, plan.keys(), plan.oldIds(),
                                spec.generatorSeed());
                assertEquals(base, extended, "id " + id + " must keep the pre-M36 table when off");
            }
            return null;
        });
    }

    @Test
    @DisplayName("the reserved ids can never collide with a 1.16 biome id")
    void reservedOldIdsCannotCollideWith116Ids() {
        assertEquals(100_000, RandomWorldPlan.MODERN_OLD_ID_BASE);
        Set<Integer> modernIds = new HashSet<>();
        for (ResourceKey<Biome> key : RandomWorldPlan.modernBiomeCandidates()) {
            int oldId = RandomWorldPlan.modernOldId(key);
            assertTrue(modernIds.add(oldId), "duplicate reserved id " + oldId);
            assertTrue(oldId >= RandomWorldPlan.MODERN_OLD_ID_BASE);
            assertFalse(BiomeMap.isMapped(oldId),
                    "reserved id " + oldId + " is a mapped 1.16 biome id");
            // keyFor(100000) would be _generated:100000; biomeTable must therefore build the modern
            // entries from their vanilla keys directly (see RandomWorldPlan#biomeTable).
            assertTrue(net.jhjack.infinity.worldgen.RandomBiomeRegistry.isGeneratedKey(
                            ClimateBiomeSource.keyFor(oldId)),
                    "the reserved id must not resolve to a vanilla key through keyFor");
        }
        // Every 1.16 id the 20w14 registry knows is far below the reserved base.
        for (int mappedId : BiomeMap.entries().keySet()) {
            assertTrue(mappedId < RandomWorldPlan.MODERN_OLD_ID_BASE,
                    "mapped 1.16 id " + mappedId + " is at/above MODERN_OLD_ID_BASE");
            assertFalse(modernIds.contains(mappedId));
        }
    }

    // ---------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------

    /** Runs {@code action} with the modern-biome switch forced on/off, then restores the property. */
    private static <T> T withModern(boolean enabled, java.util.function.Supplier<T> action) {
        String previous = System.getProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY);
        try {
            System.setProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY, Boolean.toString(enabled));
            return action.get();
        } finally {
            if (previous == null) {
                System.clearProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY);
            } else {
                System.setProperty(RandomWorldPlan.MODERN_BIOMES_PROPERTY, previous);
            }
        }
    }

    private static List<String> missing(Set<ResourceKey<Biome>> seen) {
        List<String> missing = new ArrayList<>();
        for (ResourceKey<Biome> key : RandomWorldPlan.modernBiomeCandidates()) {
            if (!seen.contains(key)) {
                missing.add(key.identifier().toString());
            }
        }
        return missing;
    }
}
