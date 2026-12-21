package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.world.TestDimensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M42-G sample-dimension contract: the two properties the task cares about are
 * <b>(a) zero random-pool weight</b> and <b>(b) an explicit, test-keyed access path</b>.
 *
 * <p>This test runs on a plain JVM (no registry bootstrap): {@link SampleDimensions} is registry-free
 * and {@link ResolvedPlan} is the plan's registry-free record, so both can be inspected directly.
 */
class SampleDimensionsTest {

    @Test
    @DisplayName("the samples are test presets, never random dimension keys")
    void samplePresetsLiveInTheTestKeyNamespace() {
        assertEquals(Set.of(SampleDimensions.INVERTED, SampleDimensions.RAILS, SampleDimensions.MEGASTRUCTURE),
                SampleDimensions.presets());
        assertEquals("test_megastructure", SampleDimensions.testKeyPath("megastructure"));
        for (String preset : SampleDimensions.presets()) {
            String path = SampleDimensions.testKeyPath(preset);
            assertTrue(path.startsWith(SampleDimensions.TEST_KEY_PREFIX), path);
            assertFalse(path.startsWith(SampleDimensions.RANDOM_KEY_PREFIX), path);
        }
        assertEquals("test_inverted", SampleDimensions.testKeyPath(SampleDimensions.INVERTED));
        assertEquals("test_rails", SampleDimensions.testKeyPath(SampleDimensions.RAILS));
        assertTrue(SampleDimensions.isSamplePreset(SampleDimensions.INVERTED));
        assertTrue(SampleDimensions.isSamplePreset(SampleDimensions.RAILS));
        assertFalse(SampleDimensions.isSamplePreset("overworld"));
        assertFalse(SampleDimensions.isSamplePreset("dim_42"));
        assertThrows(IllegalArgumentException.class,
                () -> SampleDimensions.testKeyPath("overworld"));
    }

    @Test
    @DisplayName("the /infinity test catalog accepts the sample preset without a command change")
    void testDimensionCatalogContainsTheSample() {
        // TestDimensions validates /infinity test through this set and InfinityCommands builds its
        // tab-completion from TestDimensions.presets(), so no command edit is needed for the sample.
        assertTrue(TestDimensions.presets().containsAll(SampleDimensions.presets()));
        assertTrue(TestDimensions.PRESETS.contains(SampleDimensions.INVERTED));
        // The pre-existing comparison presets are all still present (the catalog edit is additive).
        for (String preset : new String[]{"overworld", "amplified", "single", "nether", "end", "sky",
                "void", "flat"}) {
            assertTrue(TestDimensions.PRESETS.contains(preset), preset);
        }
    }

    @Test
    @DisplayName("no ResolvedPlan (random dimension) can report a sample preset as its kind")
    void plansCannotReportSampleKinds() {
        // One plan of every existing kind family; styleName()/presetName() are the names a random
        // dimension can report. The sample names must not be reachable from any of them, which is the
        // "zero weight" property at the plan layer (the resolver was not touched at all).
        List<ResolvedPlan> kinds = List.of(
                plan(0, false, false, false, false, false, false, false, false, false),
                plan(0, false, false, false, true, false, false, false, false, false),
                plan(0, false, false, false, false, true, false, false, false, false),
                plan(0, false, false, false, false, false, true, false, false, false),
                plan(0, true, false, false, false, false, false, false, false, false),
                plan(0, false, true, false, false, false, false, false, false, false),
                plan(1, false, false, false, false, false, false, false, false, false),
                plan(2, false, false, false, false, false, false, false, false, true),
                plan(2, false, false, false, false, false, false, false, false, false),
                plan(0, false, false, true, false, false, false, false, false, false));
        Set<String> randomKinds = new LinkedHashSet<>();
        for (ResolvedPlan plan : kinds) {
            randomKinds.add(plan.styleName());
            randomKinds.add(plan.presetName());
        }
        for (String sample : SampleDimensions.presets()) {
            assertFalse(randomKinds.contains(sample),
                    "random dimension kind reported the sample name: " + sample);
            for (ResolvedPlan plan : kinds) {
                assertNotEquals(sample, plan.styleName());
                assertNotEquals(sample, plan.presetName());
            }
        }
        // Sanity: the list above really did produce the expected kind vocabulary.
        assertTrue(randomKinds.contains("overworld"), randomKinds.toString());
        assertTrue(randomKinds.contains("flat"), randomKinds.toString());
        assertTrue(randomKinds.contains(NoodleDimensions.PRESET_NAME), randomKinds.toString());
        assertTrue(randomKinds.contains(LinePlaneDimensions.PRESET_NAME), randomKinds.toString());
    }

    /** A compact representative plan; {@code packed} is only representable through the 25-arg form. */
    private static ResolvedPlan plan(int generatorType, boolean noodle, boolean linePlane,
                                     boolean packed, boolean voidPreset, boolean flatPreset,
                                     boolean amplified, boolean lush, boolean singleBiome,
                                     boolean skyIslands) {
        if (packed) {
            return new ResolvedPlan(1, generatorType, false, false, true, false, false, false, false,
                    false, false, 192, -64, 384, 384, -1, false, 1024, 32, true, true,
                    List.of(), List.of(), false, true, "trial_chambers");
        }
        return new ResolvedPlan(ResolvedPlan.VERSION, generatorType, noodle, linePlane, voidPreset,
                flatPreset, amplified, lush, singleBiome, skyIslands, true, 256, -64, 384, 384, -1,
                false, 1024, 32, true, true, List.of(), List.of());
    }
}
