package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure arithmetic of the 「直线 / 平面」(line / plane) random-dimension kind.
 *
 * <h2>The world model</h2>
 *
 * <p>The dimension's base terrain is air. The visible world is the union of a deterministic set of
 * <b>families</b>; every family is either
 *
 * <ul>
 *   <li>a family of <b>parallel planes</b> — one orientation (an arbitrary normal), one spacing, one
 *       base thickness; or</li>
 *   <li>a family of <b>parallel lines</b> — one arbitrary direction, a lattice spacing in the plane
 *       perpendicular to that direction, one base radius.</li>
 * </ul>
 *
 * <p>Inside one family every individual plane/line is additionally perturbed by a SplitMix64 hash of
 * its index: a plane's distance from the origin is jittered (by up to {@code spacing/8}) and its
 * thickness varies inside the configured band; a line's two lattice offsets are jittered and its
 * radius varies inside the configured factor band. A dimension therefore contains many different
 * slopes, normals and thicknesses instead of a regular lattice — the "infinitely many straight lines
 * and planes" look — while every chunk of every session is exactly reproducible from the dimension
 * id (plus the {@link LinePlaneParams} in force).
 *
 * <p>The planes/lines are mathematically infinite and simply clipped by the build box
 * {@code y = -64 .. 320}, so a tilted plane always crosses the whole world and a line spans it in
 * its own direction.
 *
 * <h2>The M39 user rules: no horizontal sheet, no horizontal line</h2>
 *
 * <p>Until M39 family 0 was <b>always</b> a family of horizontal planes ({@code normal = (0, 1, 0)}),
 * i.e. an infinite floor/ceiling sheet repeating every 128–256 blocks. The M39 user request is to
 * stop generating those (they are "planes that extend infinitely"). Therefore:
 *
 * <ul>
 *   <li>with {@link LinePlaneParams#horizontalPlanes()} {@code = false} (the <b>default</b>) every
 *       plane family is tilted and its normal is drawn from the band
 *       {@code ny ∈ [minPlaneNy, 1.0]} with a non-zero horizontal component, so {@code (0, ±1, 0)}
 *       is never produced; the {@code floorSpacing} band is only used when the switch is on;</li>
 *   <li>with {@link LinePlaneParams#horizontalLines()} {@code = false} (the <b>default</b>) a line
 *       direction whose {@code |dy|} fell below {@link LinePlaneParams#lineMinDy()} in the
 *       uniform-sphere draw is deterministically re-derived into a steeper direction, so no line
 *       runs parallel to the ground plane forever.</li>
 * </ul>
 *
 * <p>The tilted-plane normal is also kept above {@code minPlaneNy} (default 0.40, i.e. up to ~66°)
 * on purpose: the per-chunk block budget has to stay bounded, and a near-vertical plane can put a
 * whole 384-block-tall wall inside one chunk (see {@link #MAX_BLOCKS_PER_CHUNK}). A line family whose
 * direction is near vertical ({@code |dy| > 0.6}) is likewise limited to the small base radius,
 * because a vertical line would otherwise fill a whole 384-block column.
 *
 * <h2>The per-chunk budget</h2>
 *
 * <p>Every chunk is written through {@link #writeChunk} with a hard cap of
 * {@link LinePlaneParams#blocksPerChunk()} (default {@link #MAX_BLOCKS_PER_CHUNK}). The geometry is
 * enumerated in a fixed order (families in generation order, then planes/lines in index order), so
 * exceeding the cap truncates the same way on every machine; the caller counts the truncations (see
 * {@code LinePlaneFeature}) instead of ever writing an unbounded amount. The write volume per chunk
 * of this world is also bounded by construction: a plane family fills at most {@code thickness/} the
 * family spacing of a chunk's volume and a line family at most {@code πr²/spacing²}.
 *
 * <h2>Why this class is Minecraft-free</h2>
 *
 * <p>{@link #families}, {@link #writeChunk} and every constant are pure Java: no registry, no
 * level, no {@code BlockPos}. The unit test can therefore verify determinism, the family parameter
 * contract, the "no horizontal plane/line" rules, the per-chunk upper bound and the old-vs-new
 * density on a bare JVM. The Minecraft side lives in {@code LinePlaneFeature}, which maps the emitted
 * {@code (familyIndex, objectKey, x, y, z)} tuples to a real {@code BlockState}.
 */
public final class LinePlaneGeometry {

    /** Valid range of family counts (the pre-M39 default band; live values: {@link LinePlaneTuning}). */
    public static final int MIN_FAMILIES = 8;

    /** Valid range of family counts (the pre-M39 default band; live values: {@link LinePlaneTuning}). */
    public static final int MAX_FAMILIES = 24;

    /**
     * Default minimum number of plane families: M39 raised it from the pre-M39
     * {@value #LEGACY_MIN_PLANE_FAMILIES} to {@value #MIN_PLANE_FAMILIES} (the user's "increase the
     * plane density" request). This is the default band; live values come from
     * {@link LinePlaneTuning}.
     */
    public static final int MIN_PLANE_FAMILIES = 3;

    /**
     * Default maximum number of plane families: M39 raised it from
     * {@value #LEGACY_MAX_PLANE_FAMILIES} to {@value #MAX_PLANE_FAMILIES}.
     */
    public static final int MAX_PLANE_FAMILIES = 5;

    /** The pre-M39 minimum number of plane families (family 0, the horizontal floor, included). */
    public static final int LEGACY_MIN_PLANE_FAMILIES = 2;

    /** The pre-M39 maximum number of plane families (family 0, the horizontal floor, included). */
    public static final int LEGACY_MAX_PLANE_FAMILIES = 4;

    /** The pre-M39 per-chunk budget, still the M39 default (see {@link LinePlaneParams}). */
    public static final int MAX_BLOCKS_PER_CHUNK = 4096;

    /** Lower bound of a plane normal's y component; larger y = flatter plane (pre-M39 value). */
    public static final double MIN_PLANE_NY = 0.40D;

    /** A line this vertical ({@code |dy| >}) is always a single-block-thick line. */
    public static final double VERTICAL_LINE_DY = 0.60D;

    /** Pre-M39 spacing of the horizontal floor family (used only with `horizontalPlanes=true`). */
    public static final int FLOOR_SPACING_MIN = 128;

    /** Pre-M39 spacing of the horizontal floor family (used only with `horizontalPlanes=true`). */
    public static final int FLOOR_SPACING_MAX = 256;

    /** Pre-M39 spacing of a general (tilted) plane family (the M39 default band is 96..192). */
    public static final int PLANE_SPACING_MIN = 192;

    /** Pre-M39 spacing of a general (tilted) plane family (the M39 default band is 96..192). */
    public static final int PLANE_SPACING_MAX = 384;

    /** Pre-M39 spacing of a line family, measured in its perpendicular plane. */
    public static final int LINE_SPACING_MIN = 48;

    /** Pre-M39 spacing of a line family, measured in its perpendicular plane. */
    public static final int LINE_SPACING_MAX = 128;

    /** A line radius multiplied by this at minimum ("thickness varies"). */
    public static final double LINE_RADIUS_MIN_FACTOR = 0.55D;

    /** Base radius of a line family: 1 block, or 1.75 blocks for roughly a quarter of the families. */
    public static final double LINE_RADIUS_SMALL = 1.0D;

    /** Base radius of the thicker line families. */
    public static final double LINE_RADIUS_LARGE = 1.75D;

    /** {@code min_y} of the geometry: the overworld's {@code -64} (see {@link LinePlaneDimensions}). */
    public static final int MIN_Y = LinePlaneDimensions.MIN_Y;

    /** First y above the geometry: {@code 320}. */
    public static final int MAX_Y = LinePlaneDimensions.MAX_Y;

    /** Height of the geometry box: 384. */
    public static final int HEIGHT = LinePlaneDimensions.HEIGHT;

    /** Salt of the family derivation; independent of the kind predicate's {@link LinePlaneDimensions#SALT}. */
    public static final long FAMILY_SALT = 0x4C5047454F4D45L; // "LPGEOME"

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    private static final long MIX_2 = 0xC2B2AE3D27D4EB4FL;

    private LinePlaneGeometry() {}

    // ---------------------------------------------------------------------------------------
    // Families
    // ---------------------------------------------------------------------------------------

    /** A family is either a set of parallel planes or a set of parallel lines. */
    public enum Kind {
        /** A family of parallel planes. */
        PLANE,
        /** A family of parallel lines. */
        LINE
    }

    /**
     * One family of parallel planes or parallel lines.
     *
     * <p>The meaning of the fields depends on {@link #kind()}:
     *
     * <table border="1">
     *   <caption>Family field meaning</caption>
     *   <tr><th>field</th><th>{@code PLANE}</th><th>{@code LINE}</th></tr>
     *   <tr><td>{@code x}/{@code y}/{@code z}</td><td>unit normal</td><td>unit direction</td></tr>
     *   <tr><td>{@code spacing}</td><td>distance between planes</td>
     *       <td>lattice spacing in the perpendicular plane</td></tr>
     *   <tr><td>{@code offsetA}/{@code offsetB}</td><td>{@code offsetA} = phase of plane 0 in
     *       {@code [0, spacing)}, {@code offsetB} = 0</td>
     *       <td>the two lattice phases in {@code [0, spacing)}</td></tr>
     *   <tr><td>{@code base}</td><td><b>maximum</b> block thickness of one plane (the per-plane
     *       thickness is an integer in {@code planeThicknessMin..base})</td>
     *       <td><b>maximum</b> radius of one line (the per-line radius is
     *       {@code base*(lineRadiusMinFactor..lineRadiusMaxFactor)})</td></tr>
     * </table>
     *
     * @param kind    plane or line family
     * @param x       normal x / direction x
     * @param y       normal y / direction y
     * @param z       normal z / direction z
     * @param spacing spacing in blocks
     * @param offsetA first lattice phase
     * @param offsetB second lattice phase (lines only)
     * @param base    maximum thickness (planes) or maximum radius (lines)
     * @param salt    hash salt of the per-plane/per-line jitter
     */
    public record Family(Kind kind, double x, double y, double z, double spacing,
                         double offsetA, double offsetB, double base, long salt) {

        /** Whether this family is a plane family. */
        public boolean isPlane() {
            return this.kind == Kind.PLANE;
        }

        /** Whether this family is a line family. */
        public boolean isLine() {
            return this.kind == Kind.LINE;
        }

        /**
         * Whether the plane family is the exact horizontal one ({@code normal = (0, 1, 0)}), i.e.
         * the M37 floor/ceiling family that M39 disables by default. Always {@code false} for a line
         * family.
         */
        public boolean isHorizontalPlane() {
            return isPlane() && this.x == 0.0D && this.z == 0.0D && this.y == 1.0D;
        }

        /** Whether this line family's direction is horizontal ({@code dy == 0}). */
        public boolean isHorizontalLine() {
            return isLine() && this.y == 0.0D;
        }

        /** Whether this is the single-block-thick vertical-ish line family (see {@link #VERTICAL_LINE_DY}). */
        public boolean isVerticalLine() {
            return isLine() && this.base <= LINE_RADIUS_SMALL + 1E-9D
                    && Math.abs(this.y) > VERTICAL_LINE_DY;
        }

        /** The largest thickness/radius this family can emit for one plane/line. */
        public double maxThickness() {
            return this.base;
        }
    }

    /**
     * The deterministic family list of one dimension id, for the live {@link LinePlaneTuning} params.
     *
     * <p>Pure function of the id and the params: {@code params.familiesMin..Max} families, of which
     * {@code params.planeFamiliesMin..Max} are planes and the rest are lines. Family 0 is a
     * horizontal-plane family <b>only</b> when {@link LinePlaneParams#horizontalPlanes()} is true.
     * Recomputing is cheap (a few SplitMix64 calls per family) and deliberately not cached, so a
     * stale cache cannot outlive a data-pack/test.
     */
    public static List<Family> families(int dimensionId) {
        return families(dimensionId, LinePlaneTuning.params());
    }

    /** The same with explicit params; the pure entry point used by the unit tests. */
    public static List<Family> families(int dimensionId, LinePlaneParams params) {
        long root = Seeds.mix64((long) dimensionId ^ FAMILY_SALT);
        int count = params.familiesMin()
                + Math.floorMod((int) (root >>> 32),
                        params.familiesMax() - params.familiesMin() + 1);
        long planeState = Seeds.mix64(root ^ 0x5A17L);
        int planeFamilies = params.planeFamiliesMin()
                + Math.floorMod((int) (planeState >>> 33),
                        params.planeFamiliesMax() - params.planeFamiliesMin() + 1);
        planeFamilies = Math.min(count, Math.max(0, planeFamilies));
        List<Family> families = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            long salt = familyState(dimensionId, index);
            if (index < planeFamilies) {
                families.add(planeFamily(index, salt, params));
            } else {
                families.add(lineFamily(salt, params));
            }
        }
        return List.copyOf(families);
    }

    /** State of one family: independent of both the id predicate and the per-plane jitter. */
    private static long familyState(int dimensionId, int index) {
        return Seeds.mix64(Seeds.mix64((long) dimensionId * GOLDEN)
                ^ FAMILY_SALT
                ^ ((long) (index + 1) * MIX_2));
    }

    /**
     * One plane family. Family 0 is the horizontal floor family only when
     * {@link LinePlaneParams#horizontalPlanes()} is on; every other plane family is tilted with
     * {@code ny ∈ [minPlaneNy, 1.0]} and a non-zero horizontal normal component (so
     * {@code (0, ±1, 0)} can never be produced when the switch is off).
     */
    private static Family planeFamily(int index, long state, LinePlaneParams params) {
        double spacing;
        double offset;
        if (index == 0 && params.horizontalPlanes()) {
            // The (opt-in) horizontal family: planes at y = offset + k*spacing.
            spacing = params.floorSpacingMin()
                    + Math.floorMod((int) unitBits(state, 0),
                            params.floorSpacingMax() - params.floorSpacingMin() + 1);
            offset = unit(state, 1) * spacing;
            return new Family(Kind.PLANE, 0.0D, 1.0D, 0.0D, spacing, offset, 0.0D,
                    params.planeThicknessMax(), state);
        }
        double ny = params.minPlaneNy() + (1.0D - params.minPlaneNy()) * unit(state, 0);
        double theta = 2.0D * Math.PI * unit(state, 1);
        double horizontal = Math.sqrt(Math.max(0.0D, 1.0D - ny * ny));
        double nx = horizontal * Math.cos(theta);
        double nz = horizontal * Math.sin(theta);
        // Re-normalise against the tiny floating error of the trig pair.
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        spacing = params.planeSpacingMin()
                + Math.floorMod((int) unitBits(state, 2),
                        params.planeSpacingMax() - params.planeSpacingMin() + 1);
        offset = unit(state, 3) * spacing;
        return new Family(Kind.PLANE, nx / length, ny / length, nz / length, spacing, offset, 0.0D,
                params.planeThicknessMax(), state);
    }

    /** One line family: arbitrary unit direction, lattice spacing, base radius. */
    private static Family lineFamily(long state, LinePlaneParams params) {
        // Uniform point on the unit sphere (Marsaglia / Archimedes): z uniform in -1..1, angle uniform.
        double dy = 1.0D - 2.0D * unit(state, 0);
        if (!params.horizontalLines() && Math.abs(dy) < params.lineMinDy()) {
            // M39 user rule: no line may run parallel to the ground plane forever. Re-derive the
            // same direction deterministically into the documented |dy| band instead of re-rolling
            // (so the family stays a pure function of the id and the config).
            double magnitude = params.lineMinDy()
                    + (1.0D - params.lineMinDy()) * unit(state, 6);
            dy = dy < 0.0D ? -magnitude : magnitude;
        }
        double theta = 2.0D * Math.PI * unit(state, 1);
        double horizontal = Math.sqrt(Math.max(0.0D, 1.0D - dy * dy));
        double dx = horizontal * Math.cos(theta);
        double dz = horizontal * Math.sin(theta);
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= length;
        dy /= length;
        dz /= length;
        double spacing = params.lineSpacingMin()
                + Math.floorMod((int) unitBits(state, 2),
                        params.lineSpacingMax() - params.lineSpacingMin() + 1);
        double offsetA = unit(state, 3) * spacing;
        double offsetB = unit(state, 4) * spacing;
        double base = unit(state, 5) < params.lineRadiusLargeChance()
                ? params.lineRadiusLarge() : params.lineRadiusSmall();
        if (Math.abs(dy) > VERTICAL_LINE_DY) {
            // A near-vertical line fills a 384-block column of one chunk; keep it thin so the
            // per-chunk budget cannot be blown by a single family.
            base = Math.min(base, params.lineRadiusSmall());
        }
        return new Family(Kind.LINE, dx, dy, dz, spacing, offsetA, offsetB, base, state);
    }

    // ---------------------------------------------------------------------------------------
    // Chunk writer
    // ---------------------------------------------------------------------------------------

    /** Receiver of one generated block; the Minecraft side maps it to a {@code BlockState}. */
    public interface BlockSink {
        /**
         * One block at absolute world coordinates.
         *
         * @param x block x
         * @param y block y, always inside {@code [MIN_Y, MAX_Y)}
         * @param z block z
         */
        void block(int x, int y, int z);
    }

    /**
     * Receiver of one generated block together with the identity the material selection needs.
     *
     * <p>The M39 material pool either draws one colour per <b>family</b> (with 1–2 colours per
     * family, one colour per individual plane/line) or per <b>region</b>. The geometry therefore
     * hands the consumer:
     *
     * <ul>
     *   <li>{@code familyIndex} — the index in {@link #families(int)} (per-family colour);</li>
     *   <li>{@code objectKey} — the identity of the individual plane/line inside the family
     *       ({@code mix64(family.salt ^ k·GOLDEN)}), so each plane/line is single-coloured;</li>
     *   <li>the position, for the per-region mode and for biome lookup.</li>
     * </ul>
     *
     * <p>The old {@link BlockSink} overloads are kept so callers that only need the positions (the
     * pre-M39 feature, the existing unit tests) compile and behave unchanged.
     */
    public interface FamilySink {
        /**
         * One block at absolute world coordinates, with its family/object identity.
         *
         * @param familyIndex index of the emitting family in {@link #families(int)}
         * @param objectKey   identity of the individual plane/line inside the family
         * @param x           block x
         * @param y           block y, always inside {@code [MIN_Y, MAX_Y)}
         * @param z           block z
         */
        void block(int familyIndex, long objectKey, int x, int y, int z);
    }

    /** What one chunk generation wrote. */
    public record ChunkStats(int blocks, int familiesHit, boolean truncated) {

        /** True when the chunk contains no block at all (fully air). */
        public boolean empty() {
            return this.blocks == 0;
        }
    }

    /**
     * Writes the geometry of chunk {@code (chunkX, chunkZ)} of dimension {@code dimensionId} into
     * {@code sink}, at most the live {@code linePlane.blocksPerChunk} blocks (default 4096).
     *
     * <p>Deterministic in every argument: the same dimension id, chunk coordinates and params produce
     * the same {@code (x, y, z)} sequence on every call and every machine. Only blocks inside this
     * chunk are emitted ({@code x} in {@code [16*chunkX, 16*chunkX+16)}, likewise z), so a feature can
     * write them into the chunk currently being generated without ever spilling into a neighbour.
     */
    public static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ, BlockSink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, LinePlaneTuning.params(), sink);
    }

    /**
     * The same with an explicit cap, for the unit test (and for a per-dimension override).
     *
     * @param maxBlocks hard upper bound of sink calls; {@code <= 0} writes nothing
     */
    public static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ, int maxBlocks,
                                        BlockSink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, LinePlaneTuning.params(), maxBlocks, sink);
    }

    /** The family-aware variant of {@link #writeChunk(int, int, int, BlockSink)}. */
    public static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ, FamilySink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, LinePlaneTuning.params(), sink);
    }

    /** The family-aware variant with an explicit cap. */
    public static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ, int maxBlocks,
                                        FamilySink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, LinePlaneTuning.params(), maxBlocks, sink);
    }

    /** The family-aware variant with explicit params and the params' own budget. */
    public static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ,
                                        LinePlaneParams params, FamilySink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, params, params.blocksPerChunk(), sink);
    }

    /** The pure core: explicit params and explicit cap. */
    public static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ,
                                        LinePlaneParams params, int maxBlocks, FamilySink sink) {
        List<Family> families = families(dimensionId, params);
        Writer writer = new Writer(maxBlocks, sink);
        int familiesHit = 0;
        for (int familyIndex = 0; familyIndex < families.size(); familyIndex++) {
            Family family = families.get(familyIndex);
            int before = writer.blocks;
            if (family.isPlane()) {
                writePlane(familyIndex, family, params, chunkX, chunkZ, writer);
            } else {
                writeLine(familyIndex, family, params, chunkX, chunkZ, writer);
            }
            if (writer.blocks > before) {
                familiesHit++;
            }
            if (writer.truncated) {
                break;
            }
        }
        return new ChunkStats(writer.blocks, familiesHit, writer.truncated);
    }

    /** Position-only adapter of the old API onto the new family-aware writer. */
    private static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ,
                                         LinePlaneParams params, BlockSink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, params,
                (familyIndex, objectKey, x, y, z) -> sink.block(x, y, z));
    }

    private static ChunkStats writeChunk(int dimensionId, int chunkX, int chunkZ,
                                         LinePlaneParams params, int maxBlocks, BlockSink sink) {
        return writeChunk(dimensionId, chunkX, chunkZ, params, maxBlocks,
                (familyIndex, objectKey, x, y, z) -> sink.block(x, y, z));
    }

    /**
     * Human-readable parameter summary of one dimension id, for {@code /infinity info}.
     *
     * <p>Example: {@code preset=lineplane families=15 planes=5 lines=10 horizontalPlanes=false
     * horizontalLines=false planeSpacing=96..192 minPlaneNy=0.4 blocksPerChunk=4096
     * avgBlocksPerChunk=1234}.
     */
    public static String describe(int dimensionId) {
        return describe(dimensionId, LinePlaneTuning.params());
    }

    /** The same with explicit params; {@code describe} is what {@code /infinity info} shows. */
    public static String describe(int dimensionId, LinePlaneParams params) {
        List<Family> families = families(dimensionId, params);
        int planes = 0;
        int lines = 0;
        boolean horizontalPlane = false;
        boolean horizontalLine = false;
        double minLineDy = 1.0D;
        for (Family family : families) {
            if (family.isPlane()) {
                planes++;
                horizontalPlane |= family.isHorizontalPlane();
            } else {
                lines++;
                horizontalLine |= family.isHorizontalLine();
                minLineDy = Math.min(minLineDy, Math.abs(family.y));
            }
        }
        return "preset=" + LinePlaneDimensions.PRESET_NAME
                + " families=" + families.size()
                + " planes=" + planes
                + " lines=" + lines
                + " horizontalPlaneFamily=" + horizontalPlane
                + " horizontalLineFamily=" + horizontalLine
                + " minLineDy=" + round(minLineDy, 3)
                + " floorSpacing=" + params.floorSpacingMin() + ".." + params.floorSpacingMax()
                + " planeSpacing=" + params.planeSpacingMin() + ".." + params.planeSpacingMax()
                + " lineSpacing=" + params.lineSpacingMin() + ".." + params.lineSpacingMax()
                + " thickness=" + params.planeThicknessMin() + ".." + params.planeThicknessMax()
                + " minPlaneNy=" + round(params.minPlaneNy(), 3)
                + " blocksPerChunk=" + params.blocksPerChunk()
                + " avgBlocksPerChunk=" + round(averageBlocksPerChunk(dimensionId, params, 4), 1);
    }

    /**
     * Average number of block writes of one chunk over a {@code sampleChunks × sampleChunks} square of
     * chunks starting at chunk {@code (0,0)}.
     *
     * <p>Deterministic (the geometry is a pure function of the id and the params), used by the
     * diagnostics summary and pinned by the M39 density test. The sample is small so that
     * {@code /infinity info} stays cheap.
     */
    public static double averageBlocksPerChunk(int dimensionId, LinePlaneParams params,
                                               int sampleChunks) {
        int size = Math.max(1, sampleChunks);
        long total = 0L;
        int count = 0;
        for (int chunkX = 0; chunkX < size; chunkX++) {
            for (int chunkZ = 0; chunkZ < size; chunkZ++) {
                total += writeChunk(dimensionId, chunkX, chunkZ, params, params.blocksPerChunk(),
                        (familyIndex, objectKey, x, y, z) -> { }).blocks();
                count++;
            }
        }
        return count == 0 ? 0.0D : total / (double) count;
    }

    /** Formats a double with the given decimals, truncating locale-specific separators. */
    private static String round(double value, int decimals) {
        double scale = Math.pow(10.0D, decimals);
        double rounded = Math.round(value * scale) / scale;
        String text = Double.toString(rounded);
        return text;
    }

    /**
     * Mutable counter/truncation state of one chunk; stops the enumeration once the cap is hit.
     *
     * <h2>Why the writer de-duplicates</h2>
     * The families are independent: a slanted plane and a vertical line (or two planes with different
     * normals) can legitimately cross, and where they do, both enumeration passes emit the <b>same</b>
     * block. Writing it twice is harmless for the terrain (the second {@code setBlock} stores the same
     * state) but it is not free: it burns the per-chunk block budget and it would make a
     * {@code /infinity sample} count — and this class' own contract — report more blocks than the chunk
     * really contains. The first {@code maxBlocks} positions are therefore tracked in a small primitive
     * set and a repeat is dropped (and not counted).
     *
     * <p>The set is a {@code long} hash of {@code (x, z, y)} inside the chunk plus its own open
     * addressing: at most {@code maxBlocks} entries, i.e. a few tens of KB per chunk and no boxing.
     * The <b>first</b> family that emits a position wins, which is what makes the material of a
     * shared block deterministic (families are enumerated in generation order).
     */
    private static final class Writer {
        private final int maxBlocks;
        private final FamilySink sink;
        /** Open-addressed position set: {@code 0} = empty, otherwise {@code mix + 1}. */
        private long[] seen;
        private int seenCount;
        private int blocks;
        private boolean truncated;

        private Writer(int maxBlocks, FamilySink sink) {
            this.maxBlocks = Math.max(0, maxBlocks);
            this.sink = sink;
            // 2x load factor headroom, rounded up to a power of two.
            int capacity = 16;
            while (capacity < Math.max(16, this.maxBlocks * 2)) {
                capacity <<= 1;
            }
            this.seen = new long[capacity];
        }

        private void put(int familyIndex, long objectKey, int x, int y, int z) {
            if (this.blocks >= this.maxBlocks) {
                this.truncated = true;
                return;
            }
            if (!this.markSeen(x, y, z)) {
                return;             // the same block was already written by another family
            }
            this.sink.block(familyIndex, objectKey, x, y, z);
            this.blocks++;
        }

        /** @return {@code true} when this position was new (and is now recorded) */
        private boolean markSeen(int x, int y, int z) {
            long key = positionKey(x, y, z);
            int mask = this.seen.length - 1;
            int slot = (int) (key & mask);
            while (true) {
                long entry = this.seen[slot];
                if (entry == 0L) {
                    this.seen[slot] = key;
                    this.seenCount++;
                    if (this.seenCount * 2 > this.seen.length) {
                        this.grow();
                    }
                    return true;
                }
                if (entry == key) {
                    return false;
                }
                slot = (slot + 1) & mask;
            }
        }

        private void grow() {
            long[] old = this.seen;
            long[] larger = new long[old.length << 1];
            int mask = larger.length - 1;
            for (long entry : old) {
                if (entry == 0L) {
                    continue;
                }
                int slot = (int) (entry & mask);
                while (larger[slot] != 0L) {
                    slot = (slot + 1) & mask;
                }
                larger[slot] = entry;
            }
            this.seen = larger;
        }

        /**
         * A position key that is never {@code 0}.
         *
         * <p>SplitMix64 over the three coordinates: collisions only cost one wrongly dropped block in
         * theory, and they are astronomically unlikely for the working set of one chunk (birthday
         * bound ~1e-12 for a 64-bit space). The {@code +1} keeps {@code 0} as "empty".
         */
        private static long positionKey(int x, int y, int z) {
            long h = (long) x * 0x9E3779B97F4A7C15L
                    ^ (long) y * 0xC2B2AE3D27D4EB4FL
                    ^ (long) z * 0x165667B19E3779F9L;
            h ^= h >>> 30;
            h *= 0xBF58476D1CE4E5B9L;
            h ^= h >>> 27;
            h *= 0x94D049BB133111EBL;
            h ^= h >>> 31;
            return h == 0L ? 1L : h;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Plane enumeration
    // ---------------------------------------------------------------------------------------

    /**
     * One plane family: enumerate the planes whose distance falls into this chunk's value range
     * {@code f = n·p}, then walk the 16×16 columns and the (at most ~11 tall) y window that the
     * slab covers in each column. A plane block is written when the block <b>centre</b> satisfies
     * {@code |n·c - d| <= thickness/2}, so two adjacent chunks agree exactly on the border blocks
     * (each chunk only emits its own x/z range).
     */
    private static void writePlane(int familyIndex, Family family, LinePlaneParams params,
                                   int chunkX, int chunkZ, Writer writer) {
        double xLo = chunkX * 16 + 0.5D;
        double xHi = chunkX * 16 + 15.5D;
        double zLo = chunkZ * 16 + 0.5D;
        double zHi = chunkZ * 16 + 15.5D;
        double yLo = MIN_Y + 0.5D;
        double yHi = MAX_Y - 0.5D;
        double nx = family.x;
        double ny = family.y;
        double nz = family.z;
        // Extreme values of f over the box (the block-centre box) by choosing the far corner per axis.
        double fLo = nx * (nx >= 0.0D ? xLo : xHi) + ny * (ny >= 0.0D ? yLo : yHi)
                + nz * (nz >= 0.0D ? zLo : zHi);
        double fHi = nx * (nx >= 0.0D ? xHi : xLo) + ny * (ny >= 0.0D ? yHi : yLo)
                + nz * (nz >= 0.0D ? zHi : zLo);
        double jitter = positionJitter(family.spacing);
        double tMax = family.maxThickness();
        long kMin = (long) Math.floor((fLo - tMax / 2.0D - jitter - family.offsetA) / family.spacing)
                - 1L;
        long kMax = (long) Math.ceil((fHi + tMax / 2.0D + jitter - family.offsetA) / family.spacing)
                + 1L;
        if (kMax - kMin > 512L) {
            // Cannot happen with the shipped spacing bands (the box spans < 420 f-units); a guard so
            // a future parameter change can never turn into a long loop.
            return;
        }
        boolean horizontal = Math.abs(nx) < 1E-12D && Math.abs(nz) < 1E-12D;
        for (long k = kMin; k <= kMax; k++) {
            long planeSalt = Seeds.mix64(family.salt ^ k * GOLDEN);
            double d = family.offsetA + k * family.spacing
                    + (unit(planeSalt, 0) - 0.5D) * 2.0D * jitter;
            int span = params.planeThicknessMax() - params.planeThicknessMin() + 1;
            int thickness = params.planeThicknessMin()
                    + Math.min(span - 1, (int) Math.floor(unit(planeSalt, 1) * span));
            double half = thickness / 2.0D;
            if (d + half < fLo || d - half > fHi) {
                continue;
            }
            if (horizontal) {
                writeHorizontalPlane(familyIndex, planeSalt, family, d, half, chunkX, chunkZ,
                        writer);
            } else {
                writeTiltedPlane(familyIndex, planeSalt, family, d, half, chunkX, chunkZ, writer);
            }
            if (writer.truncated) {
                return;
            }
        }
    }

    /** Fast path of the (opt-in) horizontal floor family: every column has the same y window. */
    private static void writeHorizontalPlane(int familyIndex, long objectKey, Family family,
                                              double d, double half, int chunkX, int chunkZ,
                                              Writer writer) {
        double ny = family.y;
        int low = (int) Math.ceil((d - half) / ny - 0.5D);
        int high = (int) Math.floor((d + half) / ny - 0.5D);
        low = Math.max(MIN_Y, low);
        high = Math.min(MAX_Y - 1, high);
        int x0 = chunkX * 16;
        int z0 = chunkZ * 16;
        for (int y = low; y <= high; y++) {
            double centre = ny * (y + 0.5D);
            if (Math.abs(centre - d) > half + 1E-9D) {
                continue;
            }
            for (int z = z0; z < z0 + 16; z++) {
                for (int x = x0; x < x0 + 16; x++) {
                    writer.put(familyIndex, objectKey, x, y, z);
                }
                if (writer.truncated) {
                    return;
                }
            }
        }
    }

    /** General plane: per column solve the y window from {@code |n·c - d| <= half}. */
    private static void writeTiltedPlane(int familyIndex, long objectKey, Family family,
                                          double d, double half, int chunkX, int chunkZ,
                                          Writer writer) {
        double nx = family.x;
        double ny = family.y;
        double nz = family.z;
        double invNy = 1.0D / ny;
        double yWindow = half / Math.abs(ny);
        int x0 = chunkX * 16;
        int z0 = chunkZ * 16;
        for (int x = x0; x < x0 + 16; x++) {
            double baseX = nx * (x + 0.5D);
            for (int z = z0; z < z0 + 16; z++) {
                double centreY = (d - baseX - nz * (z + 0.5D)) * invNy;
                int low = (int) Math.ceil(centreY - yWindow - 0.5D);
                int high = (int) Math.floor(centreY + yWindow - 0.5D);
                if (low < MIN_Y) {
                    low = MIN_Y;
                }
                if (high > MAX_Y - 1) {
                    high = MAX_Y - 1;
                }
                for (int y = low; y <= high; y++) {
                    double value = nx * (x + 0.5D) + ny * (y + 0.5D) + nz * (z + 0.5D);
                    if (Math.abs(value - d) <= half + 1E-9D) {
                        writer.put(familyIndex, objectKey, x, y, z);
                    }
                }
                if (writer.truncated) {
                    return;
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Line enumeration
    // ---------------------------------------------------------------------------------------

    /**
     * One line family: build the perpendicular lattice {@code o = u·(offsetA + ku·s) + v·(offsetB +
     * kv·s)}, clip each lattice line to this chunk's box (parametric slab clip) and walk the
     * dominant axis, emitting the few blocks of the cross section whose centre is within the line's
     * (jittered) radius.
     */
    private static void writeLine(int familyIndex, Family family, LinePlaneParams params,
                                  int chunkX, int chunkZ, Writer writer) {
        double ax = family.x;
        double ay = family.y;
        double az = family.z;
        // Perpendicular basis: u = normalize(a × ref), v = a × u (already unit because a ⟂ u).
        double refX = 0.0D;
        double refY = 0.0D;
        double refZ = 0.0D;
        if (Math.abs(ay) < 0.9D) {
            refY = 1.0D;
        } else {
            refX = 1.0D;
        }
        double ux = ay * refZ - az * refY;
        double uy = az * refX - ax * refZ;
        double uz = ax * refY - ay * refX;
        double uLength = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (uLength < 1E-9D) {
            return;
        }
        ux /= uLength;
        uy /= uLength;
        uz /= uLength;
        double vx = ay * uz - az * uy;
        double vy = az * ux - ax * uz;
        double vz = ax * uy - ay * ux;

        int x0 = chunkX * 16;
        int z0 = chunkZ * 16;
        double radiusMax = family.base * params.lineRadiusMaxFactor();
        double margin = radiusMax + 1.0D;
        double xLo = x0 + 0.5D - margin;
        double xHi = x0 + 15.5D + margin;
        double yLo = MIN_Y + 0.5D - margin;
        double yHi = MAX_Y - 0.5D + margin;
        double zLo = z0 + 0.5D - margin;
        double zHi = z0 + 15.5D + margin;

        double uMin = Double.POSITIVE_INFINITY;
        double uMax = Double.NEGATIVE_INFINITY;
        double vMin = Double.POSITIVE_INFINITY;
        double vMax = Double.NEGATIVE_INFINITY;
        for (int corner = 0; corner < 8; corner++) {
            double px = (corner & 1) == 0 ? xLo : xHi;
            double py = (corner & 2) == 0 ? yLo : yHi;
            double pz = (corner & 4) == 0 ? zLo : zHi;
            double du = ux * px + uy * py + uz * pz;
            double dv = vx * px + vy * py + vz * pz;
            if (du < uMin) {
                uMin = du;
            }
            if (du > uMax) {
                uMax = du;
            }
            if (dv < vMin) {
                vMin = dv;
            }
            if (dv > vMax) {
                vMax = dv;
            }
        }
        double jitter = lineJitter(family.spacing);
        long kuMin = (long) Math.floor((uMin - family.offsetA - jitter) / family.spacing) - 1L;
        long kuMax = (long) Math.ceil((uMax - family.offsetA + jitter) / family.spacing) + 1L;
        long kvMin = (long) Math.floor((vMin - family.offsetB - jitter) / family.spacing) - 1L;
        long kvMax = (long) Math.ceil((vMax - family.offsetB + jitter) / family.spacing) + 1L;
        if (kuMax - kuMin > 512L || kvMax - kvMin > 512L) {
            return;
        }
        double[] boxLo = {xLo, yLo, zLo};
        double[] boxHi = {xHi, yHi, zHi};
        double[] direction = {ax, ay, az};
        for (long ku = kuMin; ku <= kuMax; ku++) {
            for (long kv = kvMin; kv <= kvMax; kv++) {
                long lineSalt = Seeds.mix64(family.salt ^ ku * GOLDEN ^ kv * MIX_2);
                double ou = family.offsetA + ku * family.spacing
                        + (unit(lineSalt, 0) - 0.5D) * 2.0D * jitter;
                double ov = family.offsetB + kv * family.spacing
                        + (unit(lineSalt, 1) - 0.5D) * 2.0D * jitter;
                double ox = ou * ux + ov * vx;
                double oy = ou * uy + ov * vy;
                double oz = ou * uz + ov * vz;
                double radius = family.base
                        * (params.lineRadiusMinFactor()
                                + (params.lineRadiusMaxFactor() - params.lineRadiusMinFactor())
                                        * unit(lineSalt, 2));
                double tLo = Double.NEGATIVE_INFINITY;
                double tHi = Double.POSITIVE_INFINITY;
                boolean miss = false;
                for (int axis = 0; axis < 3; axis++) {
                    double a = direction[axis];
                    double o = axis == 0 ? ox : axis == 1 ? oy : oz;
                    if (Math.abs(a) < 1E-9D) {
                        if (o < boxLo[axis] || o > boxHi[axis]) {
                            miss = true;
                            break;
                        }
                        continue;
                    }
                    double t1 = (boxLo[axis] - o) / a;
                    double t2 = (boxHi[axis] - o) / a;
                    if (t1 > t2) {
                        double swap = t1;
                        t1 = t2;
                        t2 = swap;
                    }
                    if (t1 > tLo) {
                        tLo = t1;
                    }
                    if (t2 < tHi) {
                        tHi = t2;
                    }
                    if (tLo > tHi) {
                        miss = true;
                        break;
                    }
                }
                if (miss) {
                    continue;
                }
                // Dominant axis: walk it in one-block steps; the other two axes are the cross section.
                int dominant = 0;
                for (int axis = 1; axis < 3; axis++) {
                    if (Math.abs(direction[axis]) > Math.abs(direction[dominant])) {
                        dominant = axis;
                    }
                }
                double dDom = direction[dominant];
                double oDom = dominant == 0 ? ox : dominant == 1 ? oy : oz;
                double cAtLo = oDom + dDom * tLo;
                double cAtHi = oDom + dDom * tHi;
                double cMin = Math.min(cAtLo, cAtHi) - radiusMax - 1.0D;
                double cMax = Math.max(cAtLo, cAtHi) + radiusMax + 1.0D;
                int indexLow = (int) Math.ceil(cMin - 0.5D);
                int indexHigh = (int) Math.floor(cMax - 0.5D);
                int axisA = dominant == 0 ? 1 : 0;
                int axisB = dominant == 2 ? 1 : 2;
                for (int index = indexLow; index <= indexHigh; index++) {
                    double t = (index + 0.5D - oDom) / dDom;
                    double pa = (axisA == 0 ? ox : axisA == 1 ? oy : oz) + direction[axisA] * t;
                    double pb = (axisB == 0 ? ox : axisB == 1 ? oy : oz) + direction[axisB] * t;
                    int aLow = (int) Math.floor(pa - radiusMax - 0.5D);
                    int aHigh = (int) Math.ceil(pa + radiusMax + 0.5D);
                    int bLow = (int) Math.floor(pb - radiusMax - 0.5D);
                    int bHigh = (int) Math.ceil(pb + radiusMax + 0.5D);
                    for (int bi = bLow; bi <= bHigh; bi++) {
                        for (int ai = aLow; ai <= aHigh; ai++) {
                            int blockX;
                            int blockY;
                            int blockZ;
                            if (dominant == 0) {
                                blockX = index;
                                blockY = axisA == 1 ? ai : bi;
                                blockZ = axisA == 1 ? bi : ai;
                            } else if (dominant == 1) {
                                blockY = index;
                                blockX = axisA == 0 ? ai : bi;
                                blockZ = axisA == 0 ? bi : ai;
                            } else {
                                blockZ = index;
                                blockX = axisA == 0 ? ai : bi;
                                blockY = axisA == 0 ? bi : ai;
                            }
                            if (blockX < x0 || blockX >= x0 + 16
                                    || blockZ < z0 || blockZ >= z0 + 16
                                    || blockY < MIN_Y || blockY >= MAX_Y) {
                                continue;
                            }
                            double wx = blockX + 0.5D - ox;
                            double wy = blockY + 0.5D - oy;
                            double wz = blockZ + 0.5D - oz;
                            double projection = wx * ax + wy * ay + wz * az;
                            double ex = wx - ax * projection;
                            double ey = wy - ay * projection;
                            double ez = wz - az * projection;
                            if (ex * ex + ey * ey + ez * ez <= (radius + 1E-9D) * (radius + 1E-9D)) {
                                writer.put(familyIndex, lineSalt, blockX, blockY, blockZ);
                            }
                        }
                        if (writer.truncated) {
                            return;
                        }
                    }
                    if (writer.truncated) {
                        return;
                    }
                }
            }
            if (writer.truncated) {
                return;
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Hashes / helpers
    // ---------------------------------------------------------------------------------------

    /** Position jitter of one plane inside a family: at most {@code spacing/8}, capped at 12 blocks. */
    static double positionJitter(double spacing) {
        return Math.min(spacing / 8.0D, 12.0D);
    }

    /** Position jitter of one line inside a family: at most {@code spacing/12}, capped at 6 blocks. */
    static double lineJitter(double spacing) {
        return Math.min(spacing / 12.0D, 6.0D);
    }

    /** One of several independent {@code [0,1)} draws derived from a family/line hash. */
    static double unit(long state, int draw) {
        return (Seeds.mix64(state + GOLDEN * (draw + 1L)) >>> 11) * 0x1.0p-53;
    }

    /** The low 31 bits of a draw, for an integer range pick (non-negative). */
    static int unitBits(long state, int draw) {
        return (int) (Seeds.mix64(state + GOLDEN * (draw + 1L)) >>> 33);
    }
}
