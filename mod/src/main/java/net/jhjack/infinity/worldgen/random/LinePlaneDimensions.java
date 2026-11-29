package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;

/**
 * The 「直线 / 平面」(line / plane) kind of random {@code infinity:dim_<id>} dimension.
 *
 * <h2>What a line/plane dimension is</h2>
 * A dimension in which the base terrain is <b>air</b> and the whole visible world is the union of a
 * large deterministic family of straight <b>lines</b> and <b>planes</b>. Every family owns one
 * orientation (an arbitrary normal for a plane family, an arbitrary direction for a line family), its
 * own spacing and its own thickness; every individual plane/line inside the family is additionally
 * jittered by a hash so the visible set contains many different slopes, normals and thicknesses
 * rather than a regular lattice. The geometry is infinite and is simply clipped by the build box, so
 * a plane/line crosses the world from {@code y=-64} to {@code y=320}. See
 * {@link LinePlaneGeometry} for the actual arithmetic and {@link LinePlaneNoise} /
 * {@code net.jhjack.infinity.worldgen.feature.LinePlaneFeature} for the world-generation side.
 *
 * <h2>Why this class is pure JVM code</h2>
 * Like {@link NoodleDimensions}, the id predicate and the shape constants must be testable without a
 * Minecraft server and must never touch {@link DimensionSpec}'s RNG replay: the kind is decided
 * <b>only from the dimension id</b>, before any other generator draw. Everything that needs
 * Minecraft types lives in {@link LinePlaneNoise} and the feature.
 *
 * <h2>The id predicate</h2>
 * A dimension is a line/plane dimension when
 *
 * <pre>
 * floorMod(mix64((long) id ^ LINE_PLANE_SALT), 32) == 0  &amp;&amp;  !rawNoodleVote(id)
 * </pre>
 *
 * <p>so it is one random dimension in 32 (about 3.1 %), like the M28 noodle kind. The
 * {@code !rawNoodleVote} term makes the two predicates <b>structurally disjoint</b>: no id can ever be
 * both kinds, whatever the two config switches say. It also makes the decision independent of the
 * other switch: a noodle vote is noodle (or a plain random dimension when
 * {@code noodleDimensions=false}), never a line/plane one.
 *
 * <p>{@code mix64} is the SplitMix64 finaliser from {@link Seeds}. {@link #SALT} was selected by a
 * scan with two constraints: the first line/plane ids in {@code 0..300} are the ones documented on
 * {@link #ids(int, int)}, and <b>none of the ids already visited by the development world, quoted in
 * the acceptance reports or used by the golden vectors</b> (0, 1, 2, 7, 507, 4242, 123456789,
 * 1603202742, 700001..700009, 800001..800009, …) becomes a line/plane dimension. The 43 hard-coded
 * G-series ids are excluded separately because those never use {@code RandomWorldPlan} at all.
 *
 * <h2>Config switch</h2>
 * {@link InfinityConfig#linePlaneDimensions()} (config key {@code linePlaneDimensions}, system
 * property {@code -Dinfinity.linePlaneDimensions=false}) disables the kind lazily, exactly like the
 * noodle switch. The pure overload {@link #isLinePlane(int, boolean)} exists so a unit test can
 * exercise the disabled semantics without touching the memoised configuration.
 */
public final class LinePlaneDimensions {

    /**
     * System property that switches the line/plane kind off
     * ({@code -Dinfinity.linePlaneDimensions=false}).
     *
     * <p>The same string as {@link InfinityConfig#LINE_PLANE_DIMENSIONS_PROPERTY}; it is repeated here
     * so this class documents its own switch without making the constant a hard dependency.
     */
    public static final String PROPERTY = "infinity.linePlaneDimensions";

    /** Denominator of the id predicate: one random dimension in 32 is a line/plane dimension. */
    public static final int ONE_IN = 32;

    /**
     * SplitMix64 salt of the id predicate.
     *
     * <p>Arbitrary 64-bit constant, selected by the scan documented in the class javadoc. It is
     * independent of every other salt of the project ({@link NoodleDimensions#SALT}, the lush / void /
     * flat / amplified / single-biome coins) so the line/plane vote cannot be correlated with the
     * other kinds. The value spells "DECODES" in hex on purpose - it is a mnemonic, not a hash of
     * anything.
     */
    public static final long SALT = 0x1DEC0DE5L;

    // ---------------------------------------------------------------------------------------
    // The dimension shape: identical to the overworld template (-64 .. 319, 384 layers)
    // ---------------------------------------------------------------------------------------

    /** {@code min_y} of a line/plane dimension: the overworld's {@code -64}. */
    public static final int MIN_Y = -64;

    /** Height (noise layers) of a line/plane dimension: the overworld's 384. */
    public static final int HEIGHT = 384;

    /** First y <b>above</b> the world: {@code min_y + height} = 320. */
    public static final int MAX_Y = MIN_Y + HEIGHT;

    /** {@code logical_height} of a line/plane dimension type: 384, like the overworld. */
    public static final int LOGICAL_HEIGHT = 384;

    /**
     * The dimension's {@code sea_level}: the world bottom.
     *
     * <p>A line/plane dimension is an air world; setting the sea level to {@code minY} means no layer
     * of the build box is "below sea level", so the vanilla fluid rule never turns air into a fluid
     * sea. The geometry is placed by a feature, not by the density graph, so the sea level is only a
     * diagnostic number (and the fallback spawn-search anchor).
     */
    public static final int SEA_LEVEL = MIN_Y;

    /** Name a line/plane plan reports in {@code /infinity info} / logs. */
    public static final String PRESET_NAME = "lineplane";

    private LinePlaneDimensions() {}

    /**
     * Whether the line/plane kind is enabled right now.
     *
     * <p>Delegates to {@link InfinityConfig#linePlaneDimensions()}, which is lazy (system property,
     * then {@code config/infinity.properties}, then {@code true}) and memoised on the first call. This
     * class deliberately does not cache the value in a static final, so a test that passes
     * {@code -Dinfinity.linePlaneDimensions=false} before the first call is honoured.
     */
    public static boolean enabled() {
        return InfinityConfig.linePlaneDimensions();
    }

    /**
     * Whether this dimension is a line/plane random dimension.
     *
     * <p>Equivalent to {@link #isLinePlane(int)} on {@link DimensionSpec#id()}; the spec is not
     * inspected beyond its id, so this cannot consume or alter the spec RNG.
     */
    public static boolean isLinePlane(DimensionSpec spec) {
        return isLinePlane(spec.id());
    }

    /**
     * The id predicate with the live config switch: {@code enabled() && vote(id)}.
     *
     * <p>Always {@code false} for the 43 hard-coded G-series ids ({@link SpecialDimensionIds}): those
     * take the special-dimension path and never reach {@code RandomWorldPlan#create}.
     */
    public static boolean isLinePlane(int id) {
        return isLinePlane(id, enabled());
    }

    /**
     * The pure predicate: the id-only vote, plus the config flag supplied by the caller.
     *
     * <p>{@code enabled == false} must yield {@code false} for <b>every</b> id and must not consume
     * anything (this is the documented "switch off restores the plain random dimension" contract); it
     * is a separate overload so the unit test does not have to mutate the memoised configuration.
     */
    public static boolean isLinePlane(int id, boolean enabled) {
        if (!enabled || SpecialDimensionIds.isSpecial(id)) {
            return false;
        }
        return vote(id);
    }

    /**
     * The config-independent vote: {@code floorMod(mix64(id ^ SALT), ONE_IN) == 0} and the id is
     * <b>not</b> a raw noodle vote.
     *
     * <p>The second term is what guarantees the two kinds are mutually exclusive by construction (see
     * the class javadoc). It uses {@link NoodleDimensions#vote(int)}, the raw hash of the noodle
     * predicate, not its config-switched form: a noodle id stays a noodle id (or a plain random
     * dimension when the noodle kind is off), never a line/plane one.
     */
    public static boolean vote(int id) {
        if (Math.floorMod(Seeds.mix64((long) id ^ SALT), ONE_IN) != 0) {
            return false;
        }
        return !NoodleDimensions.vote(id);
    }

    /**
     * The line/plane ids in {@code [fromInclusive, fromInclusive + count)}.
     *
     * <p>First ids in {@code 0..300}: {@code 52, 203, 229, 260, 283, 299}.
     */
    public static List<Integer> ids(int fromInclusive, int count) {
        if (count <= 0) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>();
        long end = Math.min((long) fromInclusive + count, (long) Integer.MAX_VALUE + 1L);
        for (long id = fromInclusive; id < end; id++) {
            if (isLinePlane((int) id)) {
                result.add((int) id);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Whether a random dimension uses the overworld dimension shape ({@link #MIN_Y}/{@link #HEIGHT}
     * /{@link #LOGICAL_HEIGHT}) instead of the floating family's End shape ({@code 0..255}).
     *
     * <p>Every random dimension uses the overworld shape except a non-line/plane {@code FLOATING}
     * one (see {@code DimensionTypeFactory}). A line/plane dimension therefore keeps {@code -64..319}
     * even when its spec's {@code generatorType} is {@code FLOATING}: its geometry box is
     * {@code -64..319} and the two must never desync.
     */
    public static boolean overworldShape(DimensionSpec spec) {
        return isLinePlane(spec) || spec.generatorType() != DimensionSpec.GENERATOR_FLOATING;
    }

    /** {@code linePlane=true}, for diagnostics and logs. */
    public static String describe(int id) {
        return "linePlane=" + isLinePlane(id);
    }
}
