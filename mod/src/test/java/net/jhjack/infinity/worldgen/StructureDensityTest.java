package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement.FrequencyReductionMethod;
import org.junit.jupiter.api.Test;

/**
 * Density parity between 20w14's 17 structure types and the port's 26.3 placements.
 *
 * <p>The 1.16 placement parameters are quoted from the deobfuscated reference sources:
 * {@code MineshaftFeature.java:26-31} (per-chunk {@code nextDouble() < nextFloat()/2}),
 * {@code BuriedTreasureFeature.java:25-33} (per-chunk
 * {@code setLargeFeatureWithSalt(..., 10387320); nextFloat() < nextFloat()/20}),
 * {@code NetherFortressFeature.java:37-49} (1/3 per 16×16-chunk region, one chunk in the inner
 * 8×8), {@code structure/NetherFossilFeature.java:25-47} (spacing 2 / separation 1 / salt
 * 14357921) and {@code G03.java:138-139} (only even/even chunks).
 *
 * <p>The test does not build a 26.3 {@code StructurePlacement}: its class initialiser needs the game
 * bootstrap (the placement codec touches {@code BuiltInRegistries}), which a plain JUnit JVM never
 * runs. {@link GeneratedStructureRegistry#explicitSpread(int, String)} carries the same parameters as
 * a pure record, and {@code SpreadPlacement#toPlacement()} — the only place that constructs the real
 * object — is a one-to-one argument pass pinned by the javap signature quoted on it.
 */
class StructureDensityTest {

    /** {@code draw(21)} contains mineshaft (index 0); its p is large enough to be interesting. */
    private static final int MINESHAFT_BIOME = 21;

    /** {@code draw(2)} contains buried treasure (index 12). */
    private static final int BURIED_TREASURE_BIOME = 2;

    /** {@code draw(4242)} is empty — a legitimate original outcome. */
    private static final int EMPTY_BIOME = 4242;

    // -------------------------------------------------------------------------------------
    // Captured probabilities
    // -------------------------------------------------------------------------------------

    @Test
    void capturedProbabilitiesMatchAnIndependentReplay() {
        int mineshafts = 0;
        int treasures = 0;
        for (int id = -200; id < 800; id++) {
            float[] expected = replayConfig(id);
            assertEquals(expected[0], RandomStructureSelection.mineshaftProbability(id), 0.0F,
                    "mineshaft probability of biome " + id);
            assertEquals(expected[1], RandomStructureSelection.buriedTreasureProbability(id), 0.0F,
                    "buried treasure probability of biome " + id);
            if (expected[0] > 0.0F) {
                mineshafts++;
            }
            if (expected[1] > 0.0F) {
                treasures++;
            }
        }
        // Both types are rare (roughly 11% of biomes), so a few hundred draws over 1000 ids is
        // expected; zero would mean the capture never fires and the real assertion above is vacuous.
        assertTrue(mineshafts > 50, "only " + mineshafts + " of 1000 biomes drew a mineshaft");
        assertTrue(treasures > 20, "only " + treasures + " of 1000 biomes drew buried treasure");
    }

    @Test
    void probabilitiesArePerBiomeAndTheUndrawnSentinelIsZero() {
        float low = RandomStructureSelection.mineshaftProbability(MINESHAFT_BIOME);
        assertNotEquals(0.25F, low, 1.0E-6F,
                "mineshaft p must be the biome's own draw, not the 0.25 mean");
        assertTrue(low > 0.0F && low < 0.5F, "p out of range: " + low);

        assertEquals(RandomStructureSelection.Probabilities.NONE,
                RandomStructureSelection.probabilities(EMPTY_BIOME));
        assertEquals(List.of(), RandomStructureSelection.draw(EMPTY_BIOME));
        assertEquals(0.0F, RandomStructureSelection.mineshaftProbability(EMPTY_BIOME));
        assertEquals(0.0F, RandomStructureSelection.buriedTreasureProbability(EMPTY_BIOME));
    }

    // -------------------------------------------------------------------------------------
    // Per-type placements
    // -------------------------------------------------------------------------------------

    @Test
    void mineshaftUsesLegacyType3WithTheCapturedProbability() {
        assertTrue(RandomStructureSelection.draw(MINESHAFT_BIOME).contains(0),
                "test fixture biome no longer draws a mineshaft");
        GeneratedStructureRegistry.SpreadPlacement spread =
                GeneratedStructureRegistry.explicitSpread(MINESHAFT_BIOME, "mineshaft");
        assertEquals(1, spread.spacing(), "mineshaft is a per-chunk candidate");
        assertEquals(0, spread.separation());
        assertEquals(RandomStructureSelection.mineshaftProbability(MINESHAFT_BIOME),
                spread.frequency(), 0.0F);
        assertEquals(FrequencyReductionMethod.LEGACY_TYPE_3, spread.frequencyReductionMethod(),
                "LEGACY_TYPE_3 is setLargeFeatureSeed + nextDouble, the 1.16 mineshaft reducer");
        assertEquals(0, spread.salt());
    }

    @Test
    void buriedTreasureUsesLegacyType2WithTheCapturedProbability() {
        assertTrue(RandomStructureSelection.draw(BURIED_TREASURE_BIOME).contains(12),
                "test fixture biome no longer draws buried treasure");
        GeneratedStructureRegistry.SpreadPlacement spread =
                GeneratedStructureRegistry.explicitSpread(BURIED_TREASURE_BIOME, "buried_treasure");
        assertEquals(1, spread.spacing(), "buried treasure is a per-chunk candidate");
        assertEquals(0, spread.separation());
        assertEquals(RandomStructureSelection.buriedTreasureProbability(BURIED_TREASURE_BIOME),
                spread.frequency(), 0.0F);
        assertEquals(FrequencyReductionMethod.LEGACY_TYPE_2, spread.frequencyReductionMethod(),
                "LEGACY_TYPE_2 is setLargeFeatureWithSalt(..., 10387320) + nextFloat");
        assertEquals(10387320, spread.salt());
        assertEquals(new Vec3i(9, 0, 9), spread.locateOffset(),
                "the 26.3 buried_treasures set uses locate_offset [9, 0, 9]");
    }

    @Test
    void netherFossilIsTwoByOneWithoutAFrequencyReduction() {
        GeneratedStructureRegistry.SpreadPlacement spread =
                GeneratedStructureRegistry.explicitSpread(0, "nether_fossil");
        assertEquals(2, spread.spacing());
        assertEquals(1, spread.separation());
        assertEquals(1.0F, spread.frequency(), "one start per 2x2 chunks = 1/4 of all chunks");
        assertEquals(FrequencyReductionMethod.DEFAULT, spread.frequencyReductionMethod());
        assertEquals(14357921, spread.salt(), "1.16 NetherFossilFeature's hard-coded salt");
        assertEquals(Vec3i.ZERO, spread.locateOffset());
    }

    @Test
    void shipIsExactlyOneStartPerEvenEvenChunk() {
        GeneratedStructureRegistry.SpreadPlacement spread =
                GeneratedStructureRegistry.explicitSpread(0, RandomStructureSelection.SHIP_MODERN_ID);
        assertEquals(2, spread.spacing());
        assertEquals(1, spread.separation(),
                "spacing - separation = 1 makes nextInt(1) = 0, i.e. the even/even chunk of each 2x2");
        assertEquals(1.0F, spread.frequency(), "every even/even chunk is a ship attempt");
        assertEquals(FrequencyReductionMethod.DEFAULT, spread.frequencyReductionMethod());

        // Every candidate chunk of a 2x2 region is its even/even chunk, which is exactly the
        // 1.16 isFeatureChunk test; the even/even lattice is 1/4 of all chunks.
        int chunks = 0;
        int candidates = 0;
        for (int chunkX = -16; chunkX < 16; chunkX++) {
            for (int chunkZ = -16; chunkZ < 16; chunkZ++) {
                chunks++;
                if ((chunkX & 1) == 0 && (chunkZ & 1) == 0) {
                    candidates++;
                }
            }
        }
        assertEquals(0.25, (double) candidates / chunks, 1.0E-9,
                "the even/even lattice is exactly " + 1.0 / (spread.spacing() * spread.spacing())
                        + " of all chunks");
    }

    @Test
    void fortressReproducesThePerRegionThird() {
        GeneratedStructureRegistry.SpreadPlacement spread =
                GeneratedStructureRegistry.explicitSpread(0, "fortress");
        assertEquals(16, spread.spacing(), "1.16 uses a 16x16-chunk region");
        assertEquals(8, spread.separation(), "the candidate is one chunk of the inner 8x8");
        assertEquals(1.0F / 3.0F, spread.frequency());
        assertEquals(FrequencyReductionMethod.LEGACY_TYPE_1, spread.frequencyReductionMethod(),
                "LEGACY_TYPE_1 is the seed^region<<4 -> nextInt() -> nextInt(3)==0 reducer");
        // 1/3 per 16x16 region = 1/768 per chunk on average; the 1/192 often quoted is the
        // probability conditional on the chunk being one of the 8x8 eligible ones.
        assertEquals(1.0 / 768.0,
                spread.frequency() / (double) (spread.spacing() * spread.spacing()), 1.0E-9);
        // LEGACY_TYPE_1 computes nextInt((int) (1 / frequency)); 1/3 as a float must round back to
        // exactly 3, otherwise the reducer silently becomes a 1/2 or 1/4 check.
        assertEquals(3, (int) (1.0F / spread.frequency()));
    }

    @Test
    void everyOtherTypeStillCopiesTheVanillaSetPlacement() {
        // stronghold is no longer in this list: since the structure-coverage fix it has an explicit
        // random spread (the vanilla concentric rings cannot reach a generated biome). See
        // StructureCoverageTest#strongholdUsesARandomSpread.
        for (String id : List.of("igloo", "jungle_pyramid", "desert_pyramid", "swamp_hut", "monument",
                "end_city", "mansion", "shipwreck", "village_plains", "ocean_ruin_cold",
                "pillager_outpost")) {
            assertNull(GeneratedStructureRegistry.explicitSpread(0, id),
                    id + " must keep the vanilla set's own placement");
        }
    }

    // -------------------------------------------------------------------------------------
    // Independent oracle: 20w14's GeneratedBiome RNG, replayed without the production helpers.
    // -------------------------------------------------------------------------------------

    /**
     * Replays {@code RandomBiomeFactory.drawPrefix} + carvers + spawners + the interleaved structure
     * draws and returns {@code [mineshaft p, buried treasure p]} exactly as the original's
     * {@code MineshaftConfiguration.random} / {@code BuriedTreasureConfiguration.random} would.
     */
    private static float[] replayConfig(int oldId) {
        Random random = new Random(oldId);
        RandomBiomeFactory.drawPrefix(random);

        // Util.randomObjectStream(random, 4, Registry.CARVER): nextInt(4), then per first occurrence
        // nextInt(2) (carving step) and nextFloat() (probability).
        int carvers = random.nextInt(4);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < carvers; i++) {
            int carver = random.nextInt(RandomStructureSelection.CARVER_COUNT);
            if (seen.add(carver)) {
                random.nextInt(2);
                random.nextFloat();
            }
        }

        // Util.randomObjectStream(random, 32, Registry.ENTITY_TYPE): nextInt(32), then per first
        // occurrence nextInt(4) minCount, nextInt(4) maxCount delta, nextInt(20) weight.
        int spawners = random.nextInt(32);
        seen.clear();
        for (int i = 0; i < spawners; i++) {
            int entity = random.nextInt(RandomStructureSelection.ENTITY_TYPE_COUNT);
            if (seen.add(entity)) {
                random.nextInt(4);
                random.nextInt(4);
                random.nextInt(20);
            }
        }

        // Util.randomObjectStream(random, 5, Registry.STRUCTURE_FEATURE), replayed interleaved:
        // each index draw is immediately followed by the decoration step and that structure's
        // config draw, and only the first occurrence of an index pays for them (distinct()).
        int structures = random.nextInt(RandomStructureSelection.MAX_STRUCTURES + 1);
        seen.clear();
        float mineshaft = 0.0F;
        float buriedTreasure = 0.0F;
        for (int i = 0; i < structures; i++) {
            int index = random.nextInt(RandomStructureSelection.STRUCTURE_COUNT);
            if (!seen.add(index)) {
                continue;
            }
            random.nextInt(RandomStructureSelection.DECORATION_STEP_COUNT);
            switch (index) {
                case 0 -> {                       // MineshaftConfiguration.random: f / 2 then type
                    mineshaft = random.nextFloat() / 2.0F;
                    random.nextInt(2);
                }
                case 5 -> {                       // OceanRuinConfiguration.random
                    random.nextInt(2);
                    random.nextFloat();
                    random.nextFloat();
                }
                case 12 ->                        // BuriedTreasureConfiguration.random: f / 20
                        buriedTreasure = random.nextFloat() / 20.0F;
                case 13 -> random.nextBoolean();  // ShipwreckConfiguration.random
                case 14 -> {                      // VillageConfiguration.random
                    random.nextInt(5);
                    random.nextInt(10);
                }
                default -> {                      // NoneFeatureConfiguration.random: no draws
                }
            }
        }
        return new float[] {mineshaft, buriedTreasure};
    }
}
