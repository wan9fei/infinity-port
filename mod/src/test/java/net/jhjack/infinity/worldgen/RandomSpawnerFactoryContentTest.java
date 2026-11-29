package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.random.Weighted;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39 zombie-nautilus fix: the modern-mob append no longer puts {@code minecraft:zombie_nautilus}
 * (a {@code MONSTER} without {@code SpawnPlacements}, i.e. "spawns anywhere") or the water-only
 * modern mobs (nautilus / axolotl / glow squid) into a generated biome's spawn table by default,
 * and both exclusions are opt-in config switches.
 *
 * <p>The tests are pure JVM: the replayed 20w14 table and the modern append only need 26.3's entity
 * registry, hence the {@code Bootstrap}. The persistent-spawn / chunk-generation paths and the
 * {@code Drowned}-jockey vanilla path are not touched by the fix (they are runtime-only); the
 * "spawner list" contract is what this class pins.
 */
class RandomSpawnerFactoryContentTest {

    private static boolean bootstrapped;

    private static final Set<String> WATER_MODERN_MOBS = Set.of(
            "minecraft:nautilus", "minecraft:axolotl", "minecraft:glow_squid");

    private static final String ZOMBIE_NAUTILUS = "minecraft:zombie_nautilus";

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @AfterEach
    void clearTuning() {
        TuningSupport.clearOverrides();
    }

    // ---------------------------------------------------------------------------------------
    // Default: nothing water-only, nothing zombie nautilus
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("zombie_nautilus is not in the declared or the effective default pool")
    void zombieNautilusIsNotInTheDefaultPool() {
        assertFalse(RandomSpawnerFactory.modernCandidateIds().contains(ZOMBIE_NAUTILUS),
                "the M39 fix removes zombie_nautilus from the declared candidate pool");
        assertFalse(RandomSpawnerFactory.modernSpawnableIds().contains(ZOMBIE_NAUTILUS));
        assertFalse(RandomSpawnerFactory.isModernSpawnable(ZOMBIE_NAUTILUS),
                "isModernSpawnable must follow the opt-in switch");

        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
                .getValue(Identifier.parse(ZOMBIE_NAUTILUS));
        assertEquals(MobCategory.MONSTER, type.getCategory(),
                "zombie_nautilus is a MONSTER in 26.3");
        // No SpawnPlacements registration: this is the root cause of "it spawns on land".
        assertTrue(net.minecraft.world.entity.SpawnPlacements.getPlacementType(type).equals(
                        net.minecraft.world.entity.SpawnPlacementTypes.NO_RESTRICTIONS),
                "zombie_nautilus has no SpawnPlacements -> NO_RESTRICTIONS in 26.3");
    }

    @Test
    @DisplayName("zombie_nautilus is never drawn for 1000 biomes nor written to a spawner table")
    void zombieNautilusIsNeverDrawnNorSpawned() {
        for (int oldBiomeId = 0; oldBiomeId < 1_000; oldBiomeId++) {
            for (RandomSpawnerFactory.ModernSpawn spawn
                    : RandomSpawnerFactory.modernTypesFor(oldBiomeId)) {
                assertFalse(spawn.entityId().equals(ZOMBIE_NAUTILUS),
                        "biome " + oldBiomeId + " drew zombie_nautilus: " + spawn);
            }
        }
        for (int oldBiomeId = 0; oldBiomeId < 200; oldBiomeId++) {
            MobSpawnSettings table = RandomSpawnerFactory.spawnsFor(oldBiomeId);
            for (MobCategory category : MobCategory.values()) {
                for (Weighted<MobSpawnSettings.SpawnerData> entry
                        : table.getMobsToSpawn(category).unwrap()) {
                    assertFalse(BuiltInRegistries.ENTITY_TYPE.getKey(entry.value().type())
                                    .toString().equals(ZOMBIE_NAUTILUS),
                            "biome " + oldBiomeId + " spawn table contains zombie_nautilus");
                }
            }
        }
    }

    @Test
    @DisplayName("the water-only modern mobs are excluded by default")
    void waterModernMobsAreExcludedByDefault() {
        List<String> effective = RandomSpawnerFactory.modernSpawnableIds();
        for (String id : WATER_MODERN_MOBS) {
            assertFalse(effective.contains(id), "water-only mob must not be in the default pool: " + id);
            assertFalse(RandomSpawnerFactory.isModernSpawnable(id), id);
        }
        // ... and they are never picked.
        for (int oldBiomeId = 0; oldBiomeId < 1_000; oldBiomeId++) {
            for (RandomSpawnerFactory.ModernSpawn spawn
                    : RandomSpawnerFactory.modernTypesFor(oldBiomeId)) {
                assertFalse(WATER_MODERN_MOBS.contains(spawn.entityId()),
                        "biome " + oldBiomeId + " drew " + spawn.entityId());
            }
        }
        // The declared pool still names them (the requirement's candidate list).
        for (String id : WATER_MODERN_MOBS) {
            assertTrue(RandomSpawnerFactory.modernCandidateIds().contains(id),
                    "declared candidate pool must still contain " + id);
        }
        // Non-water modern mobs still spawn.
        assertTrue(RandomSpawnerFactory.modernSpawnableIds().contains("minecraft:bogged"));
        assertTrue(RandomSpawnerFactory.modernSpawnableIds().contains("minecraft:happy_ghast"));
    }

    // ---------------------------------------------------------------------------------------
    // Opt-in switches
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("randomMobs.zombieNautilus=true re-adds zombie_nautilus to the pool")
    void zombieNautilusOptIn() {
        TuningSupport.override(ContentTuning.ZOMBIE_NAUTILUS, true);
        assertTrue(RandomSpawnerFactory.modernCandidateIds().contains(ZOMBIE_NAUTILUS),
                "opt-in must put the mob back into the declared pool");
        assertTrue(RandomSpawnerFactory.modernSpawnableIds().contains(ZOMBIE_NAUTILUS));
        assertTrue(RandomSpawnerFactory.isModernSpawnable(ZOMBIE_NAUTILUS));
        // The extra pool entry is really drawn over enough biomes.
        boolean drawn = false;
        for (int oldBiomeId = 0; oldBiomeId < 2_000 && !drawn; oldBiomeId++) {
            drawn = RandomSpawnerFactory.modernTypesFor(oldBiomeId).stream()
                    .anyMatch(spawn -> spawn.entityId().equals(ZOMBIE_NAUTILUS));
        }
        assertTrue(drawn, "the opt-in pool entry must be reachable");
    }

    @Test
    @DisplayName("randomMobs.waterModernEntities=true re-adds the water-only mobs")
    void waterModernEntitiesOptIn() {
        TuningSupport.override(ContentTuning.WATER_MODERN_ENTITIES, true);
        List<String> effective = RandomSpawnerFactory.modernSpawnableIds();
        for (String id : WATER_MODERN_MOBS) {
            assertTrue(effective.contains(id), "opt-in must restore " + id);
            assertTrue(RandomSpawnerFactory.isModernSpawnable(id), id);
        }
        Set<String> drawn = new HashSet<>();
        for (int oldBiomeId = 0; oldBiomeId < 2_000; oldBiomeId++) {
            for (RandomSpawnerFactory.ModernSpawn spawn
                    : RandomSpawnerFactory.modernTypesFor(oldBiomeId)) {
                drawn.add(spawn.entityId());
            }
        }
        assertTrue(drawn.containsAll(WATER_MODERN_MOBS),
                "the opt-in water mobs must be reachable, drawn=" + drawn.stream().sorted().toList());
    }

    // ---------------------------------------------------------------------------------------
    // Count range key
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("randomMobs.modernTypesCount 0/0 disables the append, 2/2 pins the count")
    void modernTypesCountIsTunable() {
        TuningSupport.override(ContentTuning.MODERN_TYPES_COUNT_MIN, 0);
        TuningSupport.override(ContentTuning.MODERN_TYPES_COUNT_MAX, 0);
        assertTrue(RandomSpawnerFactory.modernTypesFor(4242).isEmpty(),
                "min=max=0 must append nothing");
        assertTrue(RandomSpawnerFactory.modernTypesFor(4242, true).isEmpty());
        assertFalse(RandomSpawnerFactory.spawnsFor(4242).getMobsToSpawn(
                        MobCategory.MONSTER).unwrap().stream()
                        .anyMatch(entry -> BuiltInRegistries.ENTITY_TYPE.getKey(
                                entry.value().type()).toString().equals(ZOMBIE_NAUTILUS)),
                "with the append disabled the table is the replayed 20w14 table");

        TuningSupport.override(ContentTuning.MODERN_TYPES_COUNT_MIN, 2);
        TuningSupport.override(ContentTuning.MODERN_TYPES_COUNT_MAX, 2);
        for (int oldBiomeId = 0; oldBiomeId < 100; oldBiomeId++) {
            assertEquals(2, RandomSpawnerFactory.modernTypesFor(oldBiomeId).size(),
                    "min=max=2 must append exactly two mobs for biome " + oldBiomeId);
        }

        // The documented defaults still reproduce the pre-M39 constants.
        TuningSupport.clearOverrides();
        assertRangeEquals(RandomSpawnerFactory.MODERN_COUNT_MIN,
                RandomSpawnerFactory.MODERN_COUNT_MAX, ContentTuning.modernTypesCount());
    }

    // ---------------------------------------------------------------------------------------
    // Determinism and the "same stream" guarantee
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the modern stream stays a pure function of the biome id")
    void modernStreamIsStillDeterministic() {
        for (int oldBiomeId : new int[] {-42, 0, 7, 42, 4242, 123_456_789}) {
            assertEquals(RandomSpawnerFactory.modernTypesFor(oldBiomeId),
                    RandomSpawnerFactory.modernTypesFor(oldBiomeId), "biome " + oldBiomeId);
            // Adjacent slots / ids must not share a stream (property of modernSeed itself).
            assertNotEquals0(RandomSpawnerFactory.modernSeed(oldBiomeId, 0),
                    RandomSpawnerFactory.modernSeed(oldBiomeId, 1), "biome " + oldBiomeId);
        }
    }

    private static void assertRangeEquals(int min, int max, int[] actual) {
        assertEquals(min, actual[0]);
        assertEquals(max, actual[1]);
    }

    private static void assertNotEquals0(long unexpected, long actual, String what) {
        assertTrue(unexpected != actual, what + ": " + unexpected + " == " + actual);
    }
}
