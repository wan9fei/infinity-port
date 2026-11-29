package net.jhjack.infinity.worldgen.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M42-D packed test-dimension / trial-chambers-fix maths: test-dimension keys, synthetic ids, the
 * per-structure parameter resolution, the heavy-block-entity strip rule and the tick sampler.
 *
 * <p>Deliberately a <b>pure JVM</b> test (no {@code Bootstrap.bootStrap()}): {@link PackedTesting} is
 * Minecraft-free and only reads the generic tuning layer through {@link PackedTuning}, so the whole
 * non-engine part of {@code /infinity packedtest} is pinned without a game registry.
 */
class PackedTestingTest {

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    // ---------------------------------------------------------------------------------------
    // Structure ids / keys
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("normaliseStructureId accepts bare/namespaced vanilla ids, lower-cases and rejects junk")
    void normaliseStructureIdIsStrictAndForgiving() {
        assertEquals("minecraft:trial_chambers", PackedTesting.normaliseStructureId("trial_chambers"));
        assertEquals("minecraft:trial_chambers",
                PackedTesting.normaliseStructureId(" minecraft:trial_chambers "));
        assertEquals("minecraft:trial_chambers",
                PackedTesting.normaliseStructureId("TRIAL_CHAMBERS"),
                "ids are lower-cased for the user");
        assertEquals("minecraft:stronghold", PackedTesting.normaliseStructureId("stronghold"));
        assertEquals("infinity:ship", PackedTesting.normaliseStructureId("infinity:ship"));
        assertTrue(PackedTesting.normaliseStructureId("minecraft:ancient_city/temple")
                .startsWith("minecraft:ancient_city/"), "a '/' is legal in a path");
        assertEquals("", PackedTesting.normaliseStructureId(null));
        assertEquals("", PackedTesting.normaliseStructureId(""));
        assertEquals("", PackedTesting.normaliseStructureId("   "));
        assertEquals("", PackedTesting.normaliseStructureId("trial chambers"),
                "spaces are not legal in a registry id");
        assertEquals("", PackedTesting.normaliseStructureId("minecraft:trial_chambers!"));
        assertEquals("", PackedTesting.normaliseStructureId(":trial_chambers"),
                "an empty namespace is not legal");
    }

    @Test
    @DisplayName("test dimension keys are test_packed_<token> and invertible for the vanilla namespace")
    void testKeyPathsRoundTrip() {
        String id = "trial_chambers";
        assertEquals("trial_chambers", PackedTesting.structureToken(id));
        assertEquals("test_packed_trial_chambers", PackedTesting.testKeyPath(id));
        assertTrue(PackedTesting.isTestKeyPath("test_packed_trial_chambers"));
        assertFalse(PackedTesting.isTestKeyPath("test_packed_"), "an empty token is not a key");
        assertFalse(PackedTesting.isTestKeyPath("dim_7"));
        assertEquals("trial_chambers",
                PackedTesting.tokenFromTestKeyPath("test_packed_trial_chambers"));
        assertEquals("", PackedTesting.tokenFromTestKeyPath("dim_7"));
        assertEquals("minecraft:trial_chambers",
                PackedTesting.structureIdFromToken("trial_chambers"));
        assertEquals("", PackedTesting.structureIdFromToken(""));
        assertEquals("", PackedTesting.structureIdFromToken("bad token"));
        assertEquals("", PackedTesting.testKeyPath("bad token"));
    }

    @Test
    @DisplayName("synthetic test-dimension ids are stable, marked and never the NO_DIMENSION sentinel")
    void syntheticIdsAreStableAndMarked() {
        for (String id : List.of("trial_chambers", "mineshaft", "stronghold", "ancient_city")) {
            int first = PackedTesting.syntheticDimensionId(id);
            int second = PackedTesting.syntheticDimensionId(
                    PackedTesting.normaliseStructureId(id));
            assertEquals(first, second, "the synthetic id must not depend on a restart");
            assertTrue(PackedTesting.isSyntheticDimensionId(first),
                    id + " id " + first + " must carry the synthetic marker");
            assertFalse(PackedTesting.syntheticDimensionId(id) == PackedMath.NO_DIMENSION);
        }
        // Different structures get different slots (the registry key must not be shared).
        int trial = PackedTesting.syntheticDimensionId("trial_chambers");
        int stronghold = PackedTesting.syntheticDimensionId("stronghold");
        int mineshaft = PackedTesting.syntheticDimensionId("mineshaft");
        assertFalse(trial == stronghold, "trial/stronghold slot collision");
        assertFalse(trial == mineshaft, "trial/mineshaft slot collision");
        assertFalse(stronghold == mineshaft, "stronghold/mineshaft slot collision");
        assertFalse(PackedTesting.isSyntheticDimensionId(0));
        assertFalse(PackedTesting.isSyntheticDimensionId(PackedMath.NO_DIMENSION));
        assertEquals(PackedMath.NO_DIMENSION,
                PackedTesting.syntheticDimensionId("bad token"));
    }

    @Test
    @DisplayName("allowedStructures normalises the pool, drops blanks and duplicates")
    void allowedStructuresNormalisesThePool() {
        assertEquals(List.of("minecraft:trial_chambers", "minecraft:mineshaft",
                        "minecraft:stronghold"),
                PackedTesting.allowedStructures(List.of("trial_chambers", "mineshaft", "stronghold")));
        assertEquals(List.of("minecraft:trial_chambers"),
                PackedTesting.allowedStructures(List.of("trial_chambers", " ", "",
                        "TRIAL_CHAMBERS")));
        assertEquals(List.of(), PackedTesting.allowedStructures(null));
        assertEquals(List.of(), PackedTesting.allowedStructures(List.of()));
    }

    // ---------------------------------------------------------------------------------------
    // Per-structure parameters
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("resolveParams inherits the globals and clamps every knob")
    void resolveParamsInheritsAndClamps() {
        PackedTesting.Params inherited = PackedTesting.resolveParams(0, 16, 8, 8, 3072, true,
                PackedTesting.CopyMode.CLONE, 4, 2, PackedTesting.Overrides.INHERIT);
        assertEquals(0, inherited.copies());
        assertEquals(16, inherited.maxCopies());
        assertEquals(8, inherited.overlap());
        assertEquals(8, inherited.heightMargin());
        assertEquals(3072, inherited.maxPieces());
        assertEquals(4, inherited.spacing());
        assertEquals(2, inherited.separation());
        assertEquals(PackedTesting.CopyMode.CLONE, inherited.copyMode());
        assertTrue(inherited.stripHeavy());

        PackedTesting.Overrides overrides = new PackedTesting.Overrides(6, 8, 4, 2048, 6, false,
                PackedTesting.CopyMode.REGENERATE);
        PackedTesting.Params tuned = PackedTesting.resolveParams(0, 16, 8, 8, 3072, true,
                PackedTesting.CopyMode.CLONE, 4, 2, overrides);
        assertEquals(6, tuned.copies());
        assertEquals(8, tuned.maxCopies());
        assertEquals(4, tuned.overlap());
        assertEquals(2048, tuned.maxPieces());
        // per-structure spacing 6: separation repair keeps it under the spacing (global 2 survives).
        assertEquals(6, tuned.spacing());
        assertEquals(2, tuned.separation());
        assertFalse(tuned.stripHeavy());
        assertEquals(PackedTesting.CopyMode.REGENERATE, tuned.copyMode());

        // Out-of-range values are clamped into the engine's legal ranges.
        PackedTesting.Params clamped = PackedTesting.resolveParams(0, 16, 8, 8, 3072, true,
                PackedTesting.CopyMode.CLONE, 4, 2,
                new PackedTesting.Overrides(99, 0, -3, 0, 0, null, null));
        assertEquals(PackedMath.MAX_COPIES_HARD_CAP, clamped.copies());
        assertEquals(1, clamped.maxCopies());
        assertEquals(0, clamped.overlap());
        assertEquals(32, clamped.maxPieces(), "0 maxPieces is clamped to the engine minimum");
        assertEquals(1, clamped.spacing(), "0 spacing is clamped to one chunk");
        assertEquals(0, clamped.separation());
        assertEquals(PackedTesting.CopyMode.CLONE, clamped.copyMode(), "null copyMode inherits");
    }

    @Test
    @DisplayName("CopyMode parses a1/a2 and tolerates inherit")
    void copyModeParsesTokens() {
        assertEquals(PackedTesting.CopyMode.REGENERATE, PackedTesting.CopyMode.parse("a1"));
        assertEquals(PackedTesting.CopyMode.REGENERATE, PackedTesting.CopyMode.parse(" REGENERATE "));
        assertEquals(PackedTesting.CopyMode.CLONE, PackedTesting.CopyMode.parse("a2"));
        assertEquals(PackedTesting.CopyMode.CLONE, PackedTesting.CopyMode.parse("clone"));
        assertNull(PackedTesting.CopyMode.parse("inherit"));
        assertNull(PackedTesting.CopyMode.parse(""));
        assertNull(PackedTesting.CopyMode.parse(null));
        assertEquals("a1", PackedTesting.CopyMode.REGENERATE.token());
        assertEquals("a2", PackedTesting.CopyMode.CLONE.token());
    }

    @Test
    @DisplayName("PackedTuning per-structure defaults inherit and runtime overrides apply per structure")
    void perStructureTuningInheritsAndOverrides() {
        PackedTesting.Params trial = PackedTuning.paramsFor("trial_chambers");
        assertEquals(PackedTuning.maxPieces(), trial.maxPieces(), "default = inherit");
        assertEquals(PackedTuning.copies(), trial.copies());
        assertEquals(PackedTuning.spacing(), trial.spacing());
        for (String token : List.of("trial_chambers", "mineshaft", "stronghold", "fortress",
                "bastion_remnant", "ancient_city", "end_city", "mansion", "monument")) {
            assertTrue(PackedTuning.hasPerStructureKeys(token),
                    "shipped pool structure must have per-structure keys: " + token);
        }
        assertFalse(PackedTuning.hasPerStructureKeys("igloo"),
                "only the shipped pool structures have per-structure keys");
        PackedTesting.Params igloo = PackedTuning.paramsFor("igloo");
        assertEquals(PackedTuning.maxPieces(), igloo.maxPieces());
        // M42-D measured default: the stronghold ships A1 (different layout per copy) because the
        // identical-copy period was the user complaint; the other two keep the global A2 clone.
        assertEquals(PackedTesting.CopyMode.REGENERATE,
                PackedTuning.paramsFor("stronghold").copyMode(),
                "stronghold ships copyMode=a1");
        assertEquals(PackedTuning.copyMode(), PackedTuning.paramsFor("trial_chambers").copyMode());
        assertEquals(PackedTuning.copyMode(), PackedTuning.paramsFor("mineshaft").copyMode());

        TuningSupport.override("packed.trial_chambers.maxPieces", "2048");
        TuningSupport.override("packed.trial_chambers.copies", "6");
        TuningSupport.override("packed.trial_chambers.overlap", "4");
        TuningSupport.override("packed.trial_chambers.stripHeavy", "false");
        TuningSupport.override("packed.trial_chambers.copyMode", "a1");
        TuningSupport.override("packed.trial_chambers.spacing", "6");
        PackedTesting.Params tuned = PackedTuning.paramsFor("trial_chambers");
        assertEquals(2048, tuned.maxPieces());
        assertEquals(6, tuned.copies());
        assertEquals(4, tuned.overlap());
        assertFalse(tuned.stripHeavy());
        assertEquals(PackedTesting.CopyMode.REGENERATE, tuned.copyMode());
        assertEquals(6, tuned.spacing());
        assertEquals(2, tuned.separation(), "separation stays repaired below the spacing");
        // Other structures still inherit the globals: the keys are truly per structure.
        assertEquals(PackedTuning.maxPieces(), PackedTuning.paramsFor("stronghold").maxPieces());
        assertEquals(PackedTuning.copies(), PackedTuning.paramsFor("mineshaft").copies());
        // Global switches still work through the same path, except where the per-structure default
        // wins: the stronghold keeps a1 even when the global mode is forced back to a2.
        TuningSupport.override("packed.copyMode", "a2");
        TuningSupport.override("packed.stripHeavy", "false");
        assertEquals(PackedTesting.CopyMode.REGENERATE,
                PackedTuning.paramsFor("stronghold").copyMode(), "per-structure default wins");
        assertEquals(PackedTesting.CopyMode.CLONE,
                PackedTuning.paramsFor("mineshaft").copyMode(), "minestaft follows the global a2");
        assertFalse(PackedTuning.paramsFor("stronghold").stripHeavy());
        assertTrue(PackedTuning.describe().contains("copyMode="));
        assertTrue(PackedTuning.describe().contains("stripHeavy="));
    }

    @Test
    @DisplayName("coversWindow keeps the from-bottom-to-top acceptance under reduced per-structure copies")
    void coversWindowKeepsTheAcceptance() {
        // usable = 384 - 2*8 = 368; trial-chambers spans measured 39-78 in the M40 smoke run.
        for (int span = 37; span <= 78; span++) {
            for (int copies = 6; copies <= 12; copies++) {
                assertTrue(PackedTesting.coversWindow(span, 368, 8, copies),
                        "span=" + span + " copies=" + copies + " must still fill the column");
            }
        }
        // A single tiny copy cannot fill the window; an explicit huge copy still reports coverage
        // only when it physically reaches the top.
        assertFalse(PackedTesting.coversWindow(40, 368, 8, 1));
        assertTrue(PackedTesting.coversWindow(368, 368, 8, 1));
        assertFalse(PackedTesting.coversWindow(0, 368, 8, 10));
        assertFalse(PackedTesting.coversWindow(40, 368, 8, 0));
    }

    // ---------------------------------------------------------------------------------------
    // Strip rules
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("strip floor is always above copy 0 and only strips the decorative copies")
    void stripFloorKeepsCopyZero() {
        int minY = -64;
        int margin = 8;
        int bottom = minY + margin;
        for (int span : new int[]{10, 40, 78, 120}) {
            int floor = PackedTesting.stripFloorY(minY, margin, span);
            int copy0Top = bottom + span - 1;
            assertTrue(floor > copy0Top,
                    "floor " + floor + " must stay above copy 0's top " + copy0Top);
            assertFalse(PackedTesting.shouldStripHeavyBlockEntity(true, copy0Top, floor),
                    "copy 0's top block entity must never be stripped");
            assertTrue(PackedTesting.shouldStripHeavyBlockEntity(true, floor, floor));
            assertTrue(PackedTesting.shouldStripHeavyBlockEntity(true, floor + 30, floor));
            assertFalse(PackedTesting.shouldStripHeavyBlockEntity(false, floor + 30, floor),
                    "packed.stripHeavy=false restores the old all-live behaviour");
        }
        assertEquals(bottom + 78, PackedTesting.stripFloorY(minY, margin, 78));
        assertEquals(minY, PackedTesting.stripFloorY(minY, 0, 0));
        assertEquals(minY, PackedTesting.stripFloorY(minY, -5, -3), "negative inputs clamp to 0");
        assertTrue(PackedTesting.isDecorativeCopy(1));
        assertTrue(PackedTesting.isDecorativeCopy(9));
        assertFalse(PackedTesting.isDecorativeCopy(0));
    }

    @Test
    @DisplayName("only heavy ticking block entities are stripped and every one has a decoration")
    void heavyBlockEntitiesAreClassified() {
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:trial_spawner"));
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:vault"));
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:mob_spawner"));
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:hopper"));
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:sculk_shrieker"));
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:sculk_sensor"));
        assertTrue(PackedTesting.isHeavyTickingBlockEntity("minecraft:sculk_catalyst"));
        assertFalse(PackedTesting.isHeavyTickingBlockEntity("minecraft:chest"));
        assertFalse(PackedTesting.isHeavyTickingBlockEntity("minecraft:decorated_pot"));
        assertFalse(PackedTesting.isHeavyTickingBlockEntity(null));
        assertEquals("minecraft:chiseled_tuff",
                PackedTesting.decorativeReplacement("minecraft:trial_spawner"));
        assertEquals("minecraft:chiseled_tuff", PackedTesting.decorativeReplacement("minecraft:vault"));
        assertEquals("minecraft:chiseled_tuff", PackedTesting.decorativeReplacement("minecraft:hopper"));
        assertEquals("minecraft:cobweb",
                PackedTesting.decorativeReplacement("minecraft:mob_spawner"));
        assertEquals("minecraft:sculk", PackedTesting.decorativeReplacement("minecraft:sculk_shrieker"));
        assertEquals("minecraft:sculk", PackedTesting.decorativeReplacement("minecraft:sculk_sensor"));
        assertEquals("minecraft:sculk", PackedTesting.decorativeReplacement("minecraft:sculk_catalyst"));
        assertNull(PackedTesting.decorativeReplacement("minecraft:chest"),
                "a loot chest must keep its block entity");
        assertNotNull(PackedTesting.HEAVY_TICKING_BLOCK_ENTITIES);
    }

    @Test
    @DisplayName("shouldKeepWorldGenMob thins deterministically near 1/oneIn and respects off switches")
    void worldGenMobThinningIsDeterministicAndBounded() {
        assertEquals(48, PackedTuning.worldGenMobOneIn());
        for (int i = 0; i < 100; i++) {
            assertTrue(PackedTesting.shouldKeepWorldGenMob(false, i, 64, -i, 48),
                    "stripHeavy=false keeps all worldgen mobs");
            assertTrue(PackedTesting.shouldKeepWorldGenMob(true, i, 64, -i, 1),
                    "oneIn=1 disables thinning");
            assertEquals(
                    PackedTesting.shouldKeepWorldGenMob(true, i * 3, 64 + i, -i * 5, 48),
                    PackedTesting.shouldKeepWorldGenMob(true, i * 3, 64 + i, -i * 5, 48));
        }
        int kept = 0;
        int total = 10_000;
        for (int i = 0; i < total; i++) {
            if (PackedTesting.shouldKeepWorldGenMob(true, i * 7, 64 + (i % 192), -i * 11, 48)) {
                kept++;
            }
        }
        double share = kept / (double) total;
        assertTrue(share > 0.01 && share < 0.035,
                "1-in-48 thinning expected near 0.0208, got " + share);

        TuningSupport.override("packed.worldGenMobOneIn", 256);
        assertEquals(256, PackedTuning.worldGenMobOneIn());
        assertTrue(PackedTuning.describe().contains("worldGenMobOneIn="));
    }

    @Test
    @DisplayName("packedSpawnOverrides promotes PIECE bounding checks to STRUCTURE")
    void packedSpawnOverridesPromotesPieceToStructure() {
        assertEquals(Map.of(), PackedStructure.packedSpawnOverrides(Map.of()));
        Map<MobCategory, StructureSpawnOverride> input = Map.of(
                MobCategory.MONSTER, new StructureSpawnOverride(
                        StructureSpawnOverride.BoundingBoxType.PIECE, WeightedList.of()),
                MobCategory.AMBIENT, new StructureSpawnOverride(
                        StructureSpawnOverride.BoundingBoxType.STRUCTURE, WeightedList.of()));
        Map<MobCategory, StructureSpawnOverride> promoted = PackedStructure.packedSpawnOverrides(input);
        assertEquals(StructureSpawnOverride.BoundingBoxType.STRUCTURE,
                promoted.get(MobCategory.MONSTER).boundingBox());
        assertEquals(StructureSpawnOverride.BoundingBoxType.STRUCTURE,
                promoted.get(MobCategory.AMBIENT).boundingBox());
    }

    // ---------------------------------------------------------------------------------------
    // Tick sampler
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("TickRing reports median/p95/p99/max, the laggy counts and the chunk range")
    void tickRingStatistics() {
        PackedTesting.TickRing ring = new PackedTesting.TickRing(100);
        assertEquals(PackedTesting.TickSummary.EMPTY, ring.summary(0));
        // Ten 1 ms level ticks, then one 60 ms laggy tick; the server tick interval is always 5 ms.
        for (int i = 0; i < 10; i++) {
            ring.add(1_000L, 5_000L, 100 + i);
        }
        ring.add(60_000L, 70_000L, 200);
        PackedTesting.TickSummary summary = ring.summary(0);
        assertEquals(11, summary.samples());
        assertEquals(1, summary.levelLaggyTicks(), "one level tick above the 50 ms threshold");
        assertEquals(1, summary.serverLaggyTicks(), "the server interval above the same threshold");
        assertEquals(60_000L, summary.levelMaxMicros());
        assertEquals(70_000L, summary.serverMaxMicros());
        // Nearest rank: p95 of 11 samples is index ceil(0.95*11)-1 = 10, i.e. the max.
        assertEquals(60_000L, summary.levelP95Micros());
        assertEquals(1_000L, summary.levelP50Micros());
        assertEquals(5_000L, summary.serverP50Micros());
        assertEquals(100, summary.chunkMin());
        assertEquals(200, summary.chunkMax());
        assertTrue(summary.describe().contains("levelLaggy=1"));
        assertTrue(summary.describe().contains("chunks=100..200"));

        // lastN only looks at the newest samples.
        PackedTesting.TickSummary lastTwo = ring.summary(2);
        assertEquals(2, lastTwo.samples());
        assertEquals(60_000L, lastTwo.levelMaxMicros());
    }

    @Test
    @DisplayName("TickRing wraps around its fixed capacity and keeps the newest samples only")
    void tickRingWrapsAndCaps() {
        PackedTesting.TickRing ring = new PackedTesting.TickRing(4);
        for (int i = 1; i <= 10; i++) {
            ring.add(i * 1_000L, i * 1_000L, i);
        }
        assertEquals(4, ring.size());
        PackedTesting.TickSummary summary = ring.summary(0);
        assertEquals(4, summary.samples());
        // The retained samples are 7,8,9,10 ms; nearest-rank p50 of four samples is index 1.
        assertEquals(8_000L, summary.levelP50Micros());
        assertEquals(10_000L, summary.levelMaxMicros());
        assertEquals(7, summary.chunkMin());
        assertEquals(10, summary.chunkMax());
        ring.clear();
        assertEquals(0, ring.size());
        assertEquals(PackedTesting.TickSummary.EMPTY, ring.summary(0));
    }

    @Test
    @DisplayName("percentile is nearest-rank and safe on tiny/unsorted-edge arrays")
    void percentileIsNearestRank() {
        long[] sorted = {1, 2, 3, 4, 5};
        assertEquals(1, PackedTesting.TickSummary.percentile(sorted, 0.0D));
        assertEquals(3, PackedTesting.TickSummary.percentile(sorted, 0.5D));
        assertEquals(5, PackedTesting.TickSummary.percentile(sorted, 1.0D));
        assertEquals(5, PackedTesting.TickSummary.percentile(sorted, 0.99D));
        assertEquals(0, PackedTesting.TickSummary.percentile(new long[0], 0.5D));
        assertEquals("1.50", PackedTesting.millis(1_500L));
    }
}
