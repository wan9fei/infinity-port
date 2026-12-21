package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.worldgen.structure.PackedTuning;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39 weighted-mode maths ({@code plan.mode=weighted}): the one mutual draw plus the amplified
 * second coin, and the M39b seven-way draw.
 *
 * <p>The default mode is {@code legacy} and must be bit-identical to the pre-M39 predicates (see
 * {@link PlanIdentityTest}); weighted mode is the opt-in way to change the surface/caves/floating
 * proportions. This test pins the maths: the weights are normalised, the amplified coin only fires
 * after a SURFACE draw, and the same id always resolves to the same plan.
 */
class PlanWeightedMathTest {

    /**
     * The modern-feature resolution of a plan touches {@code BasaltFeatureTrees} → {@code Blocks},
     * so the vanilla registries must be bootstrapped for a standalone run of this class too (the
     * full suite happens to bootstrap through other tests first).
     */
    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }
    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    @Test
    void weightedModeIsOffByDefault() {
        assertEquals("legacy", PlanTuning.planMode());
        assertTrue(!PlanTuning.weightedMode(), "the shipped default must be legacy");
        assertEquals(333, PlanTuning.weightSurface());
        assertEquals(333, PlanTuning.weightCaves());
        assertEquals(334, PlanTuning.weightFloating());
        assertEquals(30, PlanTuning.weightVoid());
        assertEquals(20, PlanTuning.weightFlat());
        assertEquals(50, PlanTuning.weightAmplified());
        assertEquals(0, PlanTuning.weightInverted());
        assertEquals(0, PlanTuning.weightMegastructure());
    }

    @Test
    void zeroWeightVariantsKeepExistingGameplayDrawsStable() {
        for (int id = 0; id < 8192; id++) {
            int original = ResolvedPlanResolver.drawKind(id, 6, 6, 6, 2, 0, 3, 2, 2);
            assertEquals(original, ResolvedPlanResolver.drawKind(id, 6, 6, 6, 2, 0, 3, 2, 2, 0, 0));
            assertTrue(original >= 0 && original < 8 && original != 4);
        }
    }

    @Test
    void optionalTerrainWeightsWorkIndependently() {
        for (String key : new String[]{"surface", "caves", "floating", "void", "flat",
                "noodle", "linePlane", "packed"}) TuningSupport.override("plan.weight." + key, 0);
        for (String variant : new String[]{"inverted", "megastructure"}) {
            TuningSupport.override("plan.weight." + variant, 1);
            for (int id : new int[]{47, 97, 145, 4242, 749222107}) {
                ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
                assertEquals(variant, plan.terrainVariant());
                assertTrue(plan.inverted() ^ plan.megastructure());
                assertEquals(plan.megastructure(), plan.randomizedDistricts());
                assertFalse(plan.withTerrain(variant, plan.minY(), plan.height()).randomizedDistricts());
                assertTrue(!plan.noodle() && !plan.linePlane() && !plan.flatPreset() && !plan.packedVoid());
            }
            TuningSupport.override("plan.weight." + variant, 0);
        }
    }

    @Test
    void defaultWeightsReproduceThePreM39Proportions() {
        Map<Integer, Integer> counts = new HashMap<>();
        int usable = 0;
        for (int id = 0; id <= 5000; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
            if (plan.noodle() || plan.linePlane()) {
                continue;
            }
            usable++;
            if (plan.voidPreset()) {
                counts.merge(-1, 1, Integer::sum);
            } else if (plan.flatPreset()) {
                counts.merge(-2, 1, Integer::sum);
            } else {
                counts.merge(plan.generatorType(), 1, Integer::sum);
            }
            if (plan.amplified()) {
                counts.merge(-3, 1, Integer::sum);
            }
        }
        assertTrue(usable > 4000, "usable weighted ids: " + usable);
        // surface/caves/floating ~1/3 each (the weighted table is 333/333/334 of 1050).
        for (int type = 0; type <= 2; type++) {
            double share = counts.getOrDefault(type, 0) / (double) usable;
            assertTrue(share > 0.30 && share < 0.36,
                    "type " + type + " share must stay near 1/3, was " + share);
        }
        double voidShare = counts.getOrDefault(-1, 0) / (double) usable;
        assertTrue(voidShare > 0.02 && voidShare < 0.045, "void share was " + voidShare);
        double flatShare = counts.getOrDefault(-2, 0) / (double) usable;
        assertTrue(flatShare > 0.01 && flatShare < 0.03, "flat share was " + flatShare);
        // Amplified is a second coin after a surface draw: ~5% of surfaces, ~1.7% overall.
        double amplifiedShare = counts.getOrDefault(-3, 0) / (double) usable;
        assertTrue(amplifiedShare > 0.010 && amplifiedShare < 0.025,
                "amplified share was " + amplifiedShare);
    }

    @Test
    void loweringTheCavesWeightLowersTheCavesShare() {
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.caves", 10);
        Map<Integer, Integer> counts = new HashMap<>();
        int usable = 0;
        for (int id = 0; id <= 5000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            ResolvedPlan plan = ResolvedPlanResolver.weighted(spec);
            if (plan.noodle() || plan.linePlane() || plan.voidPreset() || plan.flatPreset()) {
                // void/flat keep the spec's own base preset; they are not one of the three families
                // the weight table chooses between.
                continue;
            }
            usable++;
            counts.merge(plan.generatorType(), 1, Integer::sum);
        }
        double cavesShare = counts.getOrDefault(1, 0) / (double) usable;
        int total = 333 + 10 + 334 + 30 + 20;
        assertTrue(cavesShare > 0.0, "weight 10 must still produce some caves dimensions");
        assertTrue(cavesShare < 0.03,
                "caves weight 10/" + total + " must stay below 3%, was " + cavesShare);
        double surfaceShare = counts.getOrDefault(0, 0) / (double) usable;
        assertTrue(surfaceShare > 0.42 && surfaceShare < 0.50,
                "surface share " + surfaceShare);
    }

    @Test
    void weightedPlanIsDeterministicAndLegacyModeStaysIndependent() {
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.surface", 100);
        TuningSupport.override("plan.weight.caves", 800);
        TuningSupport.override("plan.weight.floating", 100);
        for (int id : new int[] {7, 4242, 123456789, 1776088461}) {
            DimensionSpec spec = DimensionSpec.from(id);
            ResolvedPlan first = ResolvedPlanResolver.weighted(spec);
            ResolvedPlan second = ResolvedPlanResolver.weighted(spec);
            assertEquals(first, second, "weighted resolution must be a pure function of the id");
            assertNotNull(first);
            assertTrue(first.generatorType() >= 0 && first.generatorType() <= 2);
            // The weighted resolver still shares the data coins (single biome) with the plan layer.
            assertEquals(RandomWorldPlan.singleBiome(spec), first.singleBiome(), "id " + id);
            assertEquals(ResolvedPlan.VERSION, first.planVersion());
        }
        assertEquals(ResolvedPlanResolver.PlanSource.WEIGHTED,
                ResolvedPlanResolver.resolveCurrent(DimensionSpec.from(4242)).source());
    }

    @Test
    void weightedModeFallsBackWhenEveryWeightIsZero() {
        TuningSupport.override("plan.mode", "weighted");
        for (String key : new String[] {"plan.weight.surface", "plan.weight.caves",
                "plan.weight.floating", "plan.weight.void", "plan.weight.flat"}) {
            TuningSupport.override(key, 0);
        }
        DimensionSpec spec = DimensionSpec.from(4242);
        ResolvedPlan plan = ResolvedPlanResolver.weighted(spec);
        assertEquals(spec.generatorType(), plan.generatorType(),
                "an all-zero weight table must fall back to the spec's own type");
        assertTrue(!plan.voidPreset() && !plan.flatPreset());
    }

    @Test
    void amplifiedOnlyHappensOnSurfaceAndUsesItsOwnShare() {
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.surface", 1000);
        TuningSupport.override("plan.weight.caves", 0);
        TuningSupport.override("plan.weight.floating", 0);
        TuningSupport.override("plan.weight.void", 0);
        TuningSupport.override("plan.weight.flat", 0);
        TuningSupport.override("plan.weight.amplified", 500);
        int amplified = 0;
        for (int id = 0; id <= 1000; id++) {
            ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
            if (plan.noodle() || plan.linePlane()) {
                continue;
            }
            assertEquals(0, plan.generatorType(), "only surface ids here, id " + id);
            if (plan.amplified()) {
                amplified++;
                assertEquals("amplified", plan.styleName());
            }
        }
        double share = amplified / 1000.0D;
        assertTrue(share > 0.42 && share < 0.58, "amplified share must be ~0.5, was " + share);
    }

    // ---------------------------------------------------------------------------------------
    // M39b: seven-way draw (noodle / line-plane weights in the same normalised table)
    // ---------------------------------------------------------------------------------------

    @Test
    void weightedKindDrawIsOffByDefault() {
        assertEquals(-1, PlanTuning.weightNoodle());
        assertEquals(-1, PlanTuning.weightLinePlane());
        assertTrue(!PlanTuning.weightedKindDraw(), "the predicate path must stay the default");
    }

    @Test
    void theRequestedWeightRatioProducesExactShares() {
        // surface(+amplified) = caves = floating = 2*noodle = 3*void = 3*linePlane
        // => weights surface:caves:floating:noodle:void:linePlane = 6:6:6:3:2:2 (flat = 0),
        // i.e. 24% / 24% / 24% / 12% / 8% / 8% of the usable ids.
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.surface", 6);
        TuningSupport.override("plan.weight.caves", 6);
        TuningSupport.override("plan.weight.floating", 6);
        TuningSupport.override("plan.weight.void", 2);
        TuningSupport.override("plan.weight.flat", 0);
        TuningSupport.override("plan.weight.noodle", 3);
        TuningSupport.override("plan.weight.linePlane", 2);
        int surface = 0;
        int caves = 0;
        int floating = 0;
        int voidIds = 0;
        int flat = 0;
        int noodle = 0;
        int linePlane = 0;
        int amplified = 0;
        int total = 0;
        for (int id = 0; id <= 20000; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
            total++;
            if (plan.noodle()) {
                noodle++;
                assertTrue(!plan.linePlane() && !plan.voidPreset() && !plan.flatPreset()
                        && !plan.amplified(), "noodle must be a single kind, id " + id);
                continue;
            }
            if (plan.linePlane()) {
                linePlane++;
                assertTrue(!plan.voidPreset() && !plan.flatPreset() && !plan.amplified(),
                        "line/plane must be a single kind, id " + id);
                continue;
            }
            if (plan.voidPreset()) {
                voidIds++;
                continue;
            }
            if (plan.flatPreset()) {
                flat++;
                continue;
            }
            if (plan.amplified()) {
                amplified++;
            }
            switch (plan.generatorType()) {
                case DimensionSpec.GENERATOR_SURFACE -> surface++;
                case DimensionSpec.GENERATOR_CAVES -> caves++;
                case DimensionSpec.GENERATOR_FLOATING -> floating++;
                default -> { }
            }
        }
        assertTrue(total > 17000, "usable ids: " + total);
        double pSurface = surface / (double) total;
        double pCaves = caves / (double) total;
        double pFloating = floating / (double) total;
        double pNoodle = noodle / (double) total;
        double pVoid = voidIds / (double) total;
        double pLinePlane = linePlane / (double) total;
        assertEquals(0, flat, "flat weight is 0 in this configuration");
        for (double share : new double[] {pSurface, pCaves, pFloating}) {
            assertTrue(share > 0.215 && share < 0.265,
                    "surface/caves/floating must be ~24%, was " + share);
        }
        assertTrue(pNoodle > 0.10 && pNoodle < 0.14, "noodle must be ~12%, was " + pNoodle);
        assertTrue(pVoid > 0.06 && pVoid < 0.10, "void must be ~8%, was " + pVoid);
        assertTrue(pLinePlane > 0.06 && pLinePlane < 0.10,
                "line/plane must be ~8%, was " + pLinePlane);
        // The ratio itself: surface = 2*noodle = 3*void = 3*linePlane (within sample noise).
        assertEquals(2.0, pSurface / pNoodle, 0.25, "surface / noodle");
        assertEquals(3.0, pSurface / pVoid, 0.5, "surface / void");
        assertEquals(3.0, pSurface / pLinePlane, 0.5, "surface / lineplane");
        double pAmplified = amplified / (double) total;
        assertTrue(pAmplified > 0.005 && pAmplified < 0.02,
                "amplified is a 5% coin inside the surface family (~1.2% overall), was " + pAmplified);
    }

    @Test
    void aFlatWeightCanBeRestored() {
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.surface", 1);
        TuningSupport.override("plan.weight.caves", 1);
        TuningSupport.override("plan.weight.floating", 1);
        TuningSupport.override("plan.weight.void", 1);
        TuningSupport.override("plan.weight.flat", 1);
        TuningSupport.override("plan.weight.noodle", 1);
        TuningSupport.override("plan.weight.linePlane", 1);
        int flat = 0;
        int total = 0;
        for (int id = 0; id <= 3000; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            total++;
            if (ResolvedPlanResolver.weighted(DimensionSpec.from(id)).flatPreset()) {
                flat++;
            }
        }
        double share = flat / (double) total;
        assertTrue(share > 0.10 && share < 0.23, "one of seven kinds must be flat, was " + share);
    }

    @Test
    void partialConfigurationKeepsThePredicatePath() {
        // Only one of the two new keys configured => the seven-way draw stays off and the pre-M39
        // id predicates remain in charge (documented behaviour).
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.noodle", 3);
        assertTrue(!PlanTuning.weightedKindDraw(), "both keys are required");
        int noodle = 0;
        int total = 0;
        for (int id = 0; id <= 3000; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            total++;
            if (ResolvedPlanResolver.weighted(DimensionSpec.from(id)).noodle()) {
                noodle++;
            }
        }
        double share = noodle / (double) total;
        assertTrue(share > 0.015 && share < 0.05,
                "predicate noodle must stay ~1/32, was " + share);
    }

    // ---------------------------------------------------------------------------------------
    // M40: the packed-void kind (default weight 0 = never)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the packed kind is off by default in both modes")
    void weightedPackedIsOffByDefault() {
        assertEquals(0, PlanTuning.weightPacked(), "plan.weight.packed default");
        assertEquals(0, PlanTuning.packedOneIn(), "plan.packed.oneIn default");
        int total = 0;
        for (int id = 0; id <= 3000; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            total++;
            ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
            assertTrue(!plan.packedVoid(), "default weighted draw must never be packed, id " + id);
            assertEquals("", plan.packedStructureId());
        }
        assertTrue(total > 2000);
    }

    @Test
    @DisplayName("explicit weight 0 (and clearOverrides) leaves every id -> kind mapping identical")
    void zeroPackedWeightKeepsEveryMapping() {
        TuningSupport.override("plan.weight.packed", 0);
        java.util.Map<Integer, ResolvedPlan> baseline = new java.util.HashMap<>();
        for (int id = 0; id <= 3000; id++) {
            baseline.put(id, ResolvedPlanResolver.weighted(DimensionSpec.from(id)));
        }
        TuningSupport.clearOverrides();
        for (int id = 0; id <= 3000; id++) {
            ResolvedPlan after = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
            assertEquals(baseline.get(id), after,
                    "a zero packed weight must not move one field of id " + id);
            assertTrue(!after.packedVoid(), "id " + id);
        }
    }

    @Test
    @DisplayName("a non-zero packed weight produces its exact share and a self-consistent plan")
    void packedWeightProducesTheRequestedShare() {
        TuningSupport.override("plan.mode", "weighted");
        TuningSupport.override("plan.weight.packed", 2);
        java.util.List<String> pool = PackedTuning.structurePool();
        int packed = 0;
        int total = 0;
        for (int id = 0; id <= 20000; id++) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            total++;
            ResolvedPlan plan = ResolvedPlanResolver.weighted(DimensionSpec.from(id));
            if (!plan.packedVoid()) {
                assertTrue(!plan.isPacked());
                continue;
            }
            packed++;
            assertTrue(plan.voidPreset(), "packed terrain is the void router, id " + id);
            assertTrue(!plan.flatPreset() && !plan.amplified(), "packed is a single kind, id " + id);
            assertTrue(!plan.noodle() && !plan.linePlane(), "packed clears the other kinds, id " + id);
            assertEquals("packed", plan.styleName(), "id " + id);
            assertTrue(pool.contains(plan.packedStructureId()),
                    "packed structure must come from the default pool, id " + id
                            + " -> " + plan.packedStructureId());
        }
        assertTrue(total > 17000, "usable ids: " + total);
        // 2 out of the normalised table (1050 + 2 = 1052).
        double share = packed / (double) total;
        assertTrue(share > 0.0015 && share < 0.0024,
                "packed share must be ~2/1052, was " + share);
        assertTrue(packed > 20, "expected tens of packed ids, got " + packed);
    }

    @Test
    @DisplayName("legacy plan.packed.oneIn only ADDS packed ids: the existing void mapping is untouched")
    void legacyPackedOneInOnlyAddsPackedIds() {
        TuningSupport.override("plan.packed.oneIn", 1000);
        java.util.List<String> pool = PackedTuning.structurePool();
        int packed = 0;
        int total = 0;
        for (int id = 0; id <= 20000; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            ResolvedPlan plan = ResolvedPlanResolver.legacy(spec);
            total++;
            if (plan.packedVoid()) {
                packed++;
                assertTrue(plan.voidPreset(), "a packed plan is air terrain, id " + id);
                assertTrue(!plan.flatPreset() && !plan.amplified(), "single kind, id " + id);
                assertTrue(!plan.noodle() && !plan.linePlane(), "packed clears the other kinds, id "
                        + id);
                assertEquals("packed", plan.styleName(), "id " + id);
                assertTrue(pool.contains(plan.packedStructureId()),
                        "id " + id + " -> " + plan.packedStructureId());
            } else {
                // The whole pre-M40 mapping must still hold for every non-packed id.
                assertEquals(RandomWorldPlan.voidDimension(spec), plan.voidPreset(),
                        "void mapping changed for id " + id);
                assertEquals(!RandomWorldPlan.voidDimension(spec)
                                && RandomWorldPlan.flatDimension(spec),
                        plan.flatPreset(), "flat mapping changed for id " + id);
                assertEquals(RandomWorldPlan.amplifiedFor(spec), plan.amplified(),
                        "amplified mapping changed for id " + id);
                assertEquals(RandomWorldPlan.presetName(spec), plan.presetName(),
                        "preset name changed for id " + id);
                assertEquals("", plan.packedStructureId(), "id " + id);
            }
        }
        // One-in-1000 over a non-special id space: a low, non-zero number of packed ids.
        assertTrue(packed > 8 && packed < 45, "oneIn=1000 packed count out of range: " + packed
                + "/" + total);
        // And the default (0) really produces none.
        TuningSupport.override("plan.packed.oneIn", 0);
        for (int id = 0; id <= 2000; id++) {
            assertTrue(!ResolvedPlanResolver.legacy(DimensionSpec.from(id)).packedVoid());
        }
    }
}
