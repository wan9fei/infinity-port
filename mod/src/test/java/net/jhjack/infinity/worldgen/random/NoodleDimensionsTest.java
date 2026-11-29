package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M28 noodle kind's id predicate, determinism and shape contract.
 *
 * <p>Everything here is pure JVM code: {@link NoodleDimensions} deliberately imports no Minecraft
 * type (only {@link DimensionSpec} and the id table), so this class runs without a bootstrap and
 * without a server. The density graph itself ({@link NoodleNoise}) needs the live worldgen
 * registries and is exercised by the dedicated-server acceptance run instead.
 */
class NoodleDimensionsTest {

    /**
     * Ids that already exist in the documentation, the golden vectors, the development world or the
     * acceptance reports. None of them may change kind: renaming/reshaping an id somebody already
     * wrote down or visited is exactly what the noodle kind must not do.
     */
    private static final int[] DOCUMENTED_IDS = {
            0, 1, 2, 7, 10, 15, 16, 17, 22, 25, 42, 59, 73, 74, 76, 82, 90, 96,
            507, 4242, 13579, 24680, 1234567, 123456789, 1603202742,
            700001, 700002, 700003, 700004, 700005, 700006, 700007, 700008, 700009,
            800001, 800002, 800003, 800004, 800005, 800006, 800007, 800008, 800009,
    };

    @Test
    @DisplayName("the first noodle ids in 0..300 are the documented 89, 123, 169, 174, 194, 253, 266, 278, 287")
    void firstNoodleIdsInTheTestRange() {
        assertEquals(List.of(89, 123, 169, 174, 194, 253, 266, 278, 287),
                NoodleDimensions.ids(0, 301),
                "the documented first ids must stay stable; the salt and predicate are part of the "
                        + "public contract once a report lists them");
        // 0..300 contains exactly these nine; the predicate keeps biting outside it.
        assertEquals(32, NoodleDimensions.ONE_IN, "1 in 32 = ~3.1 %");
        assertEquals(9, NoodleDimensions.ids(0, 301).size());
        assertFalse(NoodleDimensions.ids(0, 0).iterator().hasNext(), "empty range");
    }

    @Test
    @DisplayName("the predicate is deterministic, id-only and close to 1/32")
    void predicateIsDeterministicAndRare() {
        int hits = 0;
        for (int id = 0; id < 20_000; id++) {
            boolean first = NoodleDimensions.isNoodle(id);
            boolean second = NoodleDimensions.isNoodle(id);
            assertEquals(first, second, "id " + id + " must vote the same twice");
            // The spec overload must agree with the raw id overload: the decision is not a
            // coincidental read of some spec field.
            assertEquals(first, NoodleDimensions.isNoodle(DimensionSpec.from(id)), "id " + id);
            if (first) {
                hits++;
            }
        }
        assertTrue(hits > 500 && hits < 780, "20,000 ids should contain ~625 noodle ids, was " + hits);
        assertEquals(NoodleDimensions.isNoodle(-1), NoodleDimensions.isNoodle(-1));
    }

    @Test
    @DisplayName("the noodle vote never consumes or changes the DimensionSpec RNG replay")
    void predicateDoesNotTouchTheSpecRng() {
        // These are the pre-noodle golden values of the first noodle id (captured from the untouched
        // DimensionSpec#from before M28): if the feature added an RNG call, they would differ.
        DimensionSpec spec = DimensionSpec.from(89);
        assertEquals(1, spec.zoomer());
        assertFalse(spec.skyLight());
        assertEquals(-409881580, spec.genSeed());
        assertEquals(-392329677, spec.generatorSeed());
        assertEquals(DimensionSpec.GENERATOR_SURFACE, spec.generatorType());
        assertEquals(12, spec.biomeCount());
        assertEquals(1, spec.extraBiomes());
        // Calling the predicate does not mutate the (immutable) spec, and a rebuilt spec is identical.
        assertTrue(NoodleDimensions.isNoodle(spec));
        assertEquals(spec, DimensionSpec.from(89));
        assertEquals(NoodleDimensions.isNoodle(89), NoodleDimensions.isNoodle(DimensionSpec.from(89)));
    }

    @Test
    @DisplayName("no documented id and no hard-coded G-series id becomes a noodle")
    void documentedAndSpecialIdsKeepTheirKind() {
        for (int id : DOCUMENTED_IDS) {
            assertFalse(NoodleDimensions.isNoodle(id), "documented id " + id + " must not change kind");
        }
        for (int id : SpecialDimensionIds.all()) {
            assertFalse(NoodleDimensions.isNoodle(id), "G-series id " + id + " must never be a noodle");
        }
        // The special-id exclusion is real, not vacuous: the raw hash predicate alone does hit at
        // least one of the 43 ids (G32, 1141490659), which is why isNoodle(int) checks the table.
        assertFalse(NoodleDimensions.isNoodle(1141490659),
                "G32 (1141490659) is special: the predicate must exclude it");
    }

    @Test
    @DisplayName("a noodle FLOATING id keeps the overworld shape (-64/384/384), a normal one keeps 0..255")
    void noodleKeepsTheOverworldShape() {
        assertEquals(-64, NoodleDimensions.MIN_Y);
        assertEquals(384, NoodleDimensions.HEIGHT);
        assertEquals(320, NoodleDimensions.MAX_Y);
        assertEquals(384, NoodleDimensions.LOGICAL_HEIGHT);
        assertEquals(-55, NoodleDimensions.SEA_LEVEL);
        assertEquals(320.0f, NoodleDimensions.SURFACE_UPPER_BOUND);

        // The first floating noodle id (ids 306, 323, 492 are the first three FLOATING ones; 306 is
        // below the 20,000-id distribution check range of the other tests, so hardcoding it is safe).
        DimensionSpec floatingNoodle = DimensionSpec.from(306);
        assertEquals(DimensionSpec.GENERATOR_FLOATING, floatingNoodle.generatorType(),
                "306 is the first FLOATING noodle id (see the report's id table)");
        assertTrue(NoodleDimensions.isNoodle(floatingNoodle));
        assertTrue(NoodleDimensions.overworldShape(floatingNoodle),
                "a noodle FLOATING dimension must use the overworld shape, not 0..255");

        // A floating id that is *not* a noodle still uses the End shape.
        for (int id = 0; id < 400; id++) {
            DimensionSpec candidate = DimensionSpec.from(id);
            if (candidate.generatorType() == DimensionSpec.GENERATOR_FLOATING
                    && !NoodleDimensions.isNoodle(candidate)) {
                assertFalse(NoodleDimensions.overworldShape(candidate), "non-noodle floating id " + id);
                return;
            }
        }
        throw new AssertionError("no non-noodle FLOATING id below 400; test premise broken");
    }
}
