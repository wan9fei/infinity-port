package net.jhjack.infinity.worldgen.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M40 packed-void maths: structure selection, vertical stacking, piece budget, placement invariant,
 * pool parsing and the fail-closed dimension gate.
 *
 * <p>Deliberately a <b>pure JVM</b> test (no {@code Bootstrap.bootStrap()}): {@link PackedMath} is
 * Minecraft-free and {@link PackedTuning} only reads the generic tuning layer, so this class pins the
 * whole non-engine part of the mechanism without a game registry.
 */
class PackedMathTest {

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
    }

    @Test
    @DisplayName("structureFor is deterministic, stays in the pool and spreads the shipped defaults evenly")
    void structureForIsDeterministicAndStaysInThePool() {
        List<String> expectedPool = List.of(
                "trial_chambers", "mineshaft", "stronghold",
                "fortress", "bastion_remnant", "ancient_city",
                "end_city", "mansion", "monument");
        List<String> pool = PackedTuning.structurePool();
        assertEquals(expectedPool, pool, "the shipped default pool");
        Map<String, Integer> counts = new HashMap<>();
        int checked = 0;
        for (int id = 0; id <= 20000; id++) {
            String first = PackedMath.structureFor(id, pool);
            String second = PackedMath.structureFor(id, pool);
            assertEquals(first, second, "structure choice must be a pure function of the id, id " + id);
            assertTrue(pool.contains(first), "id " + id + " selected " + first);
            counts.merge(first, 1, Integer::sum);
            checked++;
        }
        assertEquals("", PackedMath.structureFor(7, List.of("")), "a blank pool entry is not an id"); 
        assertEquals("", PackedMath.structureFor(7, List.of()), "empty pool selects nothing");
        double expectedShare = 1.0D / pool.size();
        for (String id : pool) {
            double share = counts.getOrDefault(id, 0) / (double) checked;
            assertTrue(share > expectedShare - 0.02D && share < expectedShare + 0.02D,
                    id + " share must stay near " + expectedShare + ", was " + share);
        }
    }

    @Test
    @DisplayName("structure choice ignores an empty/blank pool instead of throwing")
    void structureForToleratesDegeneratePools() {
        assertTrue(PackedMath.structureIndex(7, 0) < 0, "no index for an empty pool");
        assertEquals("", PackedMath.structureFor(7, null));
        assertEquals("", PackedMath.structureFor(7, List.of()));
        // A single-entry pool is a valid "always trial_chambers" configuration.
        assertEquals("trial_chambers", PackedMath.structureFor(123456789, List.of("trial_chambers")));
    }

    @Test
    @DisplayName("resolveCopies: auto from the usable window, explicit override, clamps, hard cap")
    void resolveCopiesClampsAndRespectsBudget() {
        // Default estimate: span 40, usable 368 (384 - 2*8), overlap 8 -> 12.
        assertEquals(12, PackedMath.resolveCopies(40, 368, 8, 0, 16));
        // The shipped cap (16) is higher than the auto count, so the full column is covered.
        assertEquals(12, PackedMath.resolveCopies(40, 368, 8, 0,
                PackedTuning.DEFAULT_MAX_COPIES));
        // Explicit copies are clamped by the cap.
        assertEquals(3, PackedMath.resolveCopies(40, 368, 8, 3, 10));
        assertEquals(10, PackedMath.resolveCopies(40, 368, 8, 30, 10));
        // Degenerate windows keep exactly one copy ("do not generate nothing").
        assertEquals(1, PackedMath.resolveCopies(40, 40, 8, 0, 10));
        assertEquals(1, PackedMath.resolveCopies(40, 10, 8, 0, 10));
        assertEquals(1, PackedMath.resolveCopies(0, 368, 8, 0, 10));
        assertEquals(1, PackedMath.resolveCopies(-5, 368, 8, 0, 10));
        // The cap itself is repaired.
        assertEquals(1, PackedMath.resolveCopies(40, 368, 8, 0, 1));
        assertEquals(1, PackedMath.resolveCopies(40, 368, 8, 0, 0));
        // A 4-block span with the default margin would fit ~90 copies, but the cap keeps it sane.
        assertEquals(10, PackedMath.resolveCopies(4, 368, 8, 0, 10),
                "overlap >= span collapses the stride but the copy cap still applies");
    }

    @Test
    @DisplayName("applyPieceBudget never lets copies*piecesPerCopy exceed maxPieces")
    void applyPieceBudgetNeverOvershoots() {
        assertEquals(10, PackedMath.applyPieceBudget(12, 100, 1024));
        assertEquals(3, PackedMath.applyPieceBudget(12, 300, 1024));
        assertEquals(1, PackedMath.applyPieceBudget(12, 2000, 1024));
        assertEquals(1, PackedMath.applyPieceBudget(12, 3000, 1024),
                "a single copy is always kept even when it alone is above the budget");
        assertEquals(0, PackedMath.applyPieceBudget(0, 100, 1024), "zero copies generates nothing");
        assertEquals(0, PackedMath.applyPieceBudget(-3, 100, 1024));
        assertEquals(8, PackedMath.applyPieceBudget(8, 128, 1024));
        assertEquals(8, PackedMath.applyPieceBudget(8, 100, 1024));
    }

    @Test
    @DisplayName("stride is span-overlap but at least one block")
    void strideIsSpanMinusOverlapAndAtLeastOne() {
        assertEquals(32, PackedMath.stride(40, 8));
        assertEquals(1, PackedMath.stride(10, 20));
        assertEquals(1, PackedMath.stride(1, 0));
        assertEquals(40, PackedMath.stride(40, 0));
        assertEquals(40, PackedMath.stride(40, -5), "a negative overlap is ignored");
        assertEquals(1, PackedMath.stride(0, 0));
    }

    @Test
    @DisplayName("coverageStride keeps the overlap when it fits and stretches the stack when it does not")
    void coverageStrideStretchesInsteadOfLeavingHoles() {
        // The base stride already reaches the window: keep it (the usual overlapping stack).
        assertEquals(32, PackedMath.coverageStride(40, 368, 8, 12));
        assertEquals(32, PackedMath.coverageStride(40, 368, 8, 1), "one copy keeps the base stride");
        // The piece budget cut the copies to 4: 3*32+40 is far from 368, so the stack is stretched.
        assertEquals(110, PackedMath.coverageStride(40, 368, 8, 4));
        // A small copy that would need many copies to overlap is stretched instead of leaving holes.
        assertEquals(40, PackedMath.coverageStride(10, 368, 8, 10));
        // Degenerate inputs keep the base stride (the caller rejects a non-positive window anyway).
        assertEquals(1, PackedMath.coverageStride(0, 368, 8, 5));
        assertEquals(32, PackedMath.coverageStride(40, 0, 8, 5),
                "a zero-height window keeps the overlap stride");
        // Stretching is exact: the last copy's top reaches (and never wildly exceeds) the window.
        int span = 40;
        int usable = 368;
        int copies = 4;
        int stretched = PackedMath.coverageStride(span, usable, 8, copies);
        int lastTopOffset = (copies - 1) * stretched + span - 1;
        assertTrue(lastTopOffset >= usable - span, "the stack must reach the window top");
        assertTrue(lastTopOffset <= usable + copies,
                "the stretch may overshoot by less than the copy count: " + lastTopOffset);
    }

    @Test
    @DisplayName("copy bottoms are monotonic and the last copy stays inside the height window")
    void copyBottomsAreMonotonicAndInsideTheWorld() {
        int bottom = -56;   // minY -64 + margin 8
        int top = 312;      // maxY 320 - margin 8
        int span = 40;
        int stride = PackedMath.stride(span, 8);
        int usable = top - bottom;
        int copies = PackedMath.resolveCopies(span, usable, 8, 0, 10);
        assertEquals(10, copies);
        int previous = Integer.MIN_VALUE;
        for (int k = 0; k < copies; k++) {
            int copyBottom = PackedMath.copyBottom(bottom, stride, k);
            int copyTop = PackedMath.copyTop(bottom, stride, span, k);
            assertTrue(copyBottom > previous, "bottom of copy " + k + " must be monotonic");
            assertEquals(copyBottom + span - 1, copyTop, "top of copy " + k);
            assertTrue(copyBottom >= bottom, "copy " + k + " starts inside the window");
            assertTrue(copyTop <= top, "copy " + k + " ends inside the window, top=" + copyTop);
            previous = copyBottom;
        }
        // Consecutive copies overlap by exactly the configured amount (the shared layers are
        // [copyBottom(k+1) .. copyTop(k)], both inclusive).
        assertEquals(8,
                PackedMath.copyTop(bottom, stride, span, 0)
                        - PackedMath.copyBottom(bottom, stride, 1) + 1,
                "consecutive copies share `overlap` layers");
    }

    @Test
    @DisplayName("clampSeparation repairs the RandomSpreadStructurePlacement invariant")
    void clampSeparationRepairsThePlacementInvariant() {
        assertEquals(3, PackedMath.clampSeparation(4, 7));
        assertEquals(3, PackedMath.clampSeparation(4, 4));
        assertEquals(0, PackedMath.clampSeparation(4, -1));
        assertEquals(2, PackedMath.clampSeparation(4, 2));
        assertEquals(0, PackedMath.clampSeparation(1, 0));
        assertEquals(0, PackedMath.clampSeparation(0, 5), "spacing is repaired to 1 first");
    }

    @Test
    @DisplayName("parsePool trims and drops blank entries")
    void parsePoolTrimsAndDropsBlanks() {
        assertEquals(List.of("trial_chambers", "mineshaft"),
                PackedMath.parsePool(" trial_chambers, ,mineshaft,"));
        assertEquals(List.of(), PackedMath.parsePool(""));
        assertEquals(List.of(), PackedMath.parsePool("   "));
        assertEquals(List.of(), PackedMath.parsePool(null));
        assertEquals(List.of("infinity:ship"), PackedMath.parsePool(" infinity:ship "),
                "a namespaced id stays one entry");
    }

    @Test
    @DisplayName("isPackedTarget is the fail-closed gate")
    void isPackedTargetIsTheFailClosedGate() {
        assertFalse(PackedMath.isPackedTarget(PackedMath.NO_DIMENSION, PackedMath.NO_DIMENSION));
        assertFalse(PackedMath.isPackedTarget(PackedMath.NO_DIMENSION, 7));
        assertFalse(PackedMath.isPackedTarget(7, PackedMath.NO_DIMENSION));
        assertTrue(PackedMath.isPackedTarget(7, 7));
        assertFalse(PackedMath.isPackedTarget(7, 8));
        // A negative id is a legal infinity:dim_<id> (text-hash ids can be negative); only the
        // NO_DIMENSION sentinel is special.
        assertTrue(PackedMath.isPackedTarget(-1000, -1000));
        assertFalse(PackedMath.isPackedTarget(-1000, -1001));
    }

    @Test
    @DisplayName("packed tuning defaults are the documented ones and out-of-range values are repaired")
    void packedTuningDefaultsAndRepairs() {
        assertTrue(PackedTuning.enabled());
        assertEquals(List.of(
                "trial_chambers", "mineshaft", "stronghold",
                "fortress", "bastion_remnant", "ancient_city",
                "end_city", "mansion", "monument"),
                PackedTuning.structurePool());
        assertEquals(4, PackedTuning.spacing());
        assertEquals(2, PackedTuning.separation());
        assertEquals(0, PackedTuning.copies());
        assertEquals(16, PackedTuning.maxCopies());
        assertEquals(8, PackedTuning.overlap());
        assertEquals(8, PackedTuning.heightMargin());
        assertEquals(3072, PackedTuning.maxPieces());
        assertEquals(0x5041434B, PackedTuning.salt());
        assertEquals(64, PackedTuning.maxDimensions());

        TuningSupport.override("packed.spacing", 8);
        TuningSupport.override("packed.separation", 9);
        assertEquals(7, PackedTuning.separation(), "separation is repaired to spacing-1");
        TuningSupport.override("packed.separation", 0);
        assertEquals(0, PackedTuning.separation());

        // A raw TuningSupport override bypasses parsing/clamping by design, so the range repair of a
        // real config value is pinned through the system-property resolution path instead.
        assertEquals(PackedMath.MAX_COPIES_HARD_CAP,
                readIntWithProperty("packed.copies", "40", PackedTuning::copies),
                "copies are clamped to the hard cap");
        assertEquals(32, readIntWithProperty("packed.maxPieces", "10", PackedTuning::maxPieces),
                "the piece budget has a floor");
        TuningSupport.override("packed.structurePool", " , trial_chambers ,, ");
        assertEquals(List.of("trial_chambers"), PackedTuning.structurePool());

        assertTrue(PackedTuning.describe().contains("maxPieces="), PackedTuning.describe());
        assertTrue(PackedTuning.describe().contains("pool=["), PackedTuning.describe());
    }

    /** Reads one getter with a real {@code -Dinfinity.<key>=value} property (parsing + clamping path). */
    private static int readIntWithProperty(String key, String value,
                                           java.util.function.IntSupplier reader) {
        String property = TuningSupport.PROPERTY_PREFIX + key;
        TuningSupport.invalidate(key);
        System.setProperty(property, value);
        try {
            return reader.getAsInt();
        } finally {
            System.clearProperty(property);
            TuningSupport.invalidate(key);
        }
    }
}
