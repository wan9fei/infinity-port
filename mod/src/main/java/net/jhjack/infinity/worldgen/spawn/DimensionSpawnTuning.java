package net.jhjack.infinity.worldgen.spawn;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The M41-B4 tuning keys of the <b>dimension-context spawn supplement</b> (owner: spawnfix-b).
 *
 * <p>Every key is registered through {@link TuningSupport#define} in the static block below, so the
 * first read appends the option (with its comment) to {@code config/infinity.properties} exactly
 * like the M39/M40 tuning keys do. {@link TuningSupport} memoises the values, so the hot
 * {@code ChunkGenerator#getMobsAt} path never touches the file.
 *
 * <h2>What the feature does</h2>
 *
 * <p>20w14's {@code _generated} spawn table is an id-seeded random draw of 0–3 entries from the 1.16
 * entity index space. A dimension whose terrain fluid is <b>water</b> can therefore be a real ocean
 * world without a single fish entry, and a lava-sea (nether-style) dimension usually lacks
 * {@code strider}. The supplement appends the missing <i>context-dependent</i> entries per
 * dimension (water body → fish + drowned, lava sea → strider), see
 * {@link DimensionSpawnFactory}.
 *
 * <h2>Defaults</h2>
 *
 * <p>All switches default to {@code true}: the M41-B4 user request is exactly "the water of a
 * nether-style dimension must have fish and drowned, the lava sea must have striders". Setting the
 * master switch to {@code false} reproduces the pre-M41-B4 spawn tables bit for bit, so the change
 * is A/B comparable without a rebuild.
 */
public final class DimensionSpawnTuning {

    private DimensionSpawnTuning() {}

    /** Master switch of the whole dimension-context supplement ({@code true} = on). */
    public static final String ENABLED = "dimensionSpawning.enabled";
    /** Append the water-body fish (cod/salmon/tropical_fish/pufferfish) to a water dimension. */
    public static final String WATER_FISH = "dimensionSpawning.waterFish";
    /** Append {@code drowned} to a water dimension (MONSTER, {@code IN_WATER} placement). */
    public static final String DROWNED = "dimensionSpawning.drowned";
    /** Append {@code strider} to a lava-sea dimension (CREATURE, {@code IN_LAVA} placement). */
    public static final String STRIDER = "dimensionSpawning.strider";
    /** Minimum sea depth (blocks) for a fluid layer to count as a real water/lava body. */
    public static final String MIN_SEA_DEPTH = "dimensionSpawning.minSeaDepth";

    /** Default of {@link #MIN_SEA_DEPTH}: 16 layers. */
    public static final int DEFAULT_MIN_SEA_DEPTH = 16;

    static {
        TuningSupport.define(ENABLED, "true",
                "append the dimension-context spawn entries (water body -> fish/drowned, "
                        + "lava sea -> strider) to a random dimension's spawn tables; "
                        + "false = pre-M41-B4 tables");
        TuningSupport.define(WATER_FISH, "true",
                "append cod/salmon/tropical_fish/pufferfish to a random dimension that has a "
                        + "water body (nether-style water sea, overworld-style sea, lush water)");
        TuningSupport.define(DROWNED, "true",
                "append drowned to a random dimension that has a water body (MONSTER, IN_WATER)");
        TuningSupport.define(STRIDER, "true",
                "append strider to a random dimension whose sea is lava (nether-style / overworld "
                        + "lava sea; CREATURE, IN_LAVA)");
        TuningSupport.define(MIN_SEA_DEPTH, Integer.toString(DEFAULT_MIN_SEA_DEPTH),
                "minimum sea depth (sea_level - min_y) for the sea to count as a water/lava body; "
                        + "the noodle/line-plane presets' technical 9-layer bottom sea is below it");
    }

    /** {@link #ENABLED}. */
    public static boolean enabled() {
        return TuningSupport.flag(ENABLED, true);
    }

    /** {@link #WATER_FISH}. */
    public static boolean waterFish() {
        return enabled() && TuningSupport.flag(WATER_FISH, true);
    }

    /** {@link #DROWNED}. */
    public static boolean drowned() {
        return enabled() && TuningSupport.flag(DROWNED, true);
    }

    /** {@link #STRIDER}. */
    public static boolean strider() {
        return enabled() && TuningSupport.flag(STRIDER, true);
    }

    /**
     * {@link #MIN_SEA_DEPTH}, clamped to {@code 0..320}.
     *
     * <p>{@code 0} makes every fluid layer (including the noodle preset's y = -64..-56 band) count
     * as a water body — useful for diagnostics, not for gameplay.
     */
    public static int minSeaDepth() {
        return TuningSupport.integer(MIN_SEA_DEPTH, DEFAULT_MIN_SEA_DEPTH, 0, 320);
    }
}
