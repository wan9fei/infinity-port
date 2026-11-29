package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;

/**
 * The 「面条世界」(noodle world) as a kind of random {@code infinity:dim_<id>} dimension.
 *
 * <h2>Where it comes from</h2>
 * The noodle world is a 1.19/1.21 world-generation experiment that survived the version change to
 * 26.3 as a pure data pack ({@code noodle-26.3-classic.zip}, see
 * {@code 一个独立的 noodle 测试工程}). Its single defining trick is the density graph
 * of the overworld {@code noise_settings}: the {@code final_density} is
 *
 * <pre>
 * range_choice( square(noise(ore_vein_a, xz=1, y=1))
 *             + square(noise(ore_vein_b, xz=1, y=1)),
 *               0 .. 0.02  → 1, else 0 )
 * </pre>
 *
 * so the world is mostly air with thin, connected 3D "noodle" ribbons of stone where both ore-vein
 * noises happen to be close to zero. The {@code chunk_surface_level} is the matching
 * {@code find_top_surface} sampler, which keeps the vanilla surface rule working on top of each
 * ribbon.
 *
 * <h2>Why this class is pure JVM code</h2>
 * The id predicate and the shape constants are the only parts that decide whether a dimension is a
 * noodle; they must stay testable without a Minecraft server and, more importantly, must never touch
 * {@link DimensionSpec}'s RNG replay. Everything that needs Minecraft types (the density graph, the
 * {@code NoiseGeneratorSettings}) lives in {@link NoodleNoise}.
 *
 * <h2>The id predicate</h2>
 * A dimension is a noodle when
 *
 * <pre>
 * floorMod(mix64((long) id ^ NOODLE_SALT), 32) == 0        (~3.1 % of all random ids)
 * </pre>
 *
 * <p>{@code mix64} is the SplitMix64 finaliser from {@link Seeds}. The input is <b>only the id</b>:
 * no field of a {@link DimensionSpec} is read (or drawn) for the decision, so the existing
 * {@code DimensionSpec} golden vectors and every non-noodle dimension are untouched.
 *
 * <p>The salt is an arbitrary 64-bit constant, selected by a scan with two constraints: the first
 * noodle ids in {@code 0..300} are the ones listed in {@link #ids(int, int)}'s javadoc, and
 * <b>none of the ids already visited by the development world or quoted in the acceptance reports
 * (7, 507, 4242, 123456789, 1603202742, …)</b> becomes a noodle. The 43 hard-coded G-series ids are
 * excluded separately ({@link #isNoodle(int)} returns {@code false} for them) because those
 * dimensions never use {@code RandomWorldPlan} at all.
 */
public final class NoodleDimensions {

    /**
     * System property that switches the noodle kind off ({@code -Dinfinity.noodleDimensions=false}).
     *
     * <p>M37 moved the switch into {@code config/infinity.properties} (key
     * {@code noodleDimensions}); the property is still the first source, so a one-off run can keep
     * using {@code -Dinfinity.noodleDimensions=false}. The string is identical to
     * {@link net.jhjack.infinity.InfinityConfig#NOODLE_DIMENSIONS_PROPERTY}.
     */
    public static final String PROPERTY = "infinity.noodleDimensions";

    /** Denominator of the id predicate: one random dimension in 32 is a noodle. */
    public static final int ONE_IN = 32;

    /**
     * SplitMix64 salt of the id predicate.
     *
     * <p>Deliberately independent of every other salt of the project ({@code LUSH}, {@code VOID},
     * {@code FLAT}, {@code AMPLIFIED}, {@code SINGLE_BIOME}, the sky-islands fixed constant): the
     * noodle vote must not be correlated with any other kind. See the class javadoc for how the
     * constant was chosen.
     */
    public static final long SALT = 0x35D26506DFFEF62EL;

    // ---------------------------------------------------------------------------------------
    // The dimension shape: identical to the overworld template (-64 .. 319, 384 layers)
    // ---------------------------------------------------------------------------------------

    /** {@code min_y} of a noodle dimension: the overworld's {@code -64}. */
    public static final int MIN_Y = -64;

    /** Height (noise layers) of a noodle dimension: the overworld's {@code 384}. */
    public static final int HEIGHT = 384;

    /** First y <b>above</b> the world: {@code min_y + height} = 320. */
    public static final int MAX_Y = MIN_Y + HEIGHT;

    /** {@code logical_height} of a noodle dimension type: 384, like the overworld. */
    public static final int LOGICAL_HEIGHT = 384;

    // ---------------------------------------------------------------------------------------
    // The data pack parameters that became part of the 26.3 implementation
    // ---------------------------------------------------------------------------------------

    /** The data pack's {@code sea_level}: -55. */
    public static final int SEA_LEVEL = -55;

    /**
     * Upper bound of the {@code find_top_surface} sampler: <b>320</b>.
     *
     * <p>The 26.3 pack ships 448.0 because its dimension is 512 blocks high; this port keeps the
     * overworld build height, so the sampler must not look above the world top.
     */
    public static final float SURFACE_UPPER_BOUND = (float) MAX_Y;

    /** {@code find_top_surface}'s {@code cell_height} in the pack: 8. */
    public static final int SURFACE_CELL_HEIGHT = 8;

    /** {@code interpolated}'s {@code cell_size_xz} around the surface sampler: 16. */
    public static final int SURFACE_CELL_XZ = 16;

    /** {@code interpolated}'s {@code cell_size_y} around the surface sampler: 1. */
    public static final int SURFACE_CELL_Y = 1;

    /** Name a noodle plan reports in {@code /infinity info} / logs. */
    public static final String PRESET_NAME = "noodle";

    private NoodleDimensions() {}

    /**
     * Whether the noodle kind is enabled right now.
     *
     * <p>M37: delegates to {@link InfinityConfig#noodleDimensions()} instead of a static-final
     * {@code ENABLED} field, so the config file (and the system property) can turn the kind off
     * without the class-init order mattering. The getter is lazy and memoised on the first call;
     * delibately not cached here, so the documented default is resolved when worldgen first asks.
     */
    public static boolean enabled() {
        return InfinityConfig.noodleDimensions();
    }

    /**
     * Whether this dimension is a noodle random dimension.
     *
     * <p>Equivalent to {@link #isNoodle(int)} on {@link DimensionSpec#id()}; the spec is not
     * inspected beyond its id, so this cannot consume or alter the spec RNG.
     */
    public static boolean isNoodle(DimensionSpec spec) {
        return isNoodle(spec.id());
    }

    /**
     * The id predicate with the live config switch: {@code enabled() && vote(id)}.
     *
     * <p>Always {@code false} for the 43 hard-coded G-series ids ({@link SpecialDimensionIds}): those
     * take the special-dimension path and never reach {@code RandomWorldPlan#create}.
     */
    public static boolean isNoodle(int id) {
        return isNoodle(id, enabled());
    }

    /**
     * The pure predicate: the id-only vote with the config flag supplied by the caller.
     *
     * <p>{@code enabled == false} must yield {@code false} for <b>every</b> id, and the switch-off
     * contract is "these ids fall back to the 20w14 template kinds, every other id keeps its golden
     * vector". The separate overload exists so tests do not have to mutate the memoised configuration
     * (and so a future caller can evaluate the predicate for a hypothetical config).
     */
    public static boolean isNoodle(int id, boolean enabled) {
        if (!enabled || SpecialDimensionIds.isSpecial(id)) {
            return false;
        }
        return vote(id);
    }

    /**
     * The config-independent hash vote: {@code floorMod(mix64((long) id ^ SALT), ONE_IN) == 0}.
     *
     * <p>Raw on purpose: it does not check the switch and does not exclude the G-series ids. It is
     * the "is this id's hash a noodle hash" question, and {@link LinePlaneDimensions#vote(int)} uses
     * it to keep the two kinds structurally disjoint whatever the two config switches say.
     */
    public static boolean vote(int id) {
        return Math.floorMod(Seeds.mix64((long) id ^ SALT), ONE_IN) == 0;
    }

    /**
     * The noodle ids in {@code [fromInclusive, fromInclusive + count)}.
     *
     * <p>First ids in {@code 0..300}: {@code 89, 123, 169, 174, 194, 253, 266, 278, 287}.
     */
    public static List<Integer> ids(int fromInclusive, int count) {
        if (count <= 0) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>();
        long end = Math.min((long) fromInclusive + count, (long) Integer.MAX_VALUE + 1L);
        for (long id = fromInclusive; id < end; id++) {
            if (isNoodle((int) id)) {
                result.add((int) id);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Whether a random dimension uses the overworld dimension shape ({@link #MIN_Y}/{@link #HEIGHT}
     * /{@link #LOGICAL_HEIGHT}) instead of the floating family's End shape ({@code 0..255}).
     *
     * <p>Every random dimension uses the overworld shape except a {@code FLOATING} one that is
     * neither a noodle nor a line/plane dimension (see {@code DimensionTypeFactory}). Both special
     * kinds therefore keep {@code -64..319} even when their spec's {@code generatorType} is
     * {@code FLOATING}: their noise/geometry box is {@code -64..319} and the two must never desync.
     *
     * <p>M37: the predicate now covers <b>all</b> random kinds, so {@code DimensionTypeFactory} has a
     * single source of truth. Before M37 it only knew about the noodle kind, which meant a line/plane
     * id with {@code generatorType == FLOATING} would have received a 0..255 End type while its
     * geometry spans the whole build box.
     */
    public static boolean overworldShape(DimensionSpec spec) {
        return isNoodle(spec) || LinePlaneDimensions.isLinePlane(spec)
                || spec.generatorType() != DimensionSpec.GENERATOR_FLOATING;
    }

    /** {@code noodle=true}, for diagnostics and logs. */
    public static String describe(int id) {
        return "noodle=" + isNoodle(id);
    }
}
