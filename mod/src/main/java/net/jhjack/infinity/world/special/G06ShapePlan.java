package net.jhjack.infinity.world.special;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The 152 {@code ShapeConfiguration}s of 20w14inf's {@code G06.ShapesBiome}, replayed from the fixed
 * {@code new Random(12461L)}.
 *
 * <h2>Why this class has no Minecraft imports</h2>
 * The whole point of the plan is that the shape sequence is a <b>constant</b>: the original builds it
 * once from a hard-coded seed inside the biome constructor, so the 152 entries (and which one is the
 * {@code RANDOM_SELECTOR} fallback) must be reproducible on any machine and testable without
 * bootstrapping a registry. This class therefore speaks only {@code int}/{@code float}; the
 * Minecraft side ({@link G06ShapesGenerator}) maps {@link Shape#family()}/{@link Shape#colour()}
 * onto {@code ColoredBlocks.GROUPS} and {@link Shape#metric()} onto {@code ShapeMetric.values()}.
 *
 * <h2>Original draw order (load bearing)</h2>
 * <pre>
 * Random random = new Random(12461L);
 * // 1) one single-colour shape per flattened ColoredBlocks entry (8 families x 16 colours = 128)
 * Stream.of(ColoredBlocks.COLORED_BLOCKS).flatMap(Stream::of).forEach(block -&gt; {
 *     float f3 = 1.0F + random.nextFloat() * 5.0F;              // radiusMin
 *     float f4 = Math.min(f3 + random.nextFloat() * 10.0F, 15); // radiusMax
 *     // evaluated after the two floats: Util.randomObject(random, Metric.values()) -> nextInt(3)
 *     list.add(... new ShapeConfiguration(provider, metric, f3, f4));
 * });
 * // 2) one rainbow shape per family x metric (8 x 3 = 24)
 * for (Block[] family : ColoredBlocks.COLORED_BLOCKS)
 *     for (Metric metric : Metric.values()) {
 *         float f = 1.0F + random.nextFloat() * 5.0F;
 *         float f1 = Math.min(f + random.nextFloat() * 10.0F, 15);
 *         list.add(... new ShapeConfiguration(new RainbowBlockProvider(family), metric, f, f1));
 *     }
 * // 3) RANDOM_SELECTOR's fallback: Util.randomObject(random, list) -> nextInt(list.size())
 * </pre>
 *
 * <p>Each of the 152 configured features is weighted {@code 1/152} in the original, i.e. the selector
 * is uniform; {@link #TOTAL} is what the generator rolls against.
 */
public final class G06ShapePlan {

    /** {@code new Random(12461L)} in {@code G06.ShapesBiome}. */
    public static final long SEED = 12461L;

    /** {@code ColoredBlocks.COLORED_BLOCKS.length}. */
    public static final int FAMILY_COUNT = 8;

    /** Each family is the 16 vanilla dye colours, in dye order. */
    public static final int COLOURS_PER_FAMILY = 16;

    /** {@code ShapeConfiguration.Metric.values().length}: euclidian, taxicab, chessboard. */
    public static final int METRIC_COUNT = 3;

    /** 8 x 16 single-colour shapes. */
    public static final int SINGLE_COUNT = FAMILY_COUNT * COLOURS_PER_FAMILY;

    /** 8 x 3 rainbow shapes. */
    public static final int RAINBOW_COUNT = FAMILY_COUNT * METRIC_COUNT;

    /** {@code list.size()} = 152, the divisor of the uniform weight and the {@code nextInt} bound. */
    public static final int TOTAL = SINGLE_COUNT + RAINBOW_COUNT;

    /** {@code 1.0F + nextFloat() * 5.0F}. */
    public static final float RADIUS_BASE = 1.0F;
    /** {@code nextFloat() * 5.0F} of the minimum roll. */
    public static final float RADIUS_MIN_SPAN = 5.0F;
    /** {@code nextFloat() * 10.0F} of the maximum roll. */
    public static final float RADIUS_MAX_SPAN = 10.0F;
    /** {@code Math.min(..., 15.0F)}. */
    public static final float RADIUS_CAP = 15.0F;

    /**
     * One {@code ConfiguredFeature<ShapeConfiguration>} of the original list.
     *
     * @param index      position in the 152-entry list (the {@code RANDOM_SELECTOR} roll)
     * @param family     index into {@code ColoredBlocks.GROUPS} (0..7)
     * @param colour     index into the family's 16 colours (0..15); {@code -1} for a rainbow shape
     * @param rainbow    true for the {@code RainbowBlockProvider} entries
     * @param metric     index into {@code ShapeMetric.values()} (0 = euclidian, 1 = taxicab,
     *                   2 = chessboard)
     * @param radiusMin  {@code f3} / {@code f} of the original (1 .. 6)
     * @param radiusMax  {@code f4} / {@code f1} of the original ({@code radiusMin .. 15})
     */
    public record Shape(int index, int family, int colour, boolean rainbow, int metric,
                        float radiusMin, float radiusMax) {

        public Shape {
            if (index < 0 || index >= TOTAL) {
                throw new IllegalArgumentException("shape index out of range: " + index);
            }
            if (family < 0 || family >= FAMILY_COUNT) {
                throw new IllegalArgumentException("shape family out of range: " + family);
            }
            if (rainbow) {
                if (colour != -1) {
                    throw new IllegalArgumentException("rainbow shape must not carry a colour: " + colour);
                }
            } else if (colour < 0 || colour >= COLOURS_PER_FAMILY) {
                throw new IllegalArgumentException("shape colour out of range: " + colour);
            }
            if (metric < 0 || metric >= METRIC_COUNT) {
                throw new IllegalArgumentException("shape metric out of range: " + metric);
            }
            if (!(radiusMin > 0.0F) || radiusMax < radiusMin || radiusMax > RADIUS_CAP) {
                throw new IllegalArgumentException(
                        "invalid shape radii: " + radiusMin + ".." + radiusMax);
            }
        }

        /** True for the 128 single-colour entries (a {@code SimpleStateProvider}). */
        public boolean singleColour() {
            return !rainbow;
        }
    }

    /** Built once from {@link #SEED}; immutable and thread safe. */
    private static final G06ShapePlan SHARED = new G06ShapePlan(SEED);

    private final List<Shape> shapes;
    private final int defaultIndex;

    /**
     * Replays the biome constructor for an arbitrary seed.
     *
     * @param seed the {@code java.util.Random} seed; only {@link #SEED} reproduces 20w14
     */
    public static G06ShapePlan forSeed(long seed) {
        return seed == SEED ? SHARED : new G06ShapePlan(seed);
    }

    /** The plan of the real dimension ({@code new Random(12461L)}). */
    public static G06ShapePlan shared() {
        return SHARED;
    }

    private G06ShapePlan(long seed) {
        Random random = new Random(seed);
        List<Shape> list = new ArrayList<>(TOTAL);

        // Phase 1: the flattened ColoredBlocks array, one shape per block, family-major.
        for (int family = 0; family < FAMILY_COUNT; family++) {
            for (int colour = 0; colour < COLOURS_PER_FAMILY; colour++) {
                float radiusMin = RADIUS_BASE + random.nextFloat() * RADIUS_MIN_SPAN;
                float radiusMax = Math.min(radiusMin + random.nextFloat() * RADIUS_MAX_SPAN, RADIUS_CAP);
                int metric = random.nextInt(METRIC_COUNT);
                list.add(new Shape(list.size(), family, colour, false, metric, radiusMin, radiusMax));
            }
        }

        // Phase 2: one rainbow shape per family x metric, metric-major inside the family.
        for (int family = 0; family < FAMILY_COUNT; family++) {
            for (int metric = 0; metric < METRIC_COUNT; metric++) {
                float radiusMin = RADIUS_BASE + random.nextFloat() * RADIUS_MIN_SPAN;
                float radiusMax = Math.min(radiusMin + random.nextFloat() * RADIUS_MAX_SPAN, RADIUS_CAP);
                list.add(new Shape(list.size(), family, -1, true, metric, radiusMin, radiusMax));
            }
        }

        this.shapes = List.copyOf(list);
        // Phase 3: Util.randomObject(random, list) for RANDOM_SELECTOR's fallback.
        this.defaultIndex = random.nextInt(list.size());
    }

    /** The 152 entries, in the original list order. */
    public List<Shape> shapes() {
        return shapes;
    }

    public int size() {
        return shapes.size();
    }

    public Shape at(int index) {
        return shapes.get(index);
    }

    /** {@code Util.randomObject(random, list)} of the original, i.e. the non-weight fallback. */
    public int defaultIndex() {
        return defaultIndex;
    }

    public Shape defaultShape() {
        return shapes.get(defaultIndex);
    }

    /** How many of the entries are single-colour ({@link #SINGLE_COUNT} for every seed). */
    public int singleCount() {
        int count = 0;
        for (Shape shape : shapes) {
            if (shape.singleColour()) {
                count++;
            }
        }
        return count;
    }

    /** How many of the entries are rainbow ({@link #RAINBOW_COUNT} for every seed). */
    public int rainbowCount() {
        return shapes.size() - singleCount();
    }

    @Override
    public String toString() {
        return "G06ShapePlan[seed=" + SEED + ", shapes=" + shapes.size()
                + ", defaultIndex=" + defaultIndex + "]";
    }
}
