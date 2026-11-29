package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The generated biome's <b>base</b> mob table must be a pure, stable function of the 1.16 biome id,
 * and it must be the <i>original</i> draw — same count, same order, same weight/group-size values —
 * mapped onto 26.3 entity types.
 *
 * <p>Since the 26.3 modern-mob append, {@code spawnsFor(id)} also carries 1–3 extra mobs that 20w14
 * could not have drawn (see {@code RandomSpawnerFactoryTest}); the assertions here pin the replayed
 * 20w14 part in isolation through {@code spawnsFor(id, false)}, which must stay identical to what the
 * port produced before the append existed.
 *
 * <p>These tests replay the RNG by hand on purpose: they are the only place that can catch a change
 * of the spawner draw order without a structure golden failing first. {@code RandomStructureSelection}
 * exposes the shared carver/spawner replay, but the expected values below are recomputed from a bare
 * {@link Random} rather than from that helper.
 */
class RandomSpawnerTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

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
                MobSpawnSettings.SpawnerData data = entry.value();
                UniformInt count = uniform(data);
                rows.add(entityId(data.type()) + "|w=" + entry.weight()
                        + "|c=" + count.minInclusive() + ".." + count.maxInclusive());
            }
            result.put(category.getSerializedName(), List.copyOf(rows));
        }
        return result;
    }

    private static String entityId(EntityType<?> type) {
        Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        assertNotNull(id, "unregistered entity type " + type);
        return id.toString();
    }

    private static UniformInt uniform(MobSpawnSettings.SpawnerData data) {
        IntProvider count = data.count();
        assertTrue(count instanceof UniformInt, "expected UniformInt, got " + count);
        return (UniformInt) count;
    }

    private static String row(String entityId, int weight, int min, int max) {
        return entityId + "|w=" + weight + "|c=" + min + ".." + max;
    }

    @Test
    void spawnsAreDeterministicPerBiomeId() {
        for (int id = 0; id < 300; id++) {
            assertEquals(snapshot(RandomSpawnerFactory.spawnsFor(id)),
                    snapshot(RandomSpawnerFactory.spawnsFor(id)),
                    "the spawn table must depend on the id only (" + id + ")");
        }
        // Negative ids are legitimate in 20w14's generating registry too.
        assertEquals(snapshot(RandomSpawnerFactory.spawnsFor(-42)),
                snapshot(RandomSpawnerFactory.spawnsFor(-42)));
    }

    @Test
    void someBiomesGetMobsAndSomeGetNone() {
        // The base table keeps 20w14's distribution: ~5.2% of ids draw no live entry at all.
        int empty = 0;
        int total = 0;
        int entries = 0;
        int max = 0;
        int modernEntries = 0;
        for (int id = 0; id < 1000; id++) {
            MobSpawnSettings base = RandomSpawnerFactory.spawnsFor(id, false);
            Map<String, List<String>> table = snapshot(base);
            total++;
            int size = table.values().stream().mapToInt(List::size).sum();
            entries += size;
            max = Math.max(max, size);
            if (size == 0) {
                empty++;
            }
            // The modern append is on by default: every biome (even a base-empty one) gains 1–3
            // 1.17+ mobs, so the full table is never empty.
            MobSpawnSettings full = RandomSpawnerFactory.spawnsFor(id, true);
            int fullSize = snapshot(full).values().stream().mapToInt(List::size).sum();
            int added = fullSize - size;
            assertTrue(added >= RandomSpawnerFactory.MODERN_COUNT_MIN
                            && added <= RandomSpawnerFactory.MODERN_COUNT_MAX,
                    "modern append of biome " + id + " is " + added + ", expected 1–3");
            modernEntries += added;
        }
        // P(empty) = 1/32 (count 0) + the all-null mappings ≈ 5.2%; 1000 draws give ~52 ± 7.
        assertTrue(empty > 20 && empty < 90, "empty ratio " + empty + "/" + total);
        assertTrue(entries > 7500 && entries < 11000,
                "expected ~9.2 live entries per biome, got " + (double) entries / total);
        assertTrue(max <= RandomStructureSelection.MAX_SPAWNERS,
                "at most nextInt(32) = 31 distinct draws, got " + max);
        assertTrue(max > 20, "some biome should draw a large table, max " + max);
        assertTrue(modernEntries > 1000 * RandomSpawnerFactory.MODERN_COUNT_MIN
                        && modernEntries < 1000 * RandomSpawnerFactory.MODERN_COUNT_MAX,
                "expected ~2 modern entries per biome, got " + (double) modernEntries / total);
    }

    @Test
    void everySpawnerEntryIsASpawnableMob() {
        for (int id = 0; id < 500; id++) {
            MobSpawnSettings settings = RandomSpawnerFactory.spawnsFor(id);
            for (MobCategory category : MobCategory.values()) {
                for (Weighted<MobSpawnSettings.SpawnerData> entry
                        : settings.getMobsToSpawn(category).unwrap()) {
                    MobSpawnSettings.SpawnerData data = entry.value();
                    EntityType<?> type = data.type();
                    assertEquals(category, type.getCategory(),
                            "spawner category must match the entity type (" + id + ")");
                    assertNotEquals(MobCategory.MISC, type.getCategory(),
                            "MISC entries never spawn naturally (" + id + ")");
                    assertTrue(type.canSummon(), "entity cannot be summoned: " + entityId(type));
                    assertTrue(entry.weight() >= 1 && entry.weight() <= 20,
                            "weight outside nextInt(20) + 1: " + entry.weight());
                    UniformInt count = uniform(data);
                    assertTrue(count.minInclusive() >= 0 && count.minInclusive() <= 3,
                            "min outside nextInt(4): " + count);
                    assertTrue(count.maxInclusive() >= count.minInclusive(),
                            "max below min: " + count);
                    assertTrue(count.maxInclusive() <= 6,
                            "max above min + nextInt(4): " + count);
                }
            }
        }
    }

    @Test
    void poolContainsTheMobsTheOriginalCouldDraw() {
        assertEquals(RandomSpawnerFactory.SPAWNABLE_TYPE_COUNT,
                RandomSpawnerFactory.spawnableIds().size(),
                "SPAWNABLE_TYPE_COUNT must match the table");
        assertEquals(63, RandomSpawnerFactory.SPAWNABLE_TYPE_COUNT);

        // 1.16 ENTITY_TYPE order: elder_guardian = 17, illusioner = 34.
        assertEquals("minecraft:elder_guardian", RandomSpawnerFactory.modernId(17));
        assertEquals("minecraft:illusioner", RandomSpawnerFactory.modernId(34));
        assertTrue(RandomSpawnerFactory.spawnableIds().contains("minecraft:illusioner"));
        assertTrue(RandomSpawnerFactory.spawnableIds().contains("minecraft:elder_guardian"));

        // Technical 1.16 entries stay out of the 26.3 table instead of becoming spawn eggs.
        assertNull(RandomSpawnerFactory.modernId(0), "area_effect_cloud is not a mob");
        assertNull(RandomSpawnerFactory.modernId(19), "the ender dragon is not a safe natural spawn");
        assertNull(RandomSpawnerFactory.modernId(91), "the wither is not a safe natural spawn");
        assertNull(RandomSpawnerFactory.modernId(105), "fishing_bobber is not a mob");

        for (String id : RandomSpawnerFactory.spawnableIds()) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(id));
            assertNotNull(type, "the curated pool names a missing 26.3 entity: " + id);
            assertNotEquals(MobCategory.MISC, type.getCategory(), id + " is MISC in 26.3");
            assertTrue(type.canSummon(), id + " cannot be summoned in 26.3");
        }
    }

    @Test
    void drawOrderAndValuesMatchAHandReplay() {
        // Id 7 draws an illusioner in the middle of a 13-entry table; a good manual-replay sample.
        for (int id : new int[] {7, 8, 0}) {
            Map<String, List<String>> base = snapshot(RandomSpawnerFactory.spawnsFor(id, false));
            assertEquals(handReplay(id), base, "spawn draw order drifted for biome " + id);
            // The modern append comes after the replayed rows and must not disturb them.
            Map<String, List<String>> full = snapshot(RandomSpawnerFactory.spawnsFor(id, true));
            for (Map.Entry<String, List<String>> entry : base.entrySet()) {
                List<String> rows = full.get(entry.getKey());
                assertNotNull(rows, "category lost in full table: " + entry.getKey());
                assertEquals(entry.getValue(), rows.subList(0, entry.getValue().size()),
                        "the replayed rows must stay first and unchanged (" + id + ")");
            }
        }
    }

    /** Reimplements 20w14's stream by hand, without calling the production replay. */
    private static Map<String, List<String>> handReplay(int oldBiomeId) {
        Random random = new Random(oldBiomeId);
        RandomBiomeFactory.drawPrefix(random);

        // Carvers: nextInt(4) count, nextInt(5) type, then (first occurrence) nextInt(2) + nextFloat.
        int carverCount = random.nextInt(4);
        Set<Integer> carverSeen = new HashSet<>();
        for (int i = 0; i < carverCount; i++) {
            int carver = random.nextInt(RandomStructureSelection.CARVER_COUNT);
            if (carverSeen.add(carver)) {
                random.nextInt(2);
                random.nextFloat();
            }
        }

        // Spawners: nextInt(32) count, then the interleaved index / min / delta / weight draws.
        int count = random.nextInt(32);
        Set<Integer> seen = new HashSet<>();
        Map<String, List<String>> expected = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            int oldIndex = random.nextInt(RandomSpawnerFactory.ENTITY_TYPE_COUNT);
            if (!seen.add(oldIndex)) {
                continue;
            }
            int min = random.nextInt(4);
            int max = min + random.nextInt(4);
            int weight = random.nextInt(20) + 1;
            String modernId = RandomSpawnerFactory.modernId(oldIndex);
            if (modernId == null) {
                continue;
            }
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(modernId));
            assertNotNull(type, "missing 26.3 entity " + modernId);
            expected.computeIfAbsent(type.getCategory().getSerializedName(),
                    key -> new ArrayList<>()).add(row(modernId, weight, min, max));
        }
        return expected;
    }

    @Test
    void generatedBiomeCarriesTheTableThroughTheCodec() {
        for (int id : new int[] {0, 7, 8, 42, 4242}) {
            Biome biome = RandomBiomeFactory.create(id);
            var entry = biome.getAttributes().get(EnvironmentAttributes.NATURAL_MOB_SPAWNS);
            assertNotNull(entry, "generated biome " + id + " has no natural_mob_spawns attribute");
            MobSpawnSettings decoded = (MobSpawnSettings) entry.argument();
            assertEquals(snapshot(RandomSpawnerFactory.spawnsFor(id)), snapshot(decoded),
                    "the codec must round-trip the spawn table of biome " + id);
        }

        // The overload without a table deliberately writes nothing; create() is the only caller that
        // opts in, so a test/biome built from toNbt(spec) cannot silently claim a spawn table.
        CompoundTag plain = RandomBiomeFactory.toNbt(RandomBiomeFactory.spec(7));
        assertFalse(plain.getCompoundOrEmpty("attributes")
                .contains("minecraft:gameplay/natural_mob_spawns"));
        CompoundTag withSpawns = RandomBiomeFactory.toNbt(RandomBiomeFactory.spec(7),
                RandomSpawnerFactory.spawnsFor(7));
        CompoundTag attribute = withSpawns.getCompoundOrEmpty("attributes")
                .getCompoundOrEmpty("minecraft:gameplay/natural_mob_spawns");
        assertEquals("overlay", attribute.getStringOr("modifier", ""),
                "26.3's BiomeBuilder#mobSpawnSettings uses the overlay modifier");
        assertTrue(attribute.getCompoundOrEmpty("argument").contains("spawns_by_category"),
                "the argument is the MobSpawnSettings codec body");
    }

    @Test
    void emptyBaseTableIsStillWrittenAndRoundTrips() {
        int emptyId = -1;
        for (int id = 0; id < 1000; id++) {
            if (RandomSpawnerFactory.spawnsFor(id, false).definedCategories().isEmpty()) {
                emptyId = id;
                break;
            }
        }
        assertTrue(emptyId >= 0, "no base-empty biome id in 0..999");

        // The replayed 20w14 table itself is empty and must survive the codec as an empty table.
        MobSpawnSettings empty = RandomSpawnerFactory.spawnsFor(emptyId, false);
        assertTrue(empty.definedCategories().isEmpty());
        Biome biome = RandomBiomeFactory.parse(
                RandomBiomeFactory.toNbt(RandomBiomeFactory.spec(emptyId), empty), emptyId);
        var entry = biome.getAttributes().get(EnvironmentAttributes.NATURAL_MOB_SPAWNS);
        assertNotNull(entry, "an empty spawn table must still be written for " + emptyId);
        MobSpawnSettings decoded = (MobSpawnSettings) entry.argument();
        assertTrue(decoded.definedCategories().isEmpty());
        assertEquals(empty.definedCategories(), decoded.definedCategories());

        // With the append on (the default), the same biome still gets its 1–3 modern mobs, so the
        // final table is never empty even when 20w14 rolled nothing.
        MobSpawnSettings full = RandomSpawnerFactory.spawnsFor(emptyId, true);
        Map<String, List<String>> rows = snapshot(full);
        int total = rows.values().stream().mapToInt(List::size).sum();
        assertTrue(total >= RandomSpawnerFactory.MODERN_COUNT_MIN
                        && total <= RandomSpawnerFactory.MODERN_COUNT_MAX,
                "base-empty biome " + emptyId + " should get 1–3 modern mobs, got " + total);
        Biome built = RandomBiomeFactory.create(emptyId);
        var builtEntry = built.getAttributes().get(EnvironmentAttributes.NATURAL_MOB_SPAWNS);
        assertNotNull(builtEntry);
        assertEquals(rows, snapshot((MobSpawnSettings) builtEntry.argument()),
                "the modern entries of a base-empty biome must round-trip");
    }
}
