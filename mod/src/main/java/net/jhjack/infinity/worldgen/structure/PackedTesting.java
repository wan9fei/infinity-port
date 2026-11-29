package net.jhjack.infinity.worldgen.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.jhjack.infinity.worldgen.random.Seeds;

/**
 * M42-D: Minecraft-free maths of the packed <b>test</b> dimensions and of the trial-chambers
 * "decorative upper copies" fix (owner: packedtest).
 *
 * <p>Everything here is a pure function of numbers/strings, so the whole new machinery is
 * unit-testable on a bare JVM ({@code PackedTestingTest}) without a game bootstrap:
 *
 * <ul>
 *   <li>the {@code infinity:test_packed_<structure>} key scheme, the deterministic synthetic
 *       dimension id (stable across restarts, so a re-created test dimension resolves its old
 *       chunk NBT keys), and the structure-id allow/parse rules of {@code /infinity packedtest};</li>
 *   <li>the per-structure parameter resolution (copies/maxCopies/overlap/maxPieces/spacing plus the
 *       A1-vs-A2 copy mode and the heavy-block-entity stripping switch);</li>
 *   <li>the heavy-block-entity stripping rule of copies {@code >= 2} (the trial-chambers MSPT fix):
 *       which block entities are "heavy tickers", which decorative block replaces them and below
 *       which {@code y} the strip starts (so copy 0 always stays playable);</li>
 *   <li>a fixed-size tick sampler ring with the percentile/`laggy tick` statistics the runtime
 *       measurement needs (median / p95 / p99 / max of the per-dimension {@code ServerLevel#tick}
 *       cost, the server tick interval and the loaded-chunk count).</li>
 * </ul>
 *
 * <h2>Why a separate pure class</h2>
 *
 * <p>{@link PackedStructure} / {@link PackedTestDimensions} and the command layer only call into
 * this class for decisions; the engine classes stay thin wiring. {@code PackedMath} keeps the
 * existing vertical-stack maths untouched, so the M40 defaults keep their proven behaviour.
 */
public final class PackedTesting {

    /** The dimension path prefix of a packed test dimension: {@code infinity:test_packed_<path>}. */
    public static final String TEST_PREFIX = "test_packed_";

    /**
     * High marker of every synthetic test-dimension id ({@code 0x7E00_0000..0x7EFF_FFFF}).
     *
     * <p>Test dimensions are <b>not</b> in the {@code InfinityStore} dimension table: they get a
     * synthetic id that only exists in the runtime structure gate/registry keys
     * ({@code infinity:packed_<syntheticId>_<path>}). The marker keeps them clearly apart from the
     * decimal random ids the book portal produces; a real id collision would only mean "that one
     * random id is also the test id" and is documented, not a data corruption.
     */
    public static final int SYNTHETIC_DIMENSION_BASE = 0x7E00_0000;

    /** Bit mask of the synthetic id's variable part (24 bits = ~16.7 M stable slots). */
    public static final int SYNTHETIC_DIMENSION_MASK = 0x00FF_FFFF;

    /** Salt of the synthetic test-dimension id (ASCII {@code "PKTSTDID"}). */
    public static final long SYNTHETIC_DIMENSION_SALT = 0x504B_5453_5444_4944L;

    /** The default biome of a packed test dimension (a vanilla, structure-decorated-free biome). */
    public static final String DEFAULT_TEST_BIOME = "minecraft:plains";

    /** A per-dimension tick above this many microseconds counts as a "laggy" tick (50 ms = 20 TPS). */
    public static final long LAGGY_TICK_MICROS = 50_000L;

    /** Safe upper cap of the sampler ring (10 minutes at 20 TPS). */
    public static final int MAX_SAMPLE_TICKS = 12_000;

    /**
     * Default spatial thinning divisor for structure-placed worldgen {@code Mob} entities in a
     * packed dimension: 1 in 48 survives when {@code stripHeavy} is active (~150-200 mobs instead
     * of ~5,000-9,500 across 2,209 chunks).
     */
    public static final int DEFAULT_WORLDGEN_MOB_ONE_IN = 48;

    /** Salt of the packed worldgen-mob thinning hash (ASCII {@code "PKWGMOBL"}). */
    public static final long WORLDGEN_MOB_SALT = 0x504B_5747_4D4F_424CL;

    /**
     * The block entities whose per-tick work is what makes the upper copies of a packed column
     * expensive. {@code trial_spawner}/{@code vault}/{@code hopper} tick in every loaded chunk
     * column of a trial chambers stack; {@code mob_spawner} covers strongholds/mineshafts/fortresses;
     * {@code sculk_shrieker}/{@code sculk_sensor}/{@code sculk_catalyst} cover ancient cities.
     */
    public static final List<String> HEAVY_TICKING_BLOCK_ENTITIES = List.of(
            "minecraft:trial_spawner",
            "minecraft:vault",
            "minecraft:mob_spawner",
            "minecraft:hopper",
            "minecraft:sculk_shrieker",
            "minecraft:sculk_sensor",
            "minecraft:sculk_catalyst");

    /** How a clone copy {@code k >= 1} is produced (per-structure {@code packed.<id>.copyMode}). */
    public enum CopyMode {
        /** M40 default: one NBT snapshot of copy 0, each further copy is loaded/cloned from it. */
        CLONE("a2"),
        /** Design's A1: every copy is a fresh delegate generation with its own seed (varies the layout). */
        REGENERATE("a1");

        private final String token;

        CopyMode(String token) {
            this.token = token;
        }

        /** The config token ({@code a1}/{@code a2}). */
        public String token() {
            return this.token;
        }

        /** Parses {@code a1}/{@code a2} (case-insensitive); {@code null} for inherit/unknown. */
        public static CopyMode parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String flat = raw.strip().toLowerCase(Locale.ROOT);
            if (flat.equals("a1") || flat.equals("regenerate") || flat.equals("regen")) {
                return REGENERATE;
            }
            if (flat.equals("a2") || flat.equals("clone") || flat.equals("cloned")) {
                return CLONE;
            }
            return null;
        }
    }

    /**
     * Optional per-structure overrides; {@code null} field = inherit the global {@code packed.*}
     * value. This is the pure input of {@link #resolveParams}; {@code PackedTuning} only parses the
     * config text into it.
     */
    public record Overrides(Integer copies, Integer maxCopies, Integer overlap, Integer maxPieces,
                            Integer spacing, Boolean stripHeavy, CopyMode copyMode) {

        /** Everything inherits the global value. */
        public static final Overrides INHERIT =
                new Overrides(null, null, null, null, null, null, null);

        /** True when no field is set (the common case: most structures use the global values). */
        public boolean isEmpty() {
            return this.copies == null && this.maxCopies == null && this.overlap == null
                    && this.maxPieces == null && this.spacing == null && this.stripHeavy == null
                    && this.copyMode == null;
        }
    }

    /**
     * The effective parameters of one packed structure after global + per-structure resolution (all
     * values already clamped to the engine's legal ranges).
     */
    public record Params(int copies, int maxCopies, int overlap, int heightMargin, int maxPieces,
                         int spacing, int separation, boolean stripHeavy, CopyMode copyMode) {

        /** One-line diagnostics, used by the registration/stats lines. */
        public String describe() {
            return "copies=" + (this.copies <= 0 ? "auto" : Integer.toString(this.copies))
                    + "<=" + this.maxCopies
                    + " overlap=" + this.overlap
                    + " margin=" + this.heightMargin
                    + " maxPieces=" + this.maxPieces
                    + " spacing=" + this.spacing + "/" + this.separation
                    + " copyMode=" + this.copyMode.token()
                    + " stripHeavy=" + this.stripHeavy;
        }
    }

    private PackedTesting() {}

    // ---------------------------------------------------------------------------------------
    // Test-dimension keys / ids
    // ---------------------------------------------------------------------------------------

    /**
     * Normalises a structure id argument of {@code /infinity packedtest}.
     *
     * <p>Accepts a bare vanilla id ({@code trial_chambers}), a namespaced vanilla id
     * ({@code minecraft:trial_chambers}) and the port's own ids ({@code infinity:ship}). The result
     * is lower-cased and validated; an invalid id returns {@code ""} (the command reports it).
     *
     * <p>Only the {@code minecraft} namespace can be *inverted* from a test-dimension path (the
     * namespace is not part of {@code test_packed_<path>}); the command therefore offers the vanilla
     * palette by default, and the port's own ids still work as long as the same
     * {@code packedtest} session creates them. See {@link #structureIdFromToken(String)}.
     */
    public static String normaliseStructureId(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.strip().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return "";
        }
        int colon = trimmed.indexOf(':');
        String namespace = "minecraft";
        String path = trimmed;
        if (colon >= 0) {
            namespace = trimmed.substring(0, colon);
            path = trimmed.substring(colon + 1);
        }
        if (!isLegal(namespace, false) || !isLegal(path, true) || path.isEmpty()) {
            return "";
        }
        return namespace + ":" + path;
    }

    /** True for a legal namespace/path of an {@link net.minecraft.resources.Identifier}. */
    private static boolean isLegal(String text, boolean path) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean legal = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.';
            if (path && c == '/') {
                legal = true;
            }
            if (!legal) {
                return false;
            }
        }
        return true;
    }

    /**
     * The registry-key path token of a normalised structure id (namespace stripped).
     * Returns {@code ""} for a blank id.
     */
    public static String structureToken(String structureId) {
        String normalised = normaliseStructureId(structureId);
        if (normalised.isEmpty()) {
            return "";
        }
        return normalised.substring(normalised.indexOf(':') + 1);
    }

    /** The inverse used by {@code remove}/{@code info}: a test path token → vanilla structure id. */
    public static String structureIdFromToken(String token) {
        String trimmed = token == null ? "" : token.strip().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty() || !isLegal(trimmed, true)) {
            return "";
        }
        return "minecraft:" + trimmed;
    }

    /** The dimension path of a packed test dimension: {@code test_packed_<token>}. */
    public static String testKeyPath(String structureId) {
        String token = structureToken(structureId);
        return token.isEmpty() ? "" : TEST_PREFIX + token;
    }

    /** True for a {@code test_packed_*} dimension path. */
    public static boolean isTestKeyPath(String path) {
        return path != null && path.startsWith(TEST_PREFIX) && path.length() > TEST_PREFIX.length();
    }

    /** The structure token of a {@code test_packed_<token>} path, or {@code ""}. */
    public static String tokenFromTestKeyPath(String path) {
        return isTestKeyPath(path) ? path.substring(TEST_PREFIX.length()) : "";
    }

    /**
     * The stable synthetic dimension id of a packed test dimension.
     *
     * <p>Deterministic across restarts <b>on purpose</b>: the structure registry keys embed it
     * ({@code infinity:packed_<id>_<path>}), so re-creating the same test structure after a restart
     * must resolve the same key for the chunk NBT written by an earlier session. The result is never
     * {@link PackedMath#NO_DIMENSION} and starts with the {@link #SYNTHETIC_DIMENSION_BASE} marker.
     */
    public static int syntheticDimensionId(String structureId) {
        String normalised = normaliseStructureId(structureId);
        if (normalised.isEmpty()) {
            return PackedMath.NO_DIMENSION;
        }
        long mixed = Seeds.mix64(((long) normalised.hashCode()) ^ SYNTHETIC_DIMENSION_SALT);
        int slot = (int) (mixed & SYNTHETIC_DIMENSION_MASK);
        if (slot == 0) {
            slot = 1;
        }
        return SYNTHETIC_DIMENSION_BASE | slot;
    }

    /** True for an id in the synthetic test-dimension range. */
    public static boolean isSyntheticDimensionId(int id) {
        return (id & ~SYNTHETIC_DIMENSION_MASK) == SYNTHETIC_DIMENSION_BASE;
    }

    /** The normalised structure ids of a configured pool, deduplicated, invalid entries dropped. */
    public static List<String> allowedStructures(List<String> pool) {
        if (pool == null || pool.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(pool.size());
        for (String raw : pool) {
            String id = normaliseStructureId(raw);
            if (!id.isEmpty() && !out.contains(id)) {
                out.add(id);
            }
        }
        return List.copyOf(out);
    }

    // ---------------------------------------------------------------------------------------
    // Per-structure parameter resolution
    // ---------------------------------------------------------------------------------------

    /**
     * Resolves the effective parameters of one structure: the global {@code packed.*} values, then
     * the per-structure overrides of {@code packed.<token>.*}, then the engine's legal ranges.
     *
     * <p>Clamping is deliberately the same as the {@code PackedTuning} getters: the resolution is a
     * pure function so the unit test can pin every combination without a config file.
     *
     * @param globalCopies       {@code packed.copies} (0 = auto)
     * @param globalMaxCopies    {@code packed.maxCopies}
     * @param globalOverlap      {@code packed.overlap}
     * @param globalHeightMargin {@code packed.heightMargin}
     * @param globalMaxPieces    {@code packed.maxPieces}
     * @param globalStripHeavy   {@code packed.stripHeavy}
     * @param globalCopyMode     {@code packed.copyMode}
     * @param globalSpacing      {@code packed.spacing}
     * @param globalSeparation   {@code packed.separation}
     * @param overrides          the per-structure overrides, {@link Overrides#INHERIT} for none
     * @return the effective, clamped parameters
     */
    public static Params resolveParams(int globalCopies, int globalMaxCopies, int globalOverlap,
                                       int globalHeightMargin, int globalMaxPieces,
                                       boolean globalStripHeavy, CopyMode globalCopyMode,
                                       int globalSpacing, int globalSeparation,
                                       Overrides overrides) {
        Overrides o = overrides == null ? Overrides.INHERIT : overrides;
        int copies = clamp(o.copies() != null ? o.copies() : globalCopies,
                0, PackedMath.MAX_COPIES_HARD_CAP);
        int maxCopies = clamp(o.maxCopies() != null ? o.maxCopies() : globalMaxCopies,
                1, PackedMath.MAX_COPIES_HARD_CAP);
        int overlap = clamp(o.overlap() != null ? o.overlap() : globalOverlap, 0, 64);
        int heightMargin = clamp(globalHeightMargin, 0, 64);
        int maxPieces = clamp(o.maxPieces() != null ? o.maxPieces() : globalMaxPieces, 32,
                PackedMaxPieces.HARD_CAP);
        int spacing = clamp(o.spacing() != null ? o.spacing() : globalSpacing, 1, 64);
        int separation = PackedMath.clampSeparation(spacing,
                Math.min(Math.max(0, globalSeparation), spacing - 1));
        boolean stripHeavy = o.stripHeavy() != null ? o.stripHeavy() : globalStripHeavy;
        CopyMode copyMode = o.copyMode() != null ? o.copyMode() : globalCopyMode;
        if (copyMode == null) {
            copyMode = CopyMode.CLONE;
        }
        return new Params(copies, maxCopies, overlap, heightMargin, maxPieces, spacing, separation,
                stripHeavy, copyMode);
    }

    /** Integer clamp helper (same semantics as {@code TuningSupport.integer}'s range). */
    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * True when a final copy count still fills the whole usable window (the M40 acceptance rule:
     * "from {@code minY+margin} to {@code maxY-margin}"). Uses the same
     * {@link PackedMath#coverageStride} the generator uses, so a conservative per-structure
     * {@code copies}/{@code maxPieces} can be checked for coverage before it is shipped.
     *
     * @param span   vertical span of one copy
     * @param usable {@code (maxY-margin) - (minY+margin)}
     * @param overlap {@code packed.overlap}
     * @param copies the final copy count
     */
    public static boolean coversWindow(int span, int usable, int overlap, int copies) {
        if (span <= 0 || usable < 0 || copies <= 0) {
            return false;
        }
        int stride = PackedMath.coverageStride(span, usable, overlap, copies);
        int lastTop = PackedMath.copyBottom(0, stride, copies - 1) + span - 1;
        return lastTop >= usable - 1;
    }

    // ---------------------------------------------------------------------------------------
    // Heavy block-entity stripping (trial-chambers MSPT fix)
    // ---------------------------------------------------------------------------------------

    /** True for a block entity that is expensive to tick in every loaded chunk column. */
    public static boolean isHeavyTickingBlockEntity(String blockEntityTypeId) {
        return blockEntityTypeId != null && HEAVY_TICKING_BLOCK_ENTITIES.contains(blockEntityTypeId);
    }

    /**
     * The decorative block that replaces a stripped heavy block entity, or {@code null} when this
     * block entity type is not stripped. The replacements keep the silhouette of the structure:
     * a tuff-brick wall block where the spawner cage/vault was.
     */
    public static String decorativeReplacement(String blockEntityTypeId) {
        if (blockEntityTypeId == null) {
            return null;
        }
        return switch (blockEntityTypeId) {
            case "minecraft:trial_spawner", "minecraft:vault", "minecraft:hopper" -> "minecraft:chiseled_tuff";
            case "minecraft:mob_spawner" -> "minecraft:cobweb";
            case "minecraft:sculk_shrieker", "minecraft:sculk_sensor", "minecraft:sculk_catalyst" -> "minecraft:sculk";
            default -> null;
        };
    }

    /**
     * The y above which heavy block entities of the upper copies are replaced by decoration.
     *
     * <p>Copy 0 is the playable floor of the column and is aligned to
     * {@code minY + heightMargin}; the stack never strips below {@code minY+heightMargin+maxSpan},
     * where {@code maxSpan} is the largest copy span observed in this dimension. That is
     * <b>strictly above the top of copy 0 for every start</b> (copy 0's top is at most
     * {@code bottom + span - 1}), so the heap of a copy 0 is never touched while the upper copies
     * become decorative.
     */
    public static int stripFloorY(int minY, int heightMargin, int observedMaxSpan) {
        return minY + Math.max(0, heightMargin) + Math.max(0, observedMaxSpan);
    }

    /** True when copy {@code index} is decorative (everything above the playable copy 0). */
    public static boolean isDecorativeCopy(int index) {
        return index >= 1;
    }

    /** True when the heavy block entity at {@code y} must be stripped (decoration replacement). */
    public static boolean shouldStripHeavyBlockEntity(boolean enabled, int y, int stripFloorY) {
        return enabled && y >= stripFloorY;
    }

    /**
     * Deterministic spatial thinning decision for structure-placed worldgen {@code Mob} entities in
     * a packed dimension.
     *
     * <p>When {@code stripHeavy} is enabled and {@code oneIn > 1}, keeps roughly {@code 1 / oneIn}
     * of structure-placed worldgen mobs deterministically by block coordinate so stacked bastions,
     * mansions, end cities and monuments stay playable without flooding the server with thousands of
     * persistent entities. Non-mob entities (item frames, chest minecarts) are never filtered here.
     */
    public static boolean shouldKeepWorldGenMob(boolean stripHeavy, int x, int y, int z, int oneIn) {
        if (!stripHeavy || oneIn <= 1) {
            return true;
        }
        long mixed = Seeds.mix64(((long) x * 341873128712L)
                ^ ((long) z * 132897987541L)
                ^ ((long) y * 42317861L)
                ^ WORLDGEN_MOB_SALT);
        return Math.floorMod(mixed, (long) oneIn) == 0L;
    }

    // ---------------------------------------------------------------------------------------
    // Tick sampler (runtime measurement)
    // ---------------------------------------------------------------------------------------

    /** One fixed-capacity ring of per-tick samples (level tick / server tick / loaded chunks). */
    public static final class TickRing {

        private final long[] levelMicros;
        private final long[] serverMicros;
        private final int[] chunks;
        private int size;
        private int head;

        public TickRing(int capacity) {
            int capped = clamp(capacity, 1, MAX_SAMPLE_TICKS);
            this.levelMicros = new long[capped];
            this.serverMicros = new long[capped];
            this.chunks = new int[capped];
        }

        public int capacity() {
            return this.levelMicros.length;
        }

        public synchronized int size() {
            return this.size;
        }

        /** Appends one sample; the ring overwrites its oldest entry once full. */
        public synchronized void add(long levelMicros, long serverMicros, int loadedChunks) {
            int at = this.head;
            this.levelMicros[at] = Math.max(0L, levelMicros);
            this.serverMicros[at] = Math.max(0L, serverMicros);
            this.chunks[at] = Math.max(0, loadedChunks);
            this.head = (at + 1) % this.levelMicros.length;
            if (this.size < this.levelMicros.length) {
                this.size++;
            }
        }

        public synchronized void clear() {
            this.size = 0;
            this.head = 0;
        }

        /**
         * The statistics over the newest {@code lastN} samples ({@code <= 0} = all retained).
         * Cold path: allocates a few arrays and sorts them; only called by the stats command.
         */
        public synchronized TickSummary summary(int lastN) {
            int n = this.size;
            int take = lastN <= 0 ? n : Math.min(n, lastN);
            if (take <= 0) {
                return TickSummary.EMPTY;
            }
            long[] level = new long[take];
            long[] server = new long[take];
            int[] chunk = new int[take];
            int start = (this.head - take + this.levelMicros.length) % this.levelMicros.length;
            for (int i = 0; i < take; i++) {
                int at = (start + i) % this.levelMicros.length;
                level[i] = this.levelMicros[at];
                server[i] = this.serverMicros[at];
                chunk[i] = this.chunks[at];
            }
            return TickSummary.of(level, server, chunk);
        }
    }

    /**
     * The summary of a tick window: mean/median/p95/p99/max of the per-dimension level tick and of
     * the whole-server tick interval, plus the "laggy tick" counts (more than 50 ms, i.e. below 20
     * TPS) and the loaded-chunk range.
     */
    public record TickSummary(int samples, long levelMeanMicros, long levelP50Micros,
                              long levelP95Micros, long levelP99Micros, long levelMaxMicros,
                              int levelLaggyTicks, long serverMeanMicros, long serverP50Micros,
                              long serverP95Micros, long serverP99Micros, long serverMaxMicros,
                              int serverLaggyTicks, int chunkMin, int chunkMax) {

        public static final TickSummary EMPTY = new TickSummary(0, 0L, 0L, 0L, 0L, 0L, 0, 0L, 0L,
                0L, 0L, 0L, 0, 0, 0);

        static TickSummary of(long[] level, long[] server, int[] chunks) {
            long[] levelSorted = level.clone();
            long[] serverSorted = server.clone();
            java.util.Arrays.sort(levelSorted);
            java.util.Arrays.sort(serverSorted);
            long levelSum = 0L;
            long serverSum = 0L;
            int levelLaggy = 0;
            int serverLaggy = 0;
            int chunkMin = Integer.MAX_VALUE;
            int chunkMax = 0;
            for (int i = 0; i < level.length; i++) {
                levelSum += level[i];
                serverSum += server[i];
                if (level[i] > LAGGY_TICK_MICROS) {
                    levelLaggy++;
                }
                if (server[i] > LAGGY_TICK_MICROS) {
                    serverLaggy++;
                }
                chunkMin = Math.min(chunkMin, chunks[i]);
                chunkMax = Math.max(chunkMax, chunks[i]);
            }
            int n = level.length;
            return new TickSummary(n,
                    levelSum / n, percentile(levelSorted, 0.50D), percentile(levelSorted, 0.95D),
                    percentile(levelSorted, 0.99D), levelSorted[n - 1], levelLaggy,
                    serverSum / n, percentile(serverSorted, 0.50D), percentile(serverSorted, 0.95D),
                    percentile(serverSorted, 0.99D), serverSorted[n - 1], serverLaggy,
                    chunkMin == Integer.MAX_VALUE ? 0 : chunkMin, chunkMax);
        }

        /** Nearest-rank percentile of an already sorted array ({@code 0 <= p <= 1}). */
        public static long percentile(long[] sorted, double p) {
            if (sorted.length == 0) {
                return 0L;
            }
            int index = (int) Math.ceil(p * sorted.length) - 1;
            return sorted[clamp(index, 0, sorted.length - 1)];
        }

        /** One compact line; milliseconds with two decimals, stable field names for grepping. */
        public String describe() {
            return "samples=" + this.samples
                    + " levelMean=" + millis(this.levelMeanMicros)
                    + " levelP50=" + millis(this.levelP50Micros)
                    + " levelP95=" + millis(this.levelP95Micros)
                    + " levelP99=" + millis(this.levelP99Micros)
                    + " levelMax=" + millis(this.levelMaxMicros)
                    + " levelLaggy=" + this.levelLaggyTicks
                    + " serverMean=" + millis(this.serverMeanMicros)
                    + " serverP50=" + millis(this.serverP50Micros)
                    + " serverP95=" + millis(this.serverP95Micros)
                    + " serverP99=" + millis(this.serverP99Micros)
                    + " serverMax=" + millis(this.serverMaxMicros)
                    + " serverLaggy=" + this.serverLaggyTicks
                    + " chunks=" + this.chunkMin + ".." + this.chunkMax;
        }
    }

    /** Formats a microsecond count as a millisecond string with two decimals. */
    public static String millis(long micros) {
        return String.format(Locale.ROOT, "%.2f", micros / 1000.0D);
    }

    /** Hard cap of {@code packed.maxPieces}; duplicated here so the pure class has no config import. */
    private static final class PackedMaxPieces {
        /** Mirrors {@code PackedTuning}'s {@code 32..4096} range. */
        static final int HARD_CAP = 4096;
    }
}
