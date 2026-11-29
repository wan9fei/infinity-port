package net.jhjack.infinity.world.special;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link G06ShapePlan}: the 152 shapes of 20w14inf's {@code G06.ShapesBiome} are a
 * world constant, so their values are pinned here.
 *
 * <p>The expected numbers below were produced by transcribing the original Java body (a plain
 * {@code new Random(12461L)} with the same draw order) and are asserted to 1e-6, so a change in the
 * draw order — the one thing that would silently alter which shape appears in a chunk — fails the
 * build instead of changing the player's world.
 */
class G06ShapePlanTest {

    private static final float EPSILON = 1.0e-6F;

    @Test
    @DisplayName("the plan contains the original 152 entries: 128 single-colour + 24 rainbow")
    void planHas152Entries() {
        G06ShapePlan plan = G06ShapePlan.shared();
        assertEquals(G06ShapePlan.TOTAL, G06ShapePlan.SINGLE_COUNT + G06ShapePlan.RAINBOW_COUNT);
        assertEquals(152, G06ShapePlan.TOTAL);
        assertEquals(152, plan.size());
        assertEquals(G06ShapePlan.SINGLE_COUNT, plan.singleCount());
        assertEquals(G06ShapePlan.RAINBOW_COUNT, plan.rainbowCount());
        assertEquals(plan.size(), plan.shapes().size());
        for (int index = 0; index < plan.size(); index++) {
            assertEquals(index, plan.at(index).index(), "index field must equal the list position");
        }
        System.out.println("G06_PLAN shapes=" + plan.size() + " singles=" + plan.singleCount()
                + " rainbow=" + plan.rainbowCount() + " default=" + plan.defaultIndex());
    }

    @Test
    @DisplayName("the first three shapes match the original Random(12461) draws")
    void firstThreeAreGolden() {
        G06ShapePlan plan = G06ShapePlan.shared();

        G06ShapePlan.Shape first = plan.at(0);
        assertEquals(0, first.family());
        assertEquals(0, first.colour());
        assertFalse(first.rainbow());
        assertEquals(2, first.metric());
        assertEquals(2.8573892F, first.radiusMin(), EPSILON);
        assertEquals(7.4346895F, first.radiusMax(), EPSILON);

        G06ShapePlan.Shape second = plan.at(1);
        assertEquals(0, second.family());
        assertEquals(1, second.colour());
        assertFalse(second.rainbow());
        assertEquals(0, second.metric());
        assertEquals(2.9944997F, second.radiusMin(), EPSILON);
        assertEquals(5.4041977F, second.radiusMax(), EPSILON);

        G06ShapePlan.Shape third = plan.at(2);
        assertEquals(0, third.family());
        assertEquals(2, third.colour());
        assertFalse(third.rainbow());
        assertEquals(1, third.metric());
        assertEquals(5.201158F, third.radiusMin(), EPSILON);
        assertEquals(11.238358F, third.radiusMax(), EPSILON);
    }

    @Test
    @DisplayName("phase 1 is the flattened ColoredBlocks array: family-major, 16 colours each")
    void singleColourLayout() {
        G06ShapePlan plan = G06ShapePlan.shared();
        // First colour of every family.
        for (int family = 0; family < G06ShapePlan.FAMILY_COUNT; family++) {
            G06ShapePlan.Shape shape = plan.at(family * G06ShapePlan.COLOURS_PER_FAMILY);
            assertEquals(family, shape.family());
            assertEquals(0, shape.colour());
            assertFalse(shape.rainbow());
        }
        // Last entry of the single-colour block.
        G06ShapePlan.Shape lastSingle = plan.at(G06ShapePlan.SINGLE_COUNT - 1);
        assertEquals(7, lastSingle.family());
        assertEquals(15, lastSingle.colour());
        assertFalse(lastSingle.rainbow());
    }

    @Test
    @DisplayName("phase 2 is family x metric: 24 rainbow entries, metric-major inside each family")
    void rainbowLayout() {
        G06ShapePlan plan = G06ShapePlan.shared();
        for (int family = 0; family < G06ShapePlan.FAMILY_COUNT; family++) {
            for (int metric = 0; metric < G06ShapePlan.METRIC_COUNT; metric++) {
                int index = G06ShapePlan.SINGLE_COUNT + family * G06ShapePlan.METRIC_COUNT + metric;
                G06ShapePlan.Shape shape = plan.at(index);
                assertTrue(shape.rainbow(), "entry " + index + " must be a RainbowBlockProvider");
                assertEquals(family, shape.family());
                assertEquals(-1, shape.colour(), "rainbow entries carry no single colour");
                assertEquals(metric, shape.metric());
            }
        }
        G06ShapePlan.Shape last = plan.at(151);
        assertTrue(last.rainbow());
        assertEquals(7, last.family());
        assertEquals(2, last.metric());
    }

    @Test
    @DisplayName("RANDOM_SELECTOR's fallback is Util.randomObject after the 152 draws")
    void defaultIndexIsGolden() {
        G06ShapePlan plan = G06ShapePlan.shared();
        assertEquals(86, plan.defaultIndex(), "nextInt(152) after the 152 descriptors");
        assertEquals(86, plan.defaultShape().index());
        assertTrue(plan.defaultIndex() >= 0 && plan.defaultIndex() < G06ShapePlan.TOTAL);

        // Other seeds keep the invariant (and are not the same plan).
        for (long seed : new long[] {0L, 1L, 12462L, 999983L}) {
            G06ShapePlan other = G06ShapePlan.forSeed(seed);
            assertEquals(G06ShapePlan.TOTAL, other.size());
            assertTrue(other.defaultIndex() >= 0 && other.defaultIndex() < G06ShapePlan.TOTAL);
        }
    }

    @Test
    @DisplayName("every entry keeps the original radius window: min 1..6, max min..15")
    void radiiAndMetricsAreWithinBounds() {
        G06ShapePlan plan = G06ShapePlan.shared();
        for (G06ShapePlan.Shape shape : plan.shapes()) {
            assertTrue(shape.metric() >= 0 && shape.metric() < G06ShapePlan.METRIC_COUNT,
                    "metric out of range at " + shape.index());
            assertTrue(shape.radiusMin() >= G06ShapePlan.RADIUS_BASE,
                    "radiusMin below 1 at " + shape.index());
            assertTrue(shape.radiusMin() <= G06ShapePlan.RADIUS_BASE + G06ShapePlan.RADIUS_MIN_SPAN,
                    "radiusMin above 6 at " + shape.index());
            assertTrue(shape.radiusMax() >= shape.radiusMin(),
                    "radiusMax below radiusMin at " + shape.index());
            assertTrue(shape.radiusMax() <= G06ShapePlan.RADIUS_CAP,
                    "radiusMax above 15 at " + shape.index());
        }
    }

    @Test
    @DisplayName("the plan is a pure function of the seed and is shared for 12461")
    void planIsDeterministic() {
        G06ShapePlan first = G06ShapePlan.forSeed(G06ShapePlan.SEED);
        G06ShapePlan second = G06ShapePlan.forSeed(G06ShapePlan.SEED);
        assertSame(first, second, "the real seed must be a single shared instance");
        assertSame(G06ShapePlan.shared(), first);

        G06ShapePlan other = G06ShapePlan.forSeed(G06ShapePlan.SEED + 1);
        assertNotSame(first, other);
        List<G06ShapePlan.Shape> a = first.shapes();
        List<G06ShapePlan.Shape> b = other.shapes();
        assertEquals(a.size(), b.size());
        boolean differs = false;
        for (int i = 0; i < a.size(); i++) {
            if (Float.compare(a.get(i).radiusMin(), b.get(i).radiusMin()) != 0
                    || a.get(i).metric() != b.get(i).metric()) {
                differs = true;
                break;
            }
        }
        assertTrue(differs, "a different seed must produce a different shape table");
    }

    @Test
    @DisplayName("invalid descriptors are rejected (the record validates the original ranges)")
    void invalidShapesAreRejected() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new G06ShapePlan.Shape(0, 0, 0, false, 0, 0.0F, 5.0F));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new G06ShapePlan.Shape(0, 0, 0, false, 0, 2.0F, 16.0F));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new G06ShapePlan.Shape(0, 8, 0, false, 0, 2.0F, 5.0F));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new G06ShapePlan.Shape(0, 0, -1, false, 0, 2.0F, 5.0F));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new G06ShapePlan.Shape(0, 0, 0, false, 3, 2.0F, 5.0F));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new G06ShapePlan.Shape(152, 0, 0, false, 0, 2.0F, 5.0F));
    }
}
