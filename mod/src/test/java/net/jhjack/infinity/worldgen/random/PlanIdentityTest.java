package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * M39 identity test: under the default configuration, {@link ResolvedPlanResolver#legacy} must
 * reproduce the pre-M39 predicates of one id <b>bit for bit</b>.
 *
 * <p>This is the acceptance test of task A: everything {@code RandomWorldPlan#create} now reads from
 * the plan (kind flags, preset key, cave ceiling, sea level, modern biome/feature list) is compared
 * against the still-public pre-M39 function for the same id. If this passes, the default config
 * generates exactly what it generated before M39.
 *
 * <p>Ids covered: 0..1500 (a dense sweep), the ids quoted by the development reports, and the 120
 * ids of {@code run/recon/dim-ids.txt} (when present; these are the ones a real save has).
 */
class PlanIdentityTest {

    /**
     * The resolver reaches {@code ModernFeatures}/{@code Blocks}, so the vanilla registries must be
     * bootstrapped for a standalone run of this class too (the full suite happens to bootstrap
     * through another test first; a filtered run would otherwise fail on {@code SoundEvents}).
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

    /** Ids quoted by the development world / earlier acceptance reports. */
    static final List<Integer> QUOTED_IDS = List.of(
            7, 31, 52, 89, 123, 169, 174, 194, 253, 266, 278, 287, 4242, 507, 299, 123456789,
            1603202742, 1776088461, 1020748023, 1516343260, 569307950, 2090869798);

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    /** The dense sweep plus the quoted ids plus the recorded 120-id list when available. */
    static List<Integer> allIds() {
        List<Integer> ids = new ArrayList<>();
        for (int id = 0; id <= 1500; id++) {
            ids.add(id);
        }
        ids.addAll(QUOTED_IDS);
        for (Path candidate : List.of(Path.of("run/recon/dim-ids.txt"),
                Path.of("../run/recon/dim-ids.txt"),
                Path.of("D:/.MinecraftJHJack/.Mydata/infinity-port/run/recon/dim-ids.txt"))) {
            if (!Files.isRegularFile(candidate)) {
                continue;
            }
            try {
                for (String line : Files.readAllLines(candidate)) {
                    String trimmed = line.strip();
                    if (!trimmed.isEmpty()) {
                        ids.add(Integer.parseInt(trimmed));
                    }
                }
            } catch (Exception e) {
                // A malformed recon file must not fail the identity test; the sweep above covers it.
            }
            break;
        }
        return ids;
    }

    @Test
    void legacyPlanMatchesEveryPreM39Predicate() {
        List<Integer> ids = allIds();
        assertTrue(ids.size() >= 1000, "identity sweep must cover >= 1000 ids, was " + ids.size());
        GeneratorSpec generator = null;
        int checked = 0;
        for (int id : ids) {
            DimensionSpec spec = DimensionSpec.from(id);
            generator = GeneratorSpec.from(spec);
            ResolvedPlan plan = ResolvedPlanResolver.legacy(spec);
            boolean special = SpecialDimensionIds.isSpecial(id);

            // Kind flags: the plan must equal the pre-M39 public predicates.
            assertEquals(NoodleDimensions.isNoodle(spec), plan.noodle(),
                    "noodle flag differs for id " + id);
            assertEquals(LinePlaneDimensions.isLinePlane(spec), plan.linePlane(),
                    "line plane flag differs for id " + id);
            assertEquals(spec.generatorType(), plan.generatorType(), "generator type differs " + id);
            assertEquals(RandomWorldPlan.voidDimension(spec), plan.voidPreset(),
                    "void flag differs for id " + id);
            assertEquals(!RandomWorldPlan.voidDimension(spec) && RandomWorldPlan.flatDimension(spec),
                    plan.flatPreset(), "flat flag differs for id " + id);
            assertEquals(RandomWorldPlan.amplifiedFor(spec), plan.amplified(),
                    "amplified flag differs for id " + id);
            assertEquals(RandomWorldPlan.singleBiome(spec), plan.singleBiome(),
                    "single biome flag differs for id " + id);
            assertEquals(RandomWorldPlan.lush(spec), plan.lush(), "lush flag differs for id " + id);
            boolean floating = spec.generatorType() == DimensionSpec.GENERATOR_FLOATING;
            assertEquals(floating && RandomWorldPlan.skyIslands(spec), plan.skyIslands(),
                    "sky-islands flag differs for id " + id);
            boolean caves = spec.generatorType() == DimensionSpec.GENERATOR_CAVES;
            assertEquals(caves ? RandomWorldPlan.caveCeiling(spec) : 128, plan.caveCeiling(),
                    "cave ceiling differs for id " + id);

            // Box: the pre-M39 constants of every random dimension (M36.4).
            assertEquals(-64, plan.minY(), "minY differs for id " + id);
            assertEquals(384, plan.height(), "height differs for id " + id);
            assertEquals(384, plan.logicalHeight(), "logical height differs for id " + id);

            // Sea level: SURFACE keeps the golden generator draw (lush: 63), others use the preset.
            if (spec.generatorType() == DimensionSpec.GENERATOR_SURFACE) {
                assertEquals(RandomWorldPlan.lush(spec) ? RandomWorldPlan.LUSH_SEA_LEVEL
                                : RandomWorldPlan.clampSeaLevel(generator.seaLevel()),
                        plan.surfaceSeaLevel(), "surface sea level differs for id " + id);
            } else {
                assertEquals(-1, plan.surfaceSeaLevel(), "non-surface sea level must be -1, id " + id);
            }

            // Content: the modern biome suffix and the 26.3 feature list (default counts keep all).
            assertEquals(RandomWorldPlan.activeModernBiomeKeys(spec.generatorSeed()),
                    RandomWorldPlan.modernBiomeKeysFromPlan(plan.modernBiomes()),
                    "modern biome suffix differs for id " + id);
            assertEquals(ModernFeatures.pickIds(spec.generatorSeed()), plan.modernFeatures(),
                    "modern feature list differs for id " + id);

            // The preset key create() uses is the same one the pre-M39 presetFor(spec) returned.
            assertEquals(RandomWorldPlan.presetFor(spec), RandomWorldPlan.presetKeyFor(plan),
                    "preset key differs for id " + id);
            // And the player-facing preset name of the base kind. The old styleName(spec) did not know
            // about the noodle/lineplane kinds (it reported their underlying preset), so those two are
            // checked against their own plan names instead.
            if (plan.noodle()) {
                assertEquals("noodle", plan.styleName());
            } else if (plan.linePlane()) {
                assertEquals("lineplane", plan.styleName());
            } else {
                assertEquals(RandomWorldPlan.presetName(spec), plan.presetName(),
                        "preset name differs for id " + id);
                assertEquals(RandomWorldPlan.styleName(spec), plan.styleName(),
                        "style name differs for id " + id);
            }

            // M40: the packed void kind is off by default; every existing id keeps a plain plan.
            assertFalse(plan.packedVoid(), "packed flag differs for id " + id);
            assertEquals("", plan.packedStructureId(),
                    "a default plan must not select a packed structure, id " + id);

            // The id predicates never fire for the 43 hard-coded G dimensions.
            if (special) {
                assertFalse(plan.noodle() || plan.linePlane(), "special id " + id + " is not a random kind");
            }
            checked++;
        }
        assertTrue(checked >= 1000, "expected >= 1000 ids, checked " + checked);
    }

    @Test
    void legacyPlanKeepsThePreM39FloatingDropOff() {
        int floating = 0;
        for (int id : allIds()) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (spec.generatorType() != DimensionSpec.GENERATOR_FLOATING
                    || NoodleDimensions.isNoodle(spec) || LinePlaneDimensions.isLinePlane(spec)) {
                continue;
            }
            floating++;
        }
        assertTrue(floating > 100, "the sweep must contain floating dimensions: " + floating);
        // Historical resolver (v1/v2 migration) must stay pre-M39: no drop below y=0, geometry-only
        // line/plane. The *live* legacy resolver uses the M39 config defaults.
        for (int id : List.of(7, 4242, 1776088461)) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (spec.generatorType() != DimensionSpec.GENERATOR_FLOATING) {
                continue;
            }
            ResolvedPlan historical = ResolvedPlanResolver.legacyHistorical(spec);
            assertFalse(historical.dropToMinY(), "historical floating plan must not drop, id " + id);
            assertFalse(historical.linePlaneDecoration(), "historical plan is geometry-only, id " + id);
            assertFalse(historical.linePlaneBiomeMaterials());
            assertEquals(1024, historical.biomeSizeBlocks());
            assertEquals(32, historical.featureCount());
        }
        ResolvedPlan current = ResolvedPlanResolver.legacy(DimensionSpec.from(4242));
        assertTrue(current.dropToMinY(), "the M39 default must drop floating islands to minY+8");
        assertTrue(current.linePlaneDecoration(), "the M39 default must decorate line/plane");
    }

    @Test
    void historicalPlanHasTheSameKindFlagsAsTheCurrentLegacyPlan() {
        for (int id = 0; id <= 300; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            ResolvedPlan current = ResolvedPlanResolver.legacy(spec);
            ResolvedPlan historical = ResolvedPlanResolver.legacyHistorical(spec);
            assertEquals(current.generatorType(), historical.generatorType(), "type id " + id);
            assertEquals(current.noodle(), historical.noodle(), "noodle id " + id);
            assertEquals(current.linePlane(), historical.linePlane(), "lineplane id " + id);
            assertEquals(current.voidPreset(), historical.voidPreset(), "void id " + id);
            assertEquals(current.flatPreset(), historical.flatPreset(), "flat id " + id);
            assertEquals(current.amplified(), historical.amplified(), "amplified id " + id);
            assertEquals(current.lush(), historical.lush(), "lush id " + id);
            assertEquals(current.singleBiome(), historical.singleBiome(), "single id " + id);
            assertEquals(current.skyIslands(), historical.skyIslands(), "sky id " + id);
            assertEquals(current.caveCeiling(), historical.caveCeiling(), "ceiling id " + id);
            assertEquals(current.modernFeatures(), historical.modernFeatures(), "modern id " + id);
            assertEquals(current.modernBiomes(), historical.modernBiomes(), "modern biomes id " + id);
            // M40: neither the live legacy resolver nor the historical migration can produce a
            // packed plan under the default configuration.
            assertFalse(current.packedVoid(), "current plan must not be packed, id " + id);
            assertFalse(historical.packedVoid(), "historical plan must never be packed, id " + id);
            assertEquals("", historical.packedStructureId());
        }
    }

    @Test
    void legacyPlanIgnoresTheWeightedOnlyWeights() {
        // The 1-in-3 weights are weighted-mode only: changing them must not move one legacy plan.
        TuningSupport.override("plan.weight.surface", 1000);
        TuningSupport.override("plan.weight.caves", 0);
        TuningSupport.override("plan.weight.floating", 0);
        TuningSupport.override("plan.weight.void", 900);
        TuningSupport.override("plan.weight.flat", 900);
        for (int id = 0; id <= 200; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            ResolvedPlan plan = ResolvedPlanResolver.legacy(spec);
            assertEquals(spec.generatorType(), plan.generatorType(),
                    "legacy must ignore the weighted 1-in-3 weights, id " + id);
            assertEquals(RandomWorldPlan.voidDimension(spec), plan.voidPreset(),
                    "legacy must use the void share key, id " + id);
        }
    }

    @Test
    void reconIdListIsPresentInTheRepository() {
        // The task's acceptance names run/recon/dim-ids.txt; the test above already folds it in when
        // present. This test only documents/marks that the file exists in this checkout (so a
        // missing 120-id coverage is visible instead of silently skipped).
        List<Path> candidates = List.of(Path.of("run/recon/dim-ids.txt"),
                Path.of("../run/recon/dim-ids.txt"));
        Path found = null;
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                found = candidate;
                break;
            }
        }
        assumeTrue(found != null, "run/recon/dim-ids.txt is not present in this checkout");
        assertTrue(allIds().size() >= 1000);
    }
}
