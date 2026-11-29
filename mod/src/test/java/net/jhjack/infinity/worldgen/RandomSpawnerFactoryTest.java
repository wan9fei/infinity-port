package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The 26.3 modern-mob append: 1–3 mobs that 20w14 could not know about, drawn from a separate pure
 * stream and appended after the replayed 1.16 table.
 *
 * <p>These tests pin the four contracts of the feature:
 *
 * <ol>
 *   <li><b>deterministic</b> — same biome id → same list, no shared state;</li>
 *   <li><b>1–3 entries</b>, weight 1–20, {@code UniformInt.of(1, 1..4)} with a minimum ≥ 1, no
 *       duplicates inside one biome;</li>
 *   <li><b>safe pool</b> — only registered, non-{@code MISC}, non-boss mobs; {@code copper_golem}
 *       is declared but filtered because 26.3 registers it {@code MISC};</li>
 *   <li><b>append-only</b> — {@link RandomSpawnerFactory#spawnsFor(int)} keeps the replayed 20w14
 *       entries byte-for-byte and adds the modern ones after them; the system property
 *       {@value RandomSpawnerFactory#MODERN_ENTITIES_PROPERTY} (and the explicit boolean overload)
 *       turns the append off.</li>
 * </ol>
 */
class RandomSpawnerFactoryTest {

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

    /** {@code category -> [entity|weight|min..max, …]} in insertion (draw) order. */
    private static Map<String, List<String>> snapshot(MobSpawnSettings settings) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (MobCategory category : MobCategory.values()) {
            List<Weighted<MobSpawnSettings.SpawnerData>> entries =
                    settings.getMobsToSpawn(category).unwrap();
            if (entries.isEmpty()) {
                continue;
            }
            List<String> rows = new ArrayList<>(entries.size());
            for (Weighted<MobSpawnSettings.SpawnerData> entry : entries) {
                rows.add(row(entry));
            }
            result.put(category.getSerializedName(), List.copyOf(rows));
        }
        return result;
    }

    private static String row(Weighted<MobSpawnSettings.SpawnerData> entry) {
        MobSpawnSettings.SpawnerData data = entry.value();
        UniformInt count = (UniformInt) data.count();
        return entityId(data.type()) + "|w=" + entry.weight()
                + "|c=" + count.minInclusive() + ".." + count.maxInclusive();
    }

    private static String entityId(EntityType<?> type) {
        Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        assertNotNull(id, "unregistered entity type " + type);
        return id.toString();
    }

    /** The entity ids of one table in draw order (all categories). */
    private static List<String> allEntityIds(MobSpawnSettings settings) {
        List<String> ids = new ArrayList<>();
        for (MobCategory category : MobCategory.values()) {
            for (Weighted<MobSpawnSettings.SpawnerData> entry
                    : settings.getMobsToSpawn(category).unwrap()) {
                ids.add(entityId(entry.value().type()));
            }
        }
        return ids;
    }

    private static List<String> allEntityIds(List<RandomSpawnerFactory.ModernSpawn> modern) {
        List<String> ids = new ArrayList<>(modern.size());
        for (RandomSpawnerFactory.ModernSpawn spawn : modern) {
            ids.add(spawn.entityId());
        }
        return ids;
    }

    private static boolean isModernId(String id) {
        return RandomSpawnerFactory.modernCandidateIds().contains(id);
    }

    // ---------------------------------------------------------------------------------------
    // Formula / determinism
    // ---------------------------------------------------------------------------------------

    @Test
    void modernSeedIsStableAndDecorrelatesIdsAndSlots() {
        // Same inputs, same seed — and the function is not accidentally constant.
        assertEquals(RandomSpawnerFactory.modernSeed(7, 0),
                RandomSpawnerFactory.modernSeed(7, 0));
        assertNotEquals(RandomSpawnerFactory.modernSeed(7, 0),
                RandomSpawnerFactory.modernSeed(7, 1),
                "adjacent slots must not share a stream");
        assertNotEquals(RandomSpawnerFactory.modernSeed(7, 0),
                RandomSpawnerFactory.modernSeed(8, 0),
                "adjacent biome ids must not share a stream");
        // Negative 1.16 ids are legitimate (20w14's generating registry allows them).
        assertEquals(RandomSpawnerFactory.modernSeed(-42, 3),
                RandomSpawnerFactory.modernSeed(-42, 3));
    }

    @Test
    void modernTypesAreDeterministicPerBiomeId() {
        for (int id = 0; id < 300; id++) {
            assertEquals(RandomSpawnerFactory.modernTypesFor(id),
                    RandomSpawnerFactory.modernTypesFor(id),
                    "modern picks must depend on the id only (" + id + ")");
        }
        assertEquals(RandomSpawnerFactory.modernTypesFor(-42),
                RandomSpawnerFactory.modernTypesFor(-42));
        // The boolean overload is an explicit switch, not a different stream.
        assertEquals(RandomSpawnerFactory.modernTypesFor(7),
                RandomSpawnerFactory.modernTypesFor(7, true));
        assertTrue(RandomSpawnerFactory.modernTypesFor(7, false).isEmpty(),
                "enabled=false must append nothing");
    }

    // ---------------------------------------------------------------------------------------
    // 1–3 entries, weight 1–20, group 1–4, no duplicates
    // ---------------------------------------------------------------------------------------

    @Test
    void everyBiomeGetsOneToThreeDistinctModernMobsWithValidValues() {
        int[] counts = new int[4];
        Set<String> usedPoolIds = new HashSet<>();
        for (int id = 0; id < 1000; id++) {
            List<RandomSpawnerFactory.ModernSpawn> modern =
                    RandomSpawnerFactory.modernTypesFor(id);
            assertTrue(modern.size() >= RandomSpawnerFactory.MODERN_COUNT_MIN
                            && modern.size() <= RandomSpawnerFactory.MODERN_COUNT_MAX,
                    "expected 1–3 modern mobs for biome " + id + ", got " + modern.size());
            counts[modern.size()]++;
            Set<String> seen = new HashSet<>();
            for (RandomSpawnerFactory.ModernSpawn spawn : modern) {
                assertTrue(isModernId(spawn.entityId()),
                        "modern pick is not from the declared candidate pool: " + spawn.entityId());
                assertTrue(seen.add(spawn.entityId()),
                        "duplicate modern mob " + spawn.entityId() + " for biome " + id);
                assertTrue(spawn.weight() >= 1
                                && spawn.weight() <= RandomSpawnerFactory.MODERN_WEIGHT_MAX,
                        "weight outside 1–20: " + spawn);
                assertEquals(1, spawn.minCount(), "count must be ≥ 1: " + spawn);
                assertTrue(spawn.maxCountInclusive() >= 1
                                && spawn.maxCountInclusive()
                                <= RandomSpawnerFactory.MODERN_GROUP_MAX,
                        "group max outside 1–4: " + spawn);
                assertTrue(spawn.maxCountInclusive() >= spawn.minCount(),
                        "group max below min: " + spawn);
                usedPoolIds.add(spawn.entityId());
            }
        }
        // All three counts occur (roughly 1/3 each over 1000 biome ids).
        assertTrue(counts[1] > 200 && counts[2] > 200 && counts[3] > 200,
                "1/2/3 distribution looks broken: " + List.of(counts[1], counts[2], counts[3]));
        // No pool entry is dead: over 1000 biomes every spawnable candidate gets drawn.
        assertEquals(new HashSet<>(RandomSpawnerFactory.modernSpawnableIds()), usedPoolIds,
                "every effective pool entry should be reachable");
    }

    // ---------------------------------------------------------------------------------------
    // Pool / filter
    // ---------------------------------------------------------------------------------------

    @Test
    void candidatePoolContainsTheNewMobsAndTheEffectivePoolIsRegistryBacked() {
        List<String> declared = RandomSpawnerFactory.modernCandidateIds();
        List<String> effective = RandomSpawnerFactory.modernSpawnableIds();

        // The requirement's list: every 1.17+ new mob must at least be a declared candidate.
        // M39: zombie_nautilus is opt-in (randomMobs.zombieNautilus) because it has no
        // SpawnPlacements and spawned "everywhere"; it is therefore not in the declared pool by
        // default (see RandomSpawnerFactoryContentTest for the fix itself).
        List<String> required = List.of(
                "minecraft:bogged",
                "minecraft:parched",
                "minecraft:camel_husk",
                "minecraft:nautilus",
                "minecraft:happy_ghast",
                "minecraft:copper_golem",
                "minecraft:creaking",
                "minecraft:breeze",
                "minecraft:sulfur_cube",
                "minecraft:sniffer",
                "minecraft:armadillo",
                "minecraft:allay",
                "minecraft:frog",
                "minecraft:tadpole",
                "minecraft:goat",
                "minecraft:glow_squid",
                "minecraft:axolotl");
        for (String id : required) {
            assertTrue(declared.contains(id), "candidate pool is missing " + id);
        }
        assertEquals(required.size() + 1, declared.size(),
                "the declared pool is the 17 required mobs plus copper_golem");
        assertFalse(declared.contains("minecraft:zombie_nautilus"),
                "zombie_nautilus is opt-in and must not be declared by default");

        // Every effective entry is a registered, summonable, non-MISC, non-boss mob...
        assertFalse(effective.isEmpty(), "the 26.3 registry must provide a usable pool");
        for (String id : effective) {
            Identifier key = Identifier.parse(id);
            assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(key),
                    "the pool names a missing 26.3 entity: " + id);
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(key);
            assertNotEquals(MobCategory.MISC, type.getCategory(), id + " is MISC in 26.3");
            assertTrue(type.canSummon(), id + " cannot be summoned in 26.3");
            assertTrue(declared.contains(id), "effective pool entry not declared: " + id);
            assertFalse(RandomSpawnerFactory.isWaterOnly(type.getCategory()),
                    "a water-only modern mob must not be in the default effective pool: " + id);
            assertNotEquals("minecraft:zombie_nautilus", id);
        }
        // ...and copper_golem is exactly the one that cannot be: 26.3 registers it MISC, which both
        // makes it unable to spawn naturally and (SpawnerData's constructor) rewrite it to a pig.
        EntityType<?> copperGolem = BuiltInRegistries.ENTITY_TYPE
                .getValue(Identifier.parse("minecraft:copper_golem"));
        assertNotNull(copperGolem, "26.3 has no copper golem?");
        assertEquals(MobCategory.MISC, copperGolem.getCategory(),
                "26.3 registers copper_golem as MISC (player-built golem)");
        assertTrue(declared.contains("minecraft:copper_golem"));
        assertFalse(effective.contains("minecraft:copper_golem"),
                "MISC mobs must never enter the spawn table");
        // M39: copper_golem + the three water-only mobs are filtered out of the default pool.
        assertEquals(declared.size() - 1 - 3, effective.size(),
                "the effective pool is the declared pool minus copper_golem and the water-only mobs");
        for (String water : List.of("minecraft:nautilus", "minecraft:axolotl",
                "minecraft:glow_squid")) {
            assertFalse(effective.contains(water),
                    water + " is water-only and must be opt-in (randomMobs.waterModernEntities)");
        }
    }

    @Test
    void miscAndBossIdsAreFilteredOut() {
        // Non-MISC and registered, but boss-class: the filter must keep them out anyway.
        for (String boss : List.of("minecraft:ender_dragon", "minecraft:wither",
                "minecraft:warden")) {
            Identifier key = Identifier.parse(boss);
            assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(key),
                    "expected " + boss + " in the 26.3 registry");
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(key);
            assertNotEquals(MobCategory.MISC, type.getCategory(),
                    boss + " is expected to be a real mob category");
            assertFalse(RandomSpawnerFactory.isModernSpawnable(boss),
                    boss + " is boss-class and must not be a modern spawn");
        }
        assertFalse(RandomSpawnerFactory.isModernSpawnable("minecraft:copper_golem"),
                "copper_golem is MISC in 26.3");
        assertFalse(RandomSpawnerFactory.isModernSpawnable("minecraft:not_a_mob"),
                "unregistered ids are not spawnable");
        assertTrue(RandomSpawnerFactory.isModernSpawnable("minecraft:bogged"));
        assertTrue(RandomSpawnerFactory.isModernSpawnable("minecraft:happy_ghast"));
    }

    @Test
    void everyAppendedEntryIsASpawnableNonMiscMob() {
        for (int id = 0; id < 500; id++) {
            MobSpawnSettings table = RandomSpawnerFactory.spawnsFor(id);
            for (MobCategory category : MobCategory.values()) {
                for (Weighted<MobSpawnSettings.SpawnerData> entry
                        : table.getMobsToSpawn(category).unwrap()) {
                    EntityType<?> type = entry.value().type();
                    assertEquals(category, type.getCategory(),
                            "spawner category must match the entity type (" + id + ")");
                    assertNotEquals(MobCategory.MISC, type.getCategory(),
                            "MISC entries never spawn naturally (" + id + ")");
                    assertTrue(type.canSummon(), "entity cannot be summoned: " + entityId(type));
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // spawnsFor append semantics
    // ---------------------------------------------------------------------------------------

    @Test
    void spawnsForAppendsModernMobsAfterTheBaseTable() {
        for (int id = 0; id < 500; id++) {
            MobSpawnSettings base = RandomSpawnerFactory.spawnsFor(id, false);
            MobSpawnSettings full = RandomSpawnerFactory.spawnsFor(id, true);
            List<RandomSpawnerFactory.ModernSpawn> expected =
                    RandomSpawnerFactory.modernTypesFor(id);

            // The base rows must still be the prefix of each category's list (append-only).
            Map<String, List<String>> baseRows = snapshot(base);
            Map<String, List<String>> fullRows = snapshot(full);
            for (Map.Entry<String, List<String>> entry : baseRows.entrySet()) {
                List<String> rows = fullRows.get(entry.getKey());
                assertNotNull(rows, "full table lost category " + entry.getKey() + " (" + id + ")");
                assertTrue(rows.size() >= entry.getValue().size(),
                        "full table has fewer rows in " + entry.getKey() + " (" + id + ")");
                assertEquals(entry.getValue(), rows.subList(0, entry.getValue().size()),
                        "the replayed 20w14 rows must stay first and unchanged (" + id + ")");
            }

            // The modern picks are appended verbatim, in pick order, into their own categories.
            Map<String, List<String>> expectedRows = new LinkedHashMap<>();
            for (RandomSpawnerFactory.ModernSpawn spawn : expected) {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
                        .getValue(Identifier.parse(spawn.entityId()));
                String category = type.getCategory().getSerializedName();
                expectedRows.computeIfAbsent(category, key -> new ArrayList<>())
                        .add(spawn.entityId() + "|w=" + spawn.weight()
                                + "|c=" + spawn.minCount() + ".." + spawn.maxCountInclusive());
            }
            for (Map.Entry<String, List<String>> entry : fullRows.entrySet()) {
                List<String> baseCategoryRows = baseRows.getOrDefault(entry.getKey(), List.of());
                List<String> appended = entry.getValue().subList(baseCategoryRows.size(),
                        entry.getValue().size());
                assertEquals(expectedRows.getOrDefault(entry.getKey(), List.of()), appended,
                        "modern rows appended to " + entry.getKey() + " drifted (" + id + ")");
            }

            assertEquals(expected.size(), allEntityIds(full).size() - allEntityIds(base).size(),
                    "one added row per modern pick (" + id + ")");

            // No duplicate entity type anywhere in one biome's table.
            List<String> all = allEntityIds(full);
            assertEquals(all.size(), new HashSet<>(all).size(),
                    "duplicate spawner entity in biome " + id + ": " + all);
            assertTrue(all.stream().anyMatch(RandomSpawnerFactoryTest::isModernId),
                    "biome " + id + " has no modern mob");
        }
    }

    @Test
    void switchedOffSpawnsForIsExactlyTheBaseTable() {
        String property = RandomSpawnerFactory.MODERN_ENTITIES_PROPERTY;
        String previous = System.getProperty(property);
        try {
            System.setProperty(property, "false");
            assertFalse(RandomSpawnerFactory.modernEntitiesEnabled(),
                    property + "=false must disable the append");
            for (int id : new int[] {0, 7, 8, 42, 4242}) {
                MobSpawnSettings off = RandomSpawnerFactory.spawnsFor(id);
                assertEquals(snapshot(RandomSpawnerFactory.spawnsFor(id, false)), snapshot(off),
                        "property=false must reproduce the base table exactly (" + id + ")");
                assertTrue(allEntityIds(off).stream()
                                .noneMatch(RandomSpawnerFactoryTest::isModernId),
                        "biome " + id + " still has modern mobs while switched off");
            }

            // Only the literal false disables it; the default is on (also across case).
            System.setProperty(property, "TRUE");
            assertTrue(RandomSpawnerFactory.modernEntitiesEnabled());
            System.setProperty(property, "yes");
            assertTrue(RandomSpawnerFactory.modernEntitiesEnabled(),
                    "an unrecognised value must keep the default (on)");
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
        assertTrue(RandomSpawnerFactory.modernEntitiesEnabled(),
                "the default (property absent) must be enabled");
        assertFalse(RandomSpawnerFactory.modernTypesFor(7, true).isEmpty(),
                "with the default on, a biome still gets modern mobs");
    }

    @Test
    void generatedBiomeCarriesModernMobsThroughTheCodec() {
        for (int id : new int[] {0, 7, 42}) {
            Biome biome = RandomBiomeFactory.create(id);
            var entry = biome.getAttributes().get(EnvironmentAttributes.NATURAL_MOB_SPAWNS);
            assertNotNull(entry, "generated biome " + id + " has no natural_mob_spawns attribute");
            MobSpawnSettings decoded = (MobSpawnSettings) entry.argument();
            assertEquals(snapshot(RandomSpawnerFactory.spawnsFor(id)), snapshot(decoded),
                    "the codec must round-trip the table, modern mobs included (" + id + ")");
            List<String> ids = allEntityIds(decoded);
            assertTrue(ids.stream().anyMatch(RandomSpawnerFactoryTest::isModernId),
                    "biome " + id + " lost its modern mobs through the codec");
            for (RandomSpawnerFactory.ModernSpawn spawn : RandomSpawnerFactory.modernTypesFor(id)) {
                assertTrue(ids.contains(spawn.entityId()),
                        "modern mob " + spawn.entityId() + " missing from biome " + id);
            }
        }
    }

    @Test
    void workedExampleIsPinned() {
        // A stability pin, not a distribution test: id 7 is the documented worked example in
        // docs/research/64-modern-mobs.md. If this fails after an intentional pool change, update
        // both the expectation and the report — the formula itself has not drifted.
        // M39: the default pool lost zombie_nautilus, axolotl, glow_squid and nautilus (opt-in), so
        // the same raw indices now land on shorter indices of the 14-entry pool.
        List<RandomSpawnerFactory.ModernSpawn> id7 = RandomSpawnerFactory.modernTypesFor(7);
        assertEquals(List.of(
                        new RandomSpawnerFactory.ModernSpawn("minecraft:sulfur_cube", 1, 1, 3),
                        new RandomSpawnerFactory.ModernSpawn("minecraft:tadpole", 4, 1, 4)),
                id7, "worked example for biome _generated:7 (M39 pool)");
        assertEquals(0x5A9877F948AF11ABL, RandomSpawnerFactory.modernSeed(7, 0),
                "modernSeed(7, 0) is the documented SplitMix64 value");
        assertEquals(2, id7.size());
    }

    @Test
    void formulaStringDescribesTheImplementation() {
        String formula = RandomSpawnerFactory.modernFormula();
        assertTrue(formula.contains("1+floorMod"), formula);
        assertTrue(formula.contains(RandomSpawnerFactory.MODERN_TAG), formula);
        assertTrue(formula.contains("UniformInt.of(1,"), formula);
        assertTrue(isModernId(RandomSpawnerFactory.modernTypesFor(7).get(0).entityId()));
    }
}
