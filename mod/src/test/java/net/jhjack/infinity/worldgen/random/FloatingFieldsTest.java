package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.SplittableRandom;
import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.Test;

class FloatingFieldsTest {
    @Test
    void selectionIsStableAndControlledByBiome() {
        assertNull(FloatingFields.theme(-1, 100, true));
        assertNull(FloatingFields.theme(Integer.MIN_VALUE, 100, true));
        int count = 0, dense = 0, giants = 0;
        var kinds = new HashSet<Integer>();
        for (int i = 0; i < 20000; i++) {
            assertNull(FloatingFields.theme(i, 0, true));
            var plain = FloatingFields.theme(i, 100, false);
            var rng = new SplittableRandom(i);
            for (int j = 0; j < 10; j++) assertTrue(plain.choose(rng) < FloatingModel.WILD_COUNT);
            var theme = FloatingFields.theme(i, 40, true);
            if (theme == null) continue;
            count++;
            assertEquals(theme, FloatingFields.theme(i, 100, true));
            assertNotEquals(theme.main(), theme.companion());
            if (theme.density() == 2) dense++;
            if (theme.main() >= FloatingModel.WILD_COUNT) giants++;
            kinds.add(theme.main());
        }
        assertTrue(count > 7500 && count < 8500);
        assertTrue(dense > 3600 && dense < 4400);
        assertTrue(giants > 2300 && giants < 3000);
        assertEquals(FloatingModel.COUNT, kinds.size());
        try {
            assertEquals(40, PlanTuning.floatingFieldPercent());
            TuningSupport.override("feature.floatingFieldPercent", 0);
            assertEquals(0, PlanTuning.floatingFieldPercent());
            TuningSupport.override("feature.floatingFieldPercent", 100);
            assertEquals(100, PlanTuning.floatingFieldPercent());
        } finally {
            TuningSupport.clearOverrides();
        }
    }

    @Test
    void modelsFitTheBudgetAndNoKindIsLostToDownscaling() {
        for (int k = 0; k < FloatingModel.COUNT; k++) {
            int usable = 0;
            for (int v = 0; v < FloatingFields.VARIANTS; v++) {
                var model = FloatingFields.model(k, v);
                assertSame(model, FloatingFields.model(k, v));
                assertTrue(model.radius() <= 6 && model.height() <= 16);
                if (model.size() >= 4 && model.size() <= 320) usable++;
            }
            assertEquals(FloatingFields.VARIANTS, usable, FloatingModel.name(k) + " usable=" + usable);
        }
    }

    @Test
    void neighbouringChunksNeverRepeatTheSameMaskAndTurnEvenAcrossZero() {
        var seen = new HashSet<Integer>();
        for (int x = -3; x <= 4; x++) for (int z = -5; z <= 2; z++) {
            for (int slot = 0; slot < 32; slot++) {
                int variant = FloatingFields.variant(x, z, 29 + slot * 11);
                int turn = FloatingFields.orientation(982374, x, z, variant);
                assertTrue(turn >= 0 && turn < 8);
                assertTrue(seen.add(variant * 8 + turn));
            }
        }
        assertEquals(FloatingFields.VARIANTS * 8, seen.size());
    }

    @Test
    void enclosedFieldsDoNotEscapeAboveTheRoof() {
        var theme = FloatingFields.theme(5431, 100, true);
        for (int height : new int[] {96, 128, 192, 256}) {
            int blocks = FloatingFields.scatter(theme, 123456L, -32, 16, -64, height - 1, 32, height + 15, p -> {
                assertTrue(p.y() >= -62 && p.y() + p.model().height() < height);
                return true;
            });
            assertTrue(blocks > 0);
        }
    }

    @Test
    void allOrientationsFitInsideTheWritingChunkWithAirToSpare() {
        var theme = FloatingFields.theme(919, 100, true);
        for (int x = -4; x < 5; x++) for (int z = -4; z < 5; z++) {
            int x0 = x << 4, z0 = z << 4;
            var pieces = new ArrayList<FloatingFields.Piece>();
            int total = FloatingFields.scatter(theme, 8, x0, z0, -32, 95, 0, 95, pieces::add);
            assertTrue(total > 0 && total <= FloatingFields.BUDGET);
            assertEquals(total, pieces.stream().mapToInt(p -> p.model().size()).sum());
            var seen = new HashSet<FloatingModel>();
            for (var p : pieces) {
                assertTrue(seen.add(p.model()));
                for (int i = 0; i < p.model().size(); i++) {
                    assertEquals(x0, p.wx(i) & ~15);
                    assertEquals(z0, p.wz(i) & ~15);
                    assertTrue(p.wy(i) > -32 && p.wy(i) < 95);
                }
            }
            var again = new ArrayList<FloatingFields.Piece>();
            FloatingFields.scatter(theme, 8, x0, z0, -32, 95, 0, 95, again::add);
            assertEquals(pieces, again);
        }
    }

    @Test
    void upperSkyHasItsOwnSlotsAndOnlyUsesTheRemainingBudget() {
        var theme = FloatingFields.theme(5431, 100, true);
        for (int cx = -10; cx < 10; cx++) {
            var used = new HashSet<FloatingModel>();
            int bottom = FloatingFields.scatter(theme, 53, cx * 16, 0, -64, 191, 32, 207, p -> {
                assertTrue(used.add(p.model()));
                return true;
            });
            int[] count = {0};
            int upper = FloatingFields.scatter(theme, 53, cx * 16, 0, 200, 319, 200, 200,
                    true, FloatingFields.BUDGET - bottom, p -> {
                        assertTrue(used.add(p.model()));
                        assertTrue(p.y() > 200 && p.y() + p.model().height() < 319);
                        count[0]++;
                        return true;
                    });
            assertTrue(bottom + upper <= FloatingFields.BUDGET);
            assertTrue(count[0] <= 6);
        }
        assertTrue(FloatingFields.scatter(theme, 53, 0, 0, 200, 319, 200, 200, true, 1024, p -> true) > 0);
        assertEquals(0, FloatingFields.scatter(theme, 53, 0, 0, 200, 319, 200, 200, true, 0, p -> fail()));
    }

    @Test
    void blockedSpaceCannotHangGenerationOrConsumeTheWriteBudget() {
        var theme = FloatingFields.theme(14104, 100, true);
        int[] checks = {0};
        assertEquals(0, FloatingFields.scatter(theme, 9, 0, 0, 0, 4, 0, 2, p -> fail()));
        assertEquals(0, FloatingFields.scatter(theme, 9, 0, 0, -64, 319, 40, 100, p -> {
            checks[0]++;
            return false;
        }));
        assertTrue(checks[0] > 0 && checks[0] <= 120);
    }
}
