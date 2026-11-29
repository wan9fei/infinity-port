package net.jhjack.infinity.worldgen.spawn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.world.entity.MobCategory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-JVM tests of the M41-B4 dimension-context spawn supplement (owner: spawnfix-b).
 *
 * <p>Everything here runs without {@code Bootstrap.bootStrap()} and without a live server: the
 * context derivation is a pure function of the 20w14 number streams, the planned entries are a pure
 * function of {@code (dimension id, context flags, config)} and the duplicate filter is pure as
 * well. The registry-backed half ({@code DimensionSpawnFactory#augment} resolving entity ids and
 * building a {@code WeightedList}, and {@code RandomNoiseChunkGenerator#getMobsAt}) cannot be
 * exercised without the 26.3 registries; that limitation is documented in the M41-B4 report.
 */
class DimensionSpawnSupplementTest {

    @AfterEach
    void clearTuningOverrides() {
        TuningSupport.clearOverrides();
    }

    // ---------------------------------------------------------------------------------------
    // Context derivation
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("forId derives the spec generator family, fluid and sea from the id alone")
    void forIdDerivesTheSpecContext() {
        // 1057076: spec generator SURFACE, liquid water, sea level 120 (overworld box -64..320).
        DimensionSpawnContext surfaceWater = DimensionSpawnContext.forId(1057076);
        assertEquals(0, surfaceWater.generatorType());
        assertEquals(DimensionSpawnContext.Fluid.WATER, surfaceWater.fluid());
        assertEquals(120, surfaceWater.seaLevel());
        assertEquals(-64, surfaceWater.minY());
        assertTrue(surfaceWater.hasWaterBody());
        assertFalse(surfaceWater.hasLavaSea());

        // 67555667: spec generator CAVES (nether-style), liquid lava, nether sea level 32.
        DimensionSpawnContext caveLava = DimensionSpawnContext.forId(67555667);
        assertEquals(1, caveLava.generatorType());
        assertEquals(DimensionSpawnContext.Fluid.LAVA, caveLava.fluid());
        assertEquals(32, caveLava.seaLevel());
        assertEquals(96, caveLava.sceneDepth());
        assertTrue(caveLava.netherStyle());
        assertTrue(caveLava.hasLavaSea());
        assertFalse(caveLava.hasWaterBody());

        // 311251635: the M41-B4 example — a nether-style dimension whose sea is water.
        DimensionSpawnContext netherWater = DimensionSpawnContext.forId(311251635);
        assertEquals(1, netherWater.generatorType());
        assertTrue(netherWater.netherStyle());
        assertEquals(DimensionSpawnContext.Fluid.WATER, netherWater.fluid());
        assertTrue(netherWater.hasWaterBody());

        // 238611899: a floating spec never has a fluid layer, even when the liquid draw was lava.
        DimensionSpawnContext floating = DimensionSpawnContext.forId(238611899);
        assertEquals(2, floating.generatorType());
        assertEquals(DimensionSpawnContext.Fluid.NONE, floating.fluid());
        assertEquals(0, floating.sceneDepth());

        // 1509770648: a 20w14 solid "liquid" (the 1/5 branch) is not a fluid either.
        DimensionSpawnContext solidLiquid = DimensionSpawnContext.forId(1509770648);
        assertEquals(0, solidLiquid.generatorType());
        assertEquals(DimensionSpawnContext.Fluid.NONE, solidLiquid.fluid());
        assertEquals(98, solidLiquid.seaLevel());
        assertFalse(solidLiquid.hasWaterBody());
        assertFalse(solidLiquid.hasLavaSea());
    }

    @Test
    @DisplayName("the context depends on the dimension id and on nothing else")
    void contextIsDeterministicPerId() {
        for (int id : new int[] {362966546, 205338191, 238611899, 345000259, 1509770648, -7}) {
            assertEquals(contextSignature(DimensionSpawnContext.forId(id)),
                    contextSignature(DimensionSpawnContext.forId(id)),
                    "same id must produce the same context");
        }
        assertNotEquals(contextSignature(DimensionSpawnContext.forId(362966546)),
                contextSignature(DimensionSpawnContext.forId(1509770648)),
                "two ids should not be forced into the same context");
    }

    private static String contextSignature(DimensionSpawnContext context) {
        return context.generatorType() + "|" + context.fluid() + "|" + context.seaLevel() + "|"
                + context.minY();
    }

    @Test
    @DisplayName("a sea shallower than minSeaDepth is not a water body (noodle/line-plane bottom sea)")
    void minSeaDepthSkipsTechnicalBottomSea() {
        // The noodle preset: sea level -55, noise bottom -64 -> 9 layers.
        DimensionSpawnContext noodleLike =
                DimensionSpawnContext.of(123, 0, DimensionSpawnContext.Fluid.WATER, -55, -64);
        assertEquals(9, noodleLike.sceneDepth());
        assertFalse(noodleLike.hasWaterBody(), "default min depth 16 must skip the 9-layer sea");
        // The line/plane preset: sea level == min_y -> no layer at all.
        DimensionSpawnContext linePlaneLike =
                DimensionSpawnContext.of(124, 0, DimensionSpawnContext.Fluid.WATER, -64, -64);
        assertEquals(0, linePlaneLike.sceneDepth());
        assertFalse(linePlaneLike.hasWaterBody());
        // The caves/nether preset: y=-64..31 -> 96 layers.
        DimensionSpawnContext netherWater =
                DimensionSpawnContext.of(125, 1, DimensionSpawnContext.Fluid.WATER, 32, -64);
        assertEquals(96, netherWater.sceneDepth());
        assertTrue(netherWater.hasWaterBody());
        // The tuning hook: 0 makes every fluid layer a body (diagnostics only).
        TuningSupport.override(DimensionSpawnTuning.MIN_SEA_DEPTH, "0");
        assertTrue(noodleLike.hasWaterBody());
    }

    @Test
    @DisplayName("a water body only supplements the water categories, a lava sea only CREATURE")
    void categoryRouting() {
        DimensionSpawnContext water =
                DimensionSpawnContext.of(42, 1, DimensionSpawnContext.Fluid.WATER, 32, -64);
        assertEquals(4, DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water).size());
        assertEquals(1, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, water).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.CREATURE, water).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.AMBIENT, water).size());

        DimensionSpawnContext lava =
                DimensionSpawnContext.of(43, 1, DimensionSpawnContext.Fluid.LAVA, 32, -64);
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, lava).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, lava).size());
        assertEquals(1, DimensionSpawnFactory.plannedEntries(MobCategory.CREATURE, lava).size());

        DimensionSpawnContext dry =
                DimensionSpawnContext.of(44, 0, DimensionSpawnContext.Fluid.NONE, 63, -64);
        for (MobCategory category : MobCategory.values()) {
            assertEquals(0, DimensionSpawnFactory.plannedEntries(category, dry).size(),
                    "a dimension without a fluid must not get any supplemental entry: " + category);
        }
    }

    @Test
    @DisplayName("the planned entries are the fish / drowned / strider set only")
    void plannedEntityIds() {
        DimensionSpawnContext water =
                DimensionSpawnContext.of(7, 1, DimensionSpawnContext.Fluid.WATER, 32, -64);
        Set<String> fish = new LinkedHashSet<>();
        for (DimensionSpawnFactory.PlannedSpawn spawn
                : DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water)) {
            fish.add(spawn.entityId());
            assertTrue(spawn.weight() >= 1 && spawn.weight() <= 20, "weight range " + spawn);
            assertTrue(spawn.minCount() >= 1 && spawn.maxCountInclusive() >= spawn.minCount(),
                    "group range " + spawn);
        }
        assertEquals(Set.of("minecraft:cod", "minecraft:salmon", "minecraft:tropical_fish",
                "minecraft:pufferfish"), fish);

        List<DimensionSpawnFactory.PlannedSpawn> monsters =
                DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, water);
        assertEquals(1, monsters.size());
        assertEquals("minecraft:drowned", monsters.get(0).entityId());

        List<DimensionSpawnFactory.PlannedSpawn> creatures =
                DimensionSpawnFactory.plannedEntries(MobCategory.CREATURE,
                        DimensionSpawnContext.of(7, 1, DimensionSpawnContext.Fluid.LAVA, 32, -64));
        assertEquals(1, creatures.size());
        assertEquals("minecraft:strider", creatures.get(0).entityId());
    }

    // ---------------------------------------------------------------------------------------
    // Determinism
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the planned table is a pure function of (dimension id, context, config)")
    void plannedEntriesAreDeterministic() {
        DimensionSpawnContext water =
                DimensionSpawnContext.of(123456, 0, DimensionSpawnContext.Fluid.WATER, 80, -64);
        List<DimensionSpawnFactory.PlannedSpawn> first =
                DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water);
        List<DimensionSpawnFactory.PlannedSpawn> second =
                DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water);
        assertEquals(first, second);

        // The per-dimension weight hash is stable and dimension-specific.
        long seed = DimensionSpawnFactory.weightSeed(123456, "minecraft:cod");
        assertEquals(seed, DimensionSpawnFactory.weightSeed(123456, "minecraft:cod"));
        assertNotEquals(seed, DimensionSpawnFactory.weightSeed(123457, "minecraft:cod"));
        assertNotEquals(DimensionSpawnFactory.weightSeed(1, "minecraft:cod"),
                DimensionSpawnFactory.weightSeed(1, "minecraft:salmon"));
        // Two ids with the same context differ at least somewhere in the weight set.
        List<DimensionSpawnFactory.PlannedSpawn> sameContextOtherId =
                DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT,
                        DimensionSpawnContext.of(123457, 0, DimensionSpawnContext.Fluid.WATER,
                                80, -64));
        assertNotEquals(first, sameContextOtherId);
    }

    // ---------------------------------------------------------------------------------------
    // Duplicate filter
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("entries already present in the biome table are dropped by entity id")
    void duplicatesAreFilteredById() {
        DimensionSpawnContext water =
                DimensionSpawnContext.of(9, 0, DimensionSpawnContext.Fluid.WATER, 63, -64);
        List<DimensionSpawnFactory.PlannedSpawn> planned =
                DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water);
        Set<String> present = Set.of("minecraft:cod", "minecraft:tropical_fish");
        List<DimensionSpawnFactory.PlannedSpawn> missing =
                DimensionSpawnFactory.filterDuplicates(planned, present);
        assertEquals(2, missing.size());
        Set<String> ids = new LinkedHashSet<>();
        for (DimensionSpawnFactory.PlannedSpawn spawn : missing) {
            ids.add(spawn.entityId());
        }
        assertEquals(Set.of("minecraft:salmon", "minecraft:pufferfish"), ids);

        Set<String> all = new LinkedHashSet<>();
        for (DimensionSpawnFactory.PlannedSpawn spawn : planned) {
            all.add(spawn.entityId());
        }
        assertEquals(0, DimensionSpawnFactory.filterDuplicates(planned, all).size(),
                "a vanilla ocean biome (all four fish present) gets no duplicate");
    }

    // ---------------------------------------------------------------------------------------
    // Config switches
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the master switch defaults to on and turns the whole feature off when false")
    void masterSwitch() {
        assertTrue(DimensionSpawnTuning.enabled(), "dimensionSpawning.enabled must default to true");
        DimensionSpawnContext water =
                DimensionSpawnContext.of(5, 0, DimensionSpawnContext.Fluid.WATER, 63, -64);
        assertEquals(4, DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water).size());
        assertEquals(1, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, water).size());

        TuningSupport.override(DimensionSpawnTuning.ENABLED, "false");
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, water).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.CREATURE,
                DimensionSpawnContext.of(5, 1, DimensionSpawnContext.Fluid.LAVA, 32, -64)).size());
        assertFalse(DimensionSpawnFactory.supplements(MobCategory.WATER_AMBIENT, water));
    }

    @Test
    @DisplayName("the per-group switches default to on and can be turned off independently")
    void groupSwitches() {
        assertTrue(DimensionSpawnTuning.waterFish());
        assertTrue(DimensionSpawnTuning.drowned());
        assertTrue(DimensionSpawnTuning.strider());
        DimensionSpawnContext water =
                DimensionSpawnContext.of(5, 0, DimensionSpawnContext.Fluid.WATER, 63, -64);
        DimensionSpawnContext lava =
                DimensionSpawnContext.of(5, 1, DimensionSpawnContext.Fluid.LAVA, 32, -64);

        TuningSupport.override(DimensionSpawnTuning.WATER_FISH, "false");
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water).size());
        assertEquals(1, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, water).size());

        TuningSupport.override(DimensionSpawnTuning.WATER_FISH, "true");
        TuningSupport.override(DimensionSpawnTuning.DROWNED, "false");
        assertEquals(4, DimensionSpawnFactory.plannedEntries(MobCategory.WATER_AMBIENT, water).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER, water).size());
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.MONSTER,
                DimensionSpawnContext.of(5, 0, DimensionSpawnContext.Fluid.WATER, 63, -64)).size());

        TuningSupport.override(DimensionSpawnTuning.DROWNED, "true");
        TuningSupport.override(DimensionSpawnTuning.STRIDER, "false");
        assertEquals(0, DimensionSpawnFactory.plannedEntries(MobCategory.CREATURE, lava).size());
    }

    @Test
    @DisplayName("minSeaDepth is a clamped integer key with a 16-layer default")
    void minSeaDepthKey() {
        assertEquals(16, DimensionSpawnTuning.minSeaDepth());
        TuningSupport.override(DimensionSpawnTuning.MIN_SEA_DEPTH, "64");
        assertEquals(64, DimensionSpawnTuning.minSeaDepth());
        DimensionSpawnContext shallow =
                DimensionSpawnContext.of(5, 1, DimensionSpawnContext.Fluid.WATER, 32, -64);
        assertEquals(96, shallow.sceneDepth());
        assertTrue(shallow.hasWaterBody());
        TuningSupport.override(DimensionSpawnTuning.MIN_SEA_DEPTH, "100");
        assertFalse(shallow.hasWaterBody());
    }
}
