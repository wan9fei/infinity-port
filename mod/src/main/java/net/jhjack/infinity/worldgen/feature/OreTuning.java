package net.jhjack.infinity.worldgen.feature;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.util.RandomSource;

/**
 * The {@code ore.*} tuning keys of the vanilla-shaped ore vein pass (owner: ore-dev).
 *
 * <h2>Defaults, and why they are not the pre-change constants</h2>
 * This pass is a deliberate behaviour change requested by the user on 2026-11-24 ("the clusters are
 * always 3×3×3 / a 3×3 plane / a cube with missing corners, and the ores are never replaced by random
 * blocks"), so unlike {@code PlanTuning} the defaults are <b>not</b> the old values:
 *
 * <ul>
 *   <li>{@code ore.veinModel=vanilla} — the new {@link VanillaShapeOreFeature} (vanilla
 *       {@code OreFeature} ellipsoid chain). {@code legacy} restores {@link RandomOreFeature} (the
 *       squashed sphere) as a documented fallback.</li>
 *   <li>{@code ore.size.min/max = 4..20} and {@code ore.size.profiles} — the vanilla size tiers
 *       ({@code 4} diamond_small/iron_small, {@code 8} redstone/diamond_medium,
 *       {@code 9} iron/gold, {@code 10} copper_small, {@code 12} diamond_large,
 *       {@code 17} coal, {@code 20} copper_large). Weighted, so a player sees small, medium and large
 *       veins in the same dimension; the weighted mix is 1 small / 11 medium / 4 large out of 16.</li>
 *   <li>{@code ore.placements.min/max = 12..24} — unchanged from the old pass (vanilla coal is 20
 *       placements per chunk).</li>
 *   <li>{@code ore.depth.min/max = 12..60} — deeper than the old 4..40: the biggest vanilla vein has a
 *       radius of 2 and a 5-block bounding box, so a 4-block depth could still touch the surface;
 *       12 blocks below the column surface keeps every large vein inside the rock of a surface,
 *       caves and floating dimension alike (the placement is surface-relative, see
 *       {@link SurfaceRelativeY}).</li>
 *   <li>{@code ore.maxBlocksPerChunk=768} — a hard per-chunk write budget (see
 *       {@link VanillaShapeOreFeature#place}); 0 means unlimited.</li>
 *   <li>{@code ore.pool=ground} — every vein block is drawn from the dimension's own ground palette
 *       (which also contains nine ore blocks), so the result is "the dimension's rock, mined and
 *       refilled with random materials" rather than a vein of real ores.</li>
 *   <li>{@code ore.scope=per_block} — each written block is an independent draw, so one vein is
 *       multi-coloured like a 20w14 random block vein. {@code per_vein} makes it single-coloured.</li>
 *   <li>{@code ore.replacement.chance=1.0} — 100 % of the vein blocks are replacements. Lower values
 *       fill the remaining share with a real ore from {@link OrePalette#POOL}, which is the "mix of
 *       random blocks and real ores" flavour; 0.0 is the old "all real ores" behaviour.</li>
 *   <li>{@code ore.replacement.dyedChance=0.0} — the share of replacements that come from the eight
 *       {@code ColoredBlocks} families (16 colours each) instead of the pool; 0 keeps the pool
 *       semantics exact, 1 makes every replacement a dyed block.</li>
 *   <li>{@code ore.discardOnAirExposure=0.0} — vanilla's {@code discard_chance_on_air_exposure};
 *       off, because a random dimension is very cave-heavy and 1.0 would stud every cave wall with
 *       ore. A value in (0,1) is vanilla's random per-candidate air check.</li>
 * </ul>
 *
 * <h2>Where the values are read</h2>
 * {@link VanillaShapeOreFeature#fromTuning()} resolves every key once and stores the result in the
 * feature record; {@link OrePalette#orePlacement()} reads the placement keys when it builds the
 * {@code PlacedFeature} (once per generated biome, not per chunk). Nothing in the per-block loop
 * reads a tuning key or the config file.
 */
public final class OreTuning {

    private OreTuning() {}

    // ---------------------------------------------------------------------------------------
    // Keys
    // ---------------------------------------------------------------------------------------

    /** {@code vanilla} (default) or {@code legacy}; see {@link VeinModel}. */
    public static final String VEIN_MODEL_KEY = "ore.veinModel";

    /** Smallest vein size the weighted profile may produce / the fallback uniform band. */
    public static final String SIZE_MIN_KEY = "ore.size.min";

    /** Largest vein size the weighted profile may produce / the fallback uniform band. */
    public static final String SIZE_MAX_KEY = "ore.size.max";

    /** Weighted vanilla size profile, {@code size:weight,size:weight,...}. */
    public static final String SIZE_PROFILES_KEY = "ore.size.profiles";

    /** Fewest ore placements attempted per chunk. */
    public static final String PLACEMENTS_MIN_KEY = "ore.placements.min";

    /** Most ore placements attempted per chunk. */
    public static final String PLACEMENTS_MAX_KEY = "ore.placements.max";

    /** Shallowest depth of a vein origin below the column's own surface. */
    public static final String DEPTH_MIN_KEY = "ore.depth.min";

    /** Deepest depth of a vein origin below the column's own surface. */
    public static final String DEPTH_MAX_KEY = "ore.depth.max";

    /** Per-chunk write budget of the vanilla-shaped pass; 0 = unlimited. */
    public static final String MAX_BLOCKS_PER_CHUNK_KEY = "ore.maxBlocksPerChunk";

    /** {@code ground} (default), {@code safe} or {@code ore}; see {@link OrePool.Kind}. */
    public static final String POOL_KEY = "ore.pool";

    /** {@code per_block} (default) or {@code per_vein}; see {@link OrePool.Scope}. */
    public static final String SCOPE_KEY = "ore.scope";

    /** Probability that a written block is a pool replacement instead of a real ore, 0..1. */
    public static final String REPLACEMENT_CHANCE_KEY = "ore.replacement.chance";

    /** Probability that a replacement is a dyed {@code ColoredBlocks} block, 0..1. */
    public static final String DYED_CHANCE_KEY = "ore.replacement.dyedChance";

    /** Vanilla {@code discard_chance_on_air_exposure}, 0..1. */
    public static final String DISCARD_ON_AIR_EXPOSURE_KEY = "ore.discardOnAirExposure";

    // ---------------------------------------------------------------------------------------
    // Defaults
    // ---------------------------------------------------------------------------------------

    /** Default {@code ore.veinModel}: the new vanilla-shaped pass runs. */
    public static final VeinModel DEFAULT_VEIN_MODEL = VeinModel.VANILLA;
    /** Default {@code ore.size.min}: vanilla's smallest ordinary ore vein (diamond_small/iron_small). */
    public static final int DEFAULT_SIZE_MIN = 4;
    /** Default {@code ore.size.max}: vanilla's largest ordinary ore vein (copper_large). */
    public static final int DEFAULT_SIZE_MAX = 20;
    /**
     * Default {@code ore.size.profiles}: the vanilla size tiers, weighted.
     *
     * <p>{@code 4} ×1, {@code 8}/{@code 9}/{@code 10}/{@code 12} ×11 together, {@code 17}/{@code 20}
     * ×4 together. That is the "small, medium and large veins in one dimension" requirement: about
     * 6 % of the veins are tiny (4), 69 % are the 8..12 band and 25 % are the big 17/20 band.
     */
    public static final String DEFAULT_SIZE_PROFILES = "4:1,8:3,9:3,10:2,12:3,17:2,20:2";
    /** Default {@code ore.placements.min}, unchanged from the old pass. */
    public static final int DEFAULT_PLACEMENTS_MIN = 12;
    /** Default {@code ore.placements.max}, unchanged from the old pass. */
    public static final int DEFAULT_PLACEMENTS_MAX = 24;
    /** Default {@code ore.depth.min}: deep enough that a size-20 vein cannot touch the surface. */
    public static final int DEFAULT_DEPTH_MIN = 12;
    /** Default {@code ore.depth.max}: still inside the rock of every preset. */
    public static final int DEFAULT_DEPTH_MAX = 60;
    /** Default {@code ore.maxBlocksPerChunk}: 768 blocks is far above the observed vanilla output. */
    public static final int DEFAULT_MAX_BLOCKS_PER_CHUNK = 768;
    /** Default {@code ore.pool}: the dimension's own ground palette. */
    public static final OrePool.Kind DEFAULT_POOL = OrePool.Kind.GROUND;
    /** Default {@code ore.scope}: every block is an independent random draw. */
    public static final OrePool.Scope DEFAULT_SCOPE = OrePool.Scope.PER_BLOCK;
    /** Default {@code ore.replacement.chance}: all veins are random-block veins. */
    public static final double DEFAULT_REPLACEMENT_CHANCE = 1.0;
    /** Default {@code ore.replacement.dyedChance}: no extra dyed blocks. */
    public static final double DEFAULT_DYED_CHANCE = 0.0;
    /** Default {@code ore.discardOnAirExposure}: vanilla's default (0 = the check is skipped). */
    public static final double DEFAULT_DISCARD_ON_AIR_EXPOSURE = 0.0;

    static {
        TuningSupport.define(VEIN_MODEL_KEY, DEFAULT_VEIN_MODEL.id(),
                "ore vein model: vanilla (OreFeature ellipsoid chain, default) or legacy "
                        + "(the old squashed sphere)");
        TuningSupport.define(SIZE_MIN_KEY, Integer.toString(DEFAULT_SIZE_MIN),
                "smallest vein size of the weighted profile (vanilla sizes: 4, 8, 9, 10, 12, 17, 20)");
        TuningSupport.define(SIZE_MAX_KEY, Integer.toString(DEFAULT_SIZE_MAX),
                "largest vein size of the weighted profile");
        TuningSupport.define(SIZE_PROFILES_KEY, DEFAULT_SIZE_PROFILES,
                "weighted vein size profile as size:weight pairs; sizes outside size.min..size.max "
                        + "are dropped");
        TuningSupport.define(PLACEMENTS_MIN_KEY, Integer.toString(DEFAULT_PLACEMENTS_MIN),
                "fewest ore placements attempted per chunk");
        TuningSupport.define(PLACEMENTS_MAX_KEY, Integer.toString(DEFAULT_PLACEMENTS_MAX),
                "most ore placements attempted per chunk");
        TuningSupport.define(DEPTH_MIN_KEY, Integer.toString(DEFAULT_DEPTH_MIN),
                "shallowest vein origin, in blocks below the column's own surface");
        TuningSupport.define(DEPTH_MAX_KEY, Integer.toString(DEFAULT_DEPTH_MAX),
                "deepest vein origin, in blocks below the column's own surface");
        TuningSupport.define(MAX_BLOCKS_PER_CHUNK_KEY, Integer.toString(DEFAULT_MAX_BLOCKS_PER_CHUNK),
                "hard cap on ore blocks written per chunk by the vanilla-shaped pass (0 = unlimited)");
        TuningSupport.define(POOL_KEY, DEFAULT_POOL.id(),
                "ore replacement pool: ground (dimension terrain palette, default), safe "
                        + "(20w14 decorative palette) or ore (16 real ores)");
        TuningSupport.define(SCOPE_KEY, DEFAULT_SCOPE.id(),
                "ore replacement scope: per_block (each block drawn independently, default) or "
                        + "per_vein (one colour per vein)");
        TuningSupport.define(REPLACEMENT_CHANCE_KEY, "1.0",
                "probability that a vein block is a random pool block; the rest is a real ore");
        TuningSupport.define(DYED_CHANCE_KEY, "0.0",
                "probability that a replacement is one of the 8 coloured families (16 colours each)");
        TuningSupport.define(DISCARD_ON_AIR_EXPOSURE_KEY, "0.0",
                "vanilla discard_chance_on_air_exposure: probability that an ore block touching air "
                        + "is dropped");
    }

    /** Which implementation draws the veins; {@code ore.veinModel}. */
    public enum VeinModel {

        /** The new vanilla-shape pass: {@link VanillaShapeOreFeature}. Default. */
        VANILLA("vanilla"),

        /** The old fallback: {@link RandomOreFeature}'s squashed sphere. */
        LEGACY("legacy");

        private final String id;

        VeinModel(String id) {
            this.id = id;
        }

        /** The config spelling: {@code vanilla} or {@code legacy}. */
        public String id() {
            return this.id;
        }

        /** @throws IllegalArgumentException for an unknown name */
        public static VeinModel of(String name) {
            if (name != null) {
                String flat = name.strip().toLowerCase(java.util.Locale.ROOT);
                for (VeinModel model : values()) {
                    if (model.id.equals(flat)) {
                        return model;
                    }
                }
            }
            throw new IllegalArgumentException("unknown ore vein model '" + name
                    + "'; expected vanilla or legacy");
        }

        /** Like {@link #of} but returns {@link #DEFAULT_VEIN_MODEL} for an unknown name. */
        public static VeinModel ofOrDefault(String name) {
            try {
                return of(name);
            } catch (IllegalArgumentException e) {
                return DEFAULT_VEIN_MODEL;
            }
        }
    }

    /**
     * The resolved size distribution: the {@code min/max} band plus the parsed weighted profile.
     *
     * <p>{@link #draw(RandomSource)} consumes exactly one {@code nextInt} — of the weight sum for a
     * weighted profile, of the band width for a uniform one — so the feature's RNG stream is as
     * predictable as the old pass's was.
     *
     * @param sizes   the weighted candidate sizes, empty for a uniform band
     * @param weights the matching weights, all {@code >= 1}
     */
    public record SizePlan(int minSize, int maxSize, List<Integer> sizes, List<Integer> weights) {

        public SizePlan {
            if (minSize < 1 || maxSize < minSize) {
                throw new IllegalArgumentException("invalid size band " + minSize + ".." + maxSize);
            }
            sizes = List.copyOf(sizes == null ? List.of() : sizes);
            weights = List.copyOf(weights == null ? List.of() : weights);
            if (sizes.size() != weights.size()) {
                throw new IllegalArgumentException("" + sizes.size() + " sizes but "
                        + weights.size() + " weights");
            }
        }

        /** Draws one vanilla size. */
        public int draw(RandomSource random) {
            if (this.sizes.isEmpty()) {
                return this.minSize + random.nextInt(this.maxSize - this.minSize + 1);
            }
            int total = 0;
            for (int weight : this.weights) {
                total += weight;
            }
            int roll = random.nextInt(total);
            for (int i = 0; i < this.sizes.size(); i++) {
                roll -= this.weights.get(i);
                if (roll < 0) {
                    return this.sizes.get(i);
                }
            }
            return this.sizes.get(this.sizes.size() - 1);
        }

        /** True when the default band is a uniform draw instead of a weighted profile. */
        public boolean uniform() {
            return this.sizes.isEmpty();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Readers
    // ---------------------------------------------------------------------------------------

    /** {@code ore.veinModel}; an unknown value falls back to {@code vanilla}. */
    public static VeinModel veinModel() {
        return VeinModel.ofOrDefault(TuningSupport.text(VEIN_MODEL_KEY, DEFAULT_VEIN_MODEL.id()));
    }

    /** {@code ore.size.min/max} repaired to {@code min <= max}, plus the parsed profile. */
    public static SizePlan sizePlan() {
        int[] band = TuningSupport.integerRange(SIZE_MIN_KEY, DEFAULT_SIZE_MIN,
                SIZE_MAX_KEY, DEFAULT_SIZE_MAX, 1, 64);
        List<Integer> sizes = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        parseProfile(TuningSupport.text(SIZE_PROFILES_KEY, DEFAULT_SIZE_PROFILES), band, sizes,
                weights);
        return new SizePlan(band[0], band[1], sizes, weights);
    }

    /** {@code ore.placements.min/max} repaired to {@code min <= max}. */
    public static int[] placements() {
        return TuningSupport.integerRange(PLACEMENTS_MIN_KEY, DEFAULT_PLACEMENTS_MIN,
                PLACEMENTS_MAX_KEY, DEFAULT_PLACEMENTS_MAX, 0, 64);
    }

    /** {@code ore.depth.min/max} repaired to {@code min <= max}. */
    public static int[] depths() {
        return TuningSupport.integerRange(DEPTH_MIN_KEY, DEFAULT_DEPTH_MIN,
                DEPTH_MAX_KEY, DEFAULT_DEPTH_MAX, 0, 256);
    }

    /** {@code ore.maxBlocksPerChunk}; 0 means unlimited. */
    public static int maxBlocksPerChunk() {
        return TuningSupport.integer(MAX_BLOCKS_PER_CHUNK_KEY, DEFAULT_MAX_BLOCKS_PER_CHUNK,
                0, 1 << 16);
    }

    /** {@code ore.pool}; an unknown value falls back to {@code ground}. */
    public static OrePool.Kind pool() {
        return OrePool.Kind.ofOrDefault(TuningSupport.text(POOL_KEY, DEFAULT_POOL.id()),
                DEFAULT_POOL);
    }

    /** {@code ore.scope}; an unknown value falls back to {@code per_block}. */
    public static OrePool.Scope scope() {
        return OrePool.Scope.ofOrDefault(TuningSupport.text(SCOPE_KEY, DEFAULT_SCOPE.id()),
                DEFAULT_SCOPE);
    }

    /** {@code ore.replacement.chance}, clamped to 0..1. */
    public static double replacementChance() {
        return TuningSupport.decimal(REPLACEMENT_CHANCE_KEY, DEFAULT_REPLACEMENT_CHANCE, 0.0, 1.0);
    }

    /** {@code ore.replacement.dyedChance}, clamped to 0..1. */
    public static double dyedChance() {
        return TuningSupport.decimal(DYED_CHANCE_KEY, DEFAULT_DYED_CHANCE, 0.0, 1.0);
    }

    /** {@code ore.discardOnAirExposure}, clamped to 0..1. */
    public static double discardOnAirExposure() {
        return TuningSupport.decimal(DISCARD_ON_AIR_EXPOSURE_KEY, DEFAULT_DISCARD_ON_AIR_EXPOSURE,
                0.0, 1.0);
    }

    // ---------------------------------------------------------------------------------------
    // Profile parsing
    // ---------------------------------------------------------------------------------------

    /**
     * Parses {@code "4:1,8:3,..."} into the two lists, dropping sizes outside {@code band}.
     *
     * <p>Semantics: a bare {@code 8} is weight 1; a malformed token or a size outside the band is
     * dropped with a warning; a non-positive weight is treated as 1. If nothing survives the band,
     * the lists stay empty and {@link SizePlan#draw} falls back to the uniform band, so an
     * over-restrictive profile degrades to "any value in 8..20" instead of producing no veins.
     */
    private static void parseProfile(String csv, int[] band, List<Integer> sizes,
                                     List<Integer> weights) {
        if (csv == null || csv.isBlank()) {
            return;
        }
        for (String rawToken : csv.split(",")) {
            String token = rawToken.strip();
            if (token.isEmpty()) {
                continue;
            }
            String[] parts = token.split(":", 2);
            int size;
            int weight = 1;
            try {
                size = Integer.parseInt(parts[0].strip());
                if (parts.length > 1 && !parts[1].isBlank()) {
                    weight = Integer.parseInt(parts[1].strip());
                }
            } catch (NumberFormatException e) {
                warn("ore.size.profiles token '" + token + "' is not an int:int pair; dropping it");
                continue;
            }
            if (size < band[0] || size > band[1]) {
                warn("ore.size.profiles size " + size + " is outside the band " + band[0] + ".."
                        + band[1] + "; dropping it");
                continue;
            }
            if (weight <= 0) {
                warn("ore.size.profiles weight " + weight + " for size " + size
                        + " is not positive; using 1");
                weight = 1;
            }
            if (sizes.size() >= 32) {
                warn("ore.size.profiles has more than 32 entries; ignoring the rest");
                break;
            }
            sizes.add(size);
            weights.add(weight);
        }
    }

    private static void warn(String message) {
        try {
            LOG.log(System.Logger.Level.WARNING, "[infinity] " + message);
        } catch (Throwable ignored) {
            // A unit test JVM without a logging backend must not fail on a config warning.
        }
    }

    private static final System.Logger LOG = System.getLogger("infinity.ore");
}
