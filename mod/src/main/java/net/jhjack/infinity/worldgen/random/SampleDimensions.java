package net.jhjack.infinity.worldgen.random;

import java.util.Set;
import java.util.function.IntPredicate;

/**
 * Names and arrival geometry for the explicit test presets.
 *
 * <p>Test levels use {@code infinity:test_*} keys. The inverted and megastructure terrains
 * are also available to the weighted generator under numeric keys when explicitly enabled.
 * Both default to zero. The railway remains a test-only preset.
 *
 * <p>This class is deliberately free of Minecraft imports so its preset names, key paths and arrival
 * arithmetic can be unit-tested without a registry bootstrap.
 */
public final class SampleDimensions {

    /** {@code /infinity test inverted}: mirrored surface terrain above an open void. */
    public static final String INVERTED = "inverted";

    /** {@code /infinity test rails}: 3 parallel rails in an infinite cobblestone tunnel (optional). */
    public static final String RAILS = "rails";

    /** Smooth mountain ranges with procedurally placed monumental architecture. */
    public static final String MEGASTRUCTURE = "megastructure";
    public static final Set<String> PRESETS = Set.of(INVERTED, RAILS, MEGASTRUCTURE);

    public static boolean hasRandomPalette(String preset) {
        return INVERTED.equals(preset) || MEGASTRUCTURE.equals(preset);
    }

    /** {@code infinity:test_*} prefix that both sample and probe test dimensions share. */
    public static final String TEST_KEY_PREFIX = "test_";

    /** {@code infinity:dim_*} prefix of the random-dimension keys, which samples must never use. */
    public static final String RANDOM_KEY_PREFIX = "dim_";

    /**
     * Vertical distance between the arrival platform and the hanging ceiling of the inverted plain.
     *
     * <p>Large enough to read as "land above, open space below" (and to see a panorama of the
     * inverted terrain from the arrival platform) but small enough that the platform area is not
     * lost in the ~255-block open band under a plains ceiling.
     */
    public static final int ARRIVAL_GAP = 40;

    /** Minimum air between the arrival platform's feet position and the bottom build limit. */
    public static final int ARRIVAL_FLOOR_MARGIN = 12;

    /** Minimum distance kept between the arrival platform and the build limit. */
    public static final int ARRIVAL_TOP_MARGIN = 8;

    private SampleDimensions() {}

    /** True for a preset this class owns (used to reject terrain modifiers on sample dimensions). */
    public static boolean isSamplePreset(String preset) {
        return preset != null && PRESETS.contains(preset);
    }

    /**
     * The level-key path of one sample request: {@code test_<preset>_<offset><tag>_<keyVersion>}.
     *
     * <p>Only the prefix is fixed here; {@code TestDimensions} appends the parameters and the key
     * version. The point of this helper is that the prefix is testable: it can never be
     * {@link #RANDOM_KEY_PREFIX}, so a sample can never be mistaken for a random dimension key.
     */
    public static String testKeyPath(String preset) {
        if (!isSamplePreset(preset)) {
            throw new IllegalArgumentException("not a sample preset: " + preset);
        }
        return TEST_KEY_PREFIX + preset;
    }

    /**
     * The Y of the <b>lowest downward-facing surface</b> of an inverted column, i.e. the first
     * {@code y} scanning upward from the bottom with a solid block at {@code y} and air directly
     * below. That surface is the visible "ceiling" a player standing underneath the hanging land
     * sees first; scanning downward from above would instead find the bottom of the topmost solid
     * segment, which can be deep inside the mass (caves split it) and would put the arrival ledge
     * inside the stone.
     *
     * @param minY            world bottom
     * @param maxYExclusive   build limit (first block above the highest block)
     * @param solidAtY        block test; a lambda over real block states in the world, a boolean array
     *                        in tests
     * @return the ceiling Y, or {@code minY} when the column has no downward-facing surface (fully
     *         solid or fully air) — callers then fall back to the open-space placement of
     *         {@link #platformY(int, int, int)}
     */
    public static int ceilingY(int minY, int maxYExclusive, IntPredicate solidAtY) {
        for (int y = minY + 1; y < maxYExclusive; y++) {
            if (solidAtY.test(y) && !solidAtY.test(y - 1)) {
                return y;
            }
        }
        return minY;
    }

    /**
     * The feet Y of the arrival platform for a hanging ceiling at {@code ceilingY}.
     *
     * <p>{@link #ARRIVAL_GAP} blocks below the ceiling, clamped so the platform always keeps
     * {@link #ARRIVAL_FLOOR_MARGIN} air above the bottom build limit and
     * {@link #ARRIVAL_TOP_MARGIN} below the build limit. When the ceiling is missing (fully air/solid
     * column, {@code ceilingY <= minY}) the platform goes {@link #ARRIVAL_GAP} above the lower margin instead,
     * so a broken column never drops the player into the void.
     */
    public static int platformY(int minY, int maxYExclusive, int ceilingY) {
        int lowest = minY + ARRIVAL_FLOOR_MARGIN;
        int highest = maxYExclusive - 1 - ARRIVAL_TOP_MARGIN;
        if (highest < lowest) {
            return minY + Math.max(1, (maxYExclusive - minY) / 2);
        }
        int wanted = ceilingY > minY ? ceilingY - ARRIVAL_GAP : lowest + ARRIVAL_GAP;
        return Math.max(lowest, Math.min(highest, wanted));
    }

    /** True when a preset is exposed by this wave's test-dimension catalog. */
    public static Set<String> presets() {
        return PRESETS;
    }
}
