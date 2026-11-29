package net.jhjack.infinity.worldgen.structure;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;

/**
 * The {@code packed.*} tuning keys of the M40 packed-void sample dimension (owner: packed-dev).
 *
 * <p>Every key is registered through {@link TuningSupport#define} in the static block below, so the
 * first read appends the option (with its comment) to {@code config/infinity.properties}. Values are
 * memoised by {@link TuningSupport}, i.e. safe to read from worldgen paths (the only per-chunk read is
 * {@link #enabled()}).
 *
 * <h2>Why the keys live in a new class instead of {@code InfinityConfig}</h2>
 *
 * <p>{@code InfinityConfig} is the 160 KB legacy config class owned by other modules. The M39
 * convention (see {@code PlanTuning}) is one tuning class per area; packed is its own area, and
 * {@code PlanTuning} only gets the two <b>kind</b> keys ({@code plan.packed.oneIn},
 * {@code plan.weight.packed}).
 *
 * <h2>Default = nothing</h2>
 *
 * <p>No key here is read on a default-config path: the kind itself is off (weight 0), so a packed
 * dimension never exists, and these getters only run when the gameplay module turns it on. The
 * defaults describe the intended packed look: a 4/2 chunk lattice (1/16 candidates), up to 10 copies
 * of the structure stacked from {@code minY+8} to {@code maxY-8} with an 8-block overlap.
 *
 * <h2>Retired knob</h2>
 *
 * <p>{@code packed.virtualPadding} (the design's optional "move the jigsaw world bottom down" trick)
 * is <b>not</b> implemented: the lead decided the bottom-room truncation of
 * {@code dimension_padding} is acceptable, and a virtual {@code LevelHeightAccessor} would need an
 * extra class plus boundary reasoning for a purely cosmetic gain.
 */
public final class PackedTuning {

    private static final String PACKED_ENABLED = "packed.enabled";
    private static final String PACKED_STRUCTURE_POOL = "packed.structurePool";
    private static final String PACKED_SPACING = "packed.spacing";
    private static final String PACKED_SEPARATION = "packed.separation";
    private static final String PACKED_COPIES = "packed.copies";
    private static final String PACKED_MAX_COPIES = "packed.maxCopies";
    private static final String PACKED_OVERLAP = "packed.overlap";
    private static final String PACKED_HEIGHT_MARGIN = "packed.heightMargin";
    private static final String PACKED_MAX_PIECES = "packed.maxPieces";
    private static final String PACKED_SALT = "packed.salt";
    private static final String PACKED_MAX_DIMENSIONS = "packed.maxDimensions";

    /** M42-D: strip the heavy ticking block entities of the decorative upper copies (default on). */
    private static final String PACKED_STRIP_HEAVY = "packed.stripHeavy";

    /** M42-D: the copy generation mode ({@code a2} clone, the M40 default; {@code a1} regenerate). */
    private static final String PACKED_COPY_MODE = "packed.copyMode";

    /** Packed worldgen-mob spatial thinning divisor ({@code 1..256}; {@code 1} disables thinning). */
    private static final String PACKED_WORLDGEN_MOB_ONE_IN = "packed.worldGenMobOneIn";

    /**
     * M42-D+: the structures that get their own {@code packed.<token>.*} override keys.
     *
     * <p>They match the shipped {@code packed.structurePool}. The list is deliberately fixed
     * (rather than derived from the live {@code packed.structurePool}) so the config file keeps a
     * stable option set: a data pack that adds another structure still uses the global values, and
     * a per-structure key never disappears from the config when the pool temporarily names another
     * id.
     */
    private static final List<String> PER_STRUCTURE_TOKENS = List.of(
            "trial_chambers", "mineshaft", "stronghold",
            "fortress", "bastion_remnant", "ancient_city",
            "end_city", "mansion", "monument");

    /** The per-structure keys are {@code packed.<token>.<suffix>}; declared once at class init. */
    private static final String[] PER_STRUCTURE_SUFFIXES = {
            "copies", "maxCopies", "overlap", "maxPieces", "spacing", "stripHeavy", "copyMode"};

    /** Global default of {@code packed.copyMode}: A2 clone (measured 10-20x cheaper first build). */
    public static final PackedTesting.CopyMode DEFAULT_COPY_MODE = PackedTesting.CopyMode.CLONE;

    /** Global default of {@code packed.stripHeavy}: the M42-D trial-chambers MSPT fix is on. */
    public static final boolean DEFAULT_STRIP_HEAVY = true;

    /** Default {@code packed.worldGenMobOneIn}: keep 1 in 48 worldgen mobs when {@code stripHeavy} is on. */
    public static final int DEFAULT_WORLDGEN_MOB_ONE_IN = PackedTesting.DEFAULT_WORLDGEN_MOB_ONE_IN;


    /** Default {@code packed.spacing}: one candidate per 4x4 chunk region (1/16 chunks). */
    public static final int DEFAULT_SPACING = 4;

    /** Default {@code packed.separation}: the inner 2x2 of a 4x4 region, so linear spread is allowed. */
    public static final int DEFAULT_SEPARATION = 2;

    /** Default {@code packed.copies}: 0 = automatic ({@code span/usable} decides, capped by maxCopies). */
    public static final int DEFAULT_COPIES = 0;

    /**
     * Default {@code packed.maxCopies}: measured reality (see {@code 101-m40-packed-void-impl.md}).
     *
     * <p>The design estimated 10 copies from a 100-piece structure. Measured: a trial-chambers copy
     * has a 39-68 block vertical span and ~230 pieces, so with the default 8-block overlap the auto
     * count needs 8-12 copies to reach {@code maxY-10}; a mineshaft copy is small and needs up to
     * ~16. 16 is therefore the cap that makes all three default-pool structures span the full box.
     */
    public static final int DEFAULT_MAX_COPIES = 16;

    /** Default {@code packed.overlap}: consecutive copies share eight y layers ("重叠交错"). */
    public static final int DEFAULT_OVERLAP = 8;

    /**
     * Default {@code packed.heightMargin}: eight blocks of clearance. The bottom layer of the world
     * is not writable ({@code ChunkGenerator#getWritableArea} starts at {@code minY + 1}) and the top
     * leaves room for the arrival/portal search.
     */
    public static final int DEFAULT_HEIGHT_MARGIN = 8;

    /** Default {@code packed.maxPieces}: the hard per-start piece budget (chunk NBT protection). */
    public static final int DEFAULT_MAX_PIECES = PackedMath.DEFAULT_MAX_PIECES;

    /** Default {@code packed.salt}: ASCII {@code "PACK"}, the horizontal lattice salt. */
    public static final int DEFAULT_SALT = 0x5041434B;

    /** Default {@code packed.maxDimensions}: cap on registered packed dimensions per server. */
    public static final int DEFAULT_MAX_DIMENSIONS = 64;

    static {
        TuningSupport.define(PACKED_ENABLED, "true",
                "M40: master switch of the packed-void mechanism. false = registration still happens"
                        + " (so old chunks keep resolving their structure key) but findGenerationPoint"
                        + " always returns empty, i.e. every packed dimension degrades to a pure void.");
        TuningSupport.define(PACKED_STRUCTURE_POOL, PackedMath.DEFAULT_POOL,
                "M40: comma separated candidate structure ids of a packed dimension; the dimension id"
                        + " deterministically picks ONE of them, so a packed dimension has a single"
                        + " structure type. Pool order is part of the mapping for UNVISITED ids"
                        + " (visited ids keep the persisted plan's choice). Unknown ids are skipped"
                        + " with a WARN and the dimension degrades to a pure void.");
        TuningSupport.define(PACKED_SPACING, Integer.toString(DEFAULT_SPACING),
                "M40: RandomSpreadStructurePlacement spacing (chunks) of the packed structure lattice."
                        + " spacing 4 = one candidate chunk per 4x4 chunk region (1/16).");
        TuningSupport.define(PACKED_SEPARATION, Integer.toString(DEFAULT_SEPARATION),
                "M40: placement separation (chunks), repaired to 0..spacing-1. 2 with spacing 4 keeps"
                        + " the candidates in the inner 2x2 of each region.");
        TuningSupport.define(PACKED_COPIES, Integer.toString(DEFAULT_COPIES),
                "M40: how many copies of the structure are stacked per start; 0 = auto (computed from"
                        + " the structure's vertical span and the usable height window, capped by"
                        + " packed.maxCopies).");
        TuningSupport.define(PACKED_MAX_COPIES, Integer.toString(DEFAULT_MAX_COPIES),
                "M40: hard cap of copies (auto and explicit), 1..32.");
        TuningSupport.define(PACKED_OVERLAP, Integer.toString(DEFAULT_OVERLAP),
                "M40: vertical overlap in blocks between two consecutive copies. The stride is"
                        + " span-overlap, so a bigger overlap packs the copies tighter.");
        TuningSupport.define(PACKED_HEIGHT_MARGIN, Integer.toString(DEFAULT_HEIGHT_MARGIN),
                "M40: free blocks kept below minY and above maxY; the first copy starts at"
                        + " minY+heightMargin.");
        TuningSupport.define(PACKED_MAX_PIECES, Integer.toString(DEFAULT_MAX_PIECES),
                "M40: hard budget of pieces per packed start (all copies together). copies is reduced"
                        + " until the total stays inside this budget; this is what keeps the chunk NBT"
                        + " bounded (about 80-160 bytes per piece).");
        TuningSupport.define(PACKED_SALT, Integer.toString(DEFAULT_SALT),
                "M40: salt of the packed structure lattice (RandomSpreadStructurePlacement).");
        TuningSupport.define(PACKED_MAX_DIMENSIONS, Integer.toString(DEFAULT_MAX_DIMENSIONS),
                "M40: maximum number of packed dimensions registered per server. Every registration"
                        + " adds one structure + one structure set to the dynamic registries; beyond"
                        + " this cap the dimension degrades to a pure void with a WARN.");
        TuningSupport.define(PACKED_STRIP_HEAVY, Boolean.toString(DEFAULT_STRIP_HEAVY),
                "M42-D: replace the heavy ticking block entities (trial_spawner/vault/mob_spawner) of"
                        + " the decorative upper copies (all copies above the playable copy 0) with a"
                        + " non-ticking block. The vertical stack itself is unchanged; this only removes"
                        + " the per-tick cost that made the trial-chambers packed dimensions trip the"
                        + " performance guard. false = the old (all copies live) behaviour.");
        TuningSupport.define(PACKED_COPY_MODE, DEFAULT_COPY_MODE.token(),
                "M42-D: how the copies above copy 0 are produced. a2 (default) = one NBT snapshot of"
                        + " copy 0 cloned per copy (the M40 default, 10-20x cheaper first build); a1 ="
                        + " every copy is a fresh delegate generation with its own seed (different"
                        + " layout per copy, fixes the vertical period repetition of a cloned stronghold"
                        + " but costs a full jigsaw generation per copy). Override per structure with"
                        + " packed.<structure>.copyMode.");
        TuningSupport.define(PACKED_WORLDGEN_MOB_ONE_IN, Integer.toString(DEFAULT_WORLDGEN_MOB_ONE_IN),
                "In packed dimensions with stripHeavy=true, keep 1 in N structure-placed worldgen"
                        + " Mob entities (non-mob entities like item frames and chest minecarts are"
                        + " never dropped; 1 disables thinning).");
        definePerStructureKeys();
    }

    /** M42-D: the {@code packed.<token>.<suffix>} keys of the three shipped pool structures. */
    private static void definePerStructureKeys() {
        for (String token : PER_STRUCTURE_TOKENS) {
            TuningSupport.define(perStructureKey(token, "copies"), "-1",
                    "M42-D: per-structure override of packed.copies (-1 = inherit the global value)."
                            + " Use a smaller explicit count to cut the trial-chambers generation/tick"
                            + " cost; coverageStride still fills the column from minY+margin to"
                            + " maxY-margin (with gaps instead of the 8-block overlap).");
            TuningSupport.define(perStructureKey(token, "maxCopies"), "-1",
                    "M42-D: per-structure override of packed.maxCopies (-1 = inherit).");
            TuningSupport.define(perStructureKey(token, "overlap"), "-1",
                    "M42-D: per-structure override of packed.overlap in blocks (-1 = inherit).");
            TuningSupport.define(perStructureKey(token, "maxPieces"), "0",
                    "M42-D: per-structure override of packed.maxPieces (0 = inherit). This is the main"
                            + " lever for the trial-chambers cost: every piece is both generated NBT"
                            + " and placed as blocks in the chunks of the column footprint.");
            TuningSupport.define(perStructureKey(token, "spacing"), "0",
                    "M42-D: per-structure override of packed.spacing (0 = inherit). It also decides the"
                            + " candidate-chunk density of a packed dimension; a larger value means"
                            + " fewer, farther-apart columns. Only read when a packed set is registered"
                            + " (a changed value affects newly registered dimensions, i.e. new ids).");
            TuningSupport.define(perStructureKey(token, "stripHeavy"), "inherit",
                    "M42-D: per-structure override of packed.stripHeavy (inherit/true/false). Turning"
                            + " it off for trial_chambers restores the pre-fix all-copies-live look.");
            TuningSupport.define(perStructureKey(token, "copyMode"), copyModeDefault(token),
                    "M42-D: per-structure override of packed.copyMode (inherit/a1/a2). The shipped"
                            + " default is a1 for stronghold (the M42-D measurement: +23% first build,"
                            + " same steady tick cost, and it removes the identical-copy vertical"
                            + " period) and inherit (= the global a2 clone) for the other structures.");
        }
    }

    /** The config key of one per-structure override: {@code packed.<token>.<suffix>}. */
    public static String perStructureKey(String token, String suffix) {
        return "packed." + token + "." + suffix;
    }

    /**
     * The shipped per-structure {@code copyMode} default: {@code a1} for the stronghold.
     *
     * <p>M42-D finding: the stronghold is the only default-pool structure whose copies are
     * recognisably identical (the fourth play-test saw the same floor repeated every vertical
     * period); A1 costs +75 ms first build in the test dimension (402 ms vs 327 ms, far below the
     * 15 s gate) and has the same steady tick cost, so it is the cheaper visual fix than a config
     * knob the user would have to know about. Every other structure keeps the global A2 clone.
     */
    static String copyModeDefault(String token) {
        return "stronghold".equals(token) ? PackedTesting.CopyMode.REGENERATE.token() : "inherit";
    }

    /** True for a token that has per-structure override keys in this build. */
    public static boolean hasPerStructureKeys(String structureId) {
        return PER_STRUCTURE_TOKENS.contains(PackedTesting.structureToken(structureId));
    }


    private PackedTuning() {}

    /** {@code packed.enabled} (default true): false = the mechanism generates nothing. */
    public static boolean enabled() {
        return TuningSupport.flag(PACKED_ENABLED, true);
    }

    /** The parsed {@code packed.structurePool}; never null, {@code ""} when empty. */
    public static List<String> structurePool() {
        return PackedMath.parsePool(TuningSupport.text(PACKED_STRUCTURE_POOL, PackedMath.DEFAULT_POOL));
    }

    public static int spacing() {
        return TuningSupport.integer(PACKED_SPACING, DEFAULT_SPACING, 1, 64);
    }

    /** The repaired separation ({@code 0..spacing-1}); always a legal placement. */
    public static int separation() {
        int spacing = spacing();
        int raw = TuningSupport.integer(PACKED_SEPARATION, DEFAULT_SEPARATION, 0, 63);
        int repaired = PackedMath.clampSeparation(spacing, raw);
        if (repaired != raw) {
            if (SEPARATION_WARNED.compareAndSet(false, true)) {
                net.jhjack.infinity.InfinityMod.LOGGER.warn("[packed] packed.separation={} is not"
                        + " legal for packed.spacing={} (separation must be < spacing); using {}",
                        raw, spacing, repaired);
            }
        }
        return repaired;
    }

    /** Logged once when the separation had to be repaired. */
    private static final java.util.concurrent.atomic.AtomicBoolean SEPARATION_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    public static int copies() {
        return TuningSupport.integer(PACKED_COPIES, DEFAULT_COPIES, 0, PackedMath.MAX_COPIES_HARD_CAP);
    }

    public static int maxCopies() {
        return TuningSupport.integer(PACKED_MAX_COPIES, DEFAULT_MAX_COPIES, 1,
                PackedMath.MAX_COPIES_HARD_CAP);
    }

    public static int overlap() {
        return TuningSupport.integer(PACKED_OVERLAP, DEFAULT_OVERLAP, 0, 64);
    }

    public static int heightMargin() {
        return TuningSupport.integer(PACKED_HEIGHT_MARGIN, DEFAULT_HEIGHT_MARGIN, 0, 64);
    }

    public static int maxPieces() {
        return TuningSupport.integer(PACKED_MAX_PIECES, DEFAULT_MAX_PIECES, 32, 4096);
    }

    public static int salt() {
        return TuningSupport.integer(PACKED_SALT, DEFAULT_SALT, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    public static int maxDimensions() {
        return TuningSupport.integer(PACKED_MAX_DIMENSIONS, DEFAULT_MAX_DIMENSIONS, 0, 1024);
    }

    // ---------------------------------------------------------------------------------------
    // M42-D per-structure parameters
    // ---------------------------------------------------------------------------------------

    /** {@code packed.stripHeavy} (default true): strip the heavy tickers of the upper copies. */
    public static boolean stripHeavy() {
        return TuningSupport.flag(PACKED_STRIP_HEAVY, DEFAULT_STRIP_HEAVY);
    }

    /** {@code packed.worldGenMobOneIn} (default 48, range 1..256): keep 1 in N worldgen mobs. */
    public static int worldGenMobOneIn() {
        return TuningSupport.integer(PACKED_WORLDGEN_MOB_ONE_IN, DEFAULT_WORLDGEN_MOB_ONE_IN, 1, 256);
    }

    /** The global {@code packed.copyMode}; an unknown token warns once and falls back to {@code a2}. */
    public static PackedTesting.CopyMode copyMode() {
        String raw = TuningSupport.text(PACKED_COPY_MODE, DEFAULT_COPY_MODE.token());
        PackedTesting.CopyMode parsed = PackedTesting.CopyMode.parse(raw);
        if (parsed == null) {
            if (COPY_MODE_WARNED.compareAndSet(false, true)) {
                net.jhjack.infinity.InfinityMod.LOGGER.warn("[packed] packed.copyMode='{}' is not"
                        + " a1/a2; using {}", raw, DEFAULT_COPY_MODE.token());
            }
            return DEFAULT_COPY_MODE;
        }
        return parsed;
    }

    /** Logged once when the global copy mode token was invalid. */
    private static final java.util.concurrent.atomic.AtomicBoolean COPY_MODE_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * The per-structure overrides of {@code packed.<token>.*}; {@link PackedTesting.Overrides#INHERIT}
     * for a structure without per-structure keys.
     *
     * <p>The sentinels are {@code -1} for the integer knobs, {@code 0} for {@code spacing} and the
     * text {@code inherit} for the two switches; an unknown copy-mode token also inherits.
     */
    public static PackedTesting.Overrides overridesFor(String structureId) {
        String token = PackedTesting.structureToken(structureId);
        if (!PER_STRUCTURE_TOKENS.contains(token)) {
            return PackedTesting.Overrides.INHERIT;
        }
        Integer copies = optionalInteger(perStructureKey(token, "copies"), -1, 0,
                PackedMath.MAX_COPIES_HARD_CAP);
        Integer maxCopies = optionalInteger(perStructureKey(token, "maxCopies"), -1, 1,
                PackedMath.MAX_COPIES_HARD_CAP);
        Integer overlap = optionalInteger(perStructureKey(token, "overlap"), -1, 0, 64);
        Integer maxPieces = optionalInteger(perStructureKey(token, "maxPieces"), 0, 32, 4096);
        Integer spacing = optionalInteger(perStructureKey(token, "spacing"), 0, 1, 64);
        Boolean stripHeavy = optionalFlag(perStructureKey(token, "stripHeavy"));
        PackedTesting.CopyMode copyMode = PackedTesting.CopyMode.parse(
                TuningSupport.text(perStructureKey(token, "copyMode"), copyModeDefault(token)));
        return new PackedTesting.Overrides(copies, maxCopies, overlap, maxPieces, spacing,
                stripHeavy, copyMode);
    }

    /** Reads an inherit-able integer ({@code sentinel} = inherit); out-of-range values are clamped. */
    private static Integer optionalInteger(String key, int sentinel, int min, int max) {
        int value = TuningSupport.integer(key, sentinel, sentinel, max);
        if (value == sentinel) {
            return null;
        }
        // TuningSupport already clamped to `sentinel..max`; clamp the positive side against `min`.
        return Math.max(min, value);
    }

    /** Reads an inherit-able boolean ({@code inherit} = {@code null}). */
    private static Boolean optionalFlag(String key) {
        String raw = TuningSupport.text(key, "inherit");
        String flat = raw == null ? "" : raw.strip().toLowerCase(java.util.Locale.ROOT);
        if (flat.equals("true") || flat.equals("on") || flat.equals("1")) {
            return Boolean.TRUE;
        }
        if (flat.equals("false") || flat.equals("off") || flat.equals("0")) {
            return Boolean.FALSE;
        }
        return null;
    }

    /**
     * The effective parameters of one packed structure: global {@code packed.*} values + the
     * per-structure overrides, clamped by {@link PackedTesting#resolveParams}.
     *
     * <p>Read at generation time (not baked into the registered structure), so a test dimension
     * removed and re-created in the same server session picks up an override without a restart — the
     * runtime measurement procedure depends on that (see the M42-D report).
     */
    public static PackedTesting.Params paramsFor(String structureId) {
        return PackedTesting.resolveParams(copies(), maxCopies(), overlap(), heightMargin(),
                maxPieces(), stripHeavy(), copyMode(), spacing(), separation(),
                overridesFor(structureId));
    }

    /** The placement spacing of one structure (per-structure override of the global lattice). */
    public static int spacingFor(String structureId) {
        return paramsFor(structureId).spacing();
    }

    /** The placement separation of one structure, already repaired to {@code 0..spacing-1}. */
    public static int separationFor(String structureId) {
        return paramsFor(structureId).separation();
    }

    /** One diagnostics line; safe to call from a command or a startup log. */
    public static String describe() {
        return PackedMath.describe(enabled(),
                TuningSupport.text(PACKED_STRUCTURE_POOL, PackedMath.DEFAULT_POOL),
                spacing(), separation(), copies(), maxCopies(), overlap(), heightMargin(),
                maxPieces(), salt(), maxDimensions())
                + " copyMode=" + copyMode().token()
                + " stripHeavy=" + stripHeavy()
                + " worldGenMobOneIn=" + worldGenMobOneIn();
    }
}
