package net.jhjack.infinity.worldgen.shape;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.worldgen.feature.DecorationTargetTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * 20w14inf's {@code ShapeFeature}: fills one solid of a given metric with a material.
 *
 * <p>Original (1.16, deobfuscated) body, reproduced line by line:
 *
 * <pre>
 * float radius = Mth.lerp(random.nextFloat(), config.radiusMin, config.radiusMax);
 * int i = Mth.ceil(radius);
 * BlockPos.betweenClosedStream(origin.offset(-i,-i,-i), origin.offset(i,i,i))
 *     .filter(p -&gt; config.metric.distance(p, origin) &lt; radius)
 *     .forEach(p -&gt; setBlock(level, p, config.material.getState(random, p)));
 * </pre>
 *
 * <p>The three metrics give the wiki's three solids — sphere, octahedron (L1 ball) and cube (L∞
 * ball) — and the radius lottery {@code 1 + nextFloat()*5} … {@code min(that + nextFloat()*10, 15)}
 * gives the 1..15 block radius the wiki reports. Material RNG is consumed <b>once per placed
 * block</b>, in the original iteration order (x fastest, then y, then z), so a weighted material is
 * reproducible.
 *
 * <p>26.3's {@link Feature} is a behaviour interface (the configuration lives in the record), which
 * is why this class can be instantiated directly as {@code new ShapeFeature(...)} and wrapped in
 * {@code Holder.direct(...)} by the runtime feature lists — no {@code configured_feature} JSON and no
 * dynamic registry entry are required.
 *
 * <h2>26.3 cost, and the {@code shapeMaxBlocks} cap</h2>
 * The 1.16 body was a chunk-array write per block. In 26.3 every {@code setBlock(..., 3)} also feeds
 * the light engine and the neighbour-update queue, on a worldgen worker thread, which is one to two
 * orders of magnitude slower. A single {@code chessboard} shape of radius 15 is 24,389 writes, and a
 * 49× {@code dungeons} decorator turns that into 1.2 million writes <b>for one chunk</b> — the
 * "seconds to build, then 1 TPS" the user reported. See {@link ShapeCost} for the measured table.
 *
 * <p>The 26.3 entry point ({@link #place(WorldGenLevel, ChunkGenerator, RandomSource, BlockPos)})
 * therefore stops writing after {@code shapeMaxBlocks} blocks (default
 * {@link ShapeCost#DEFAULT_MAX_BLOCKS}) and logs one WARN per dimension the first time it clips. The
 * cap only removes <b>writes</b>: the material RNG is still drawn for every candidate position, so the
 * stream — and with it every later feature of the same chunk — stays bit-for-bit identical to the
 * uncapped run. {@code -Dinfinity.shapeMaxBlocks=0} restores 20w14's unlimited cost.
 *
 * <p>The pre-existing 7-argument static entry point stays <b>uncapped</b>: it is what the hand-authored
 * G-series dimensions call (G06 places exactly one fixed shape per chunk, which is a bounded, intended
 * cost and part of their content). Random dimensions always go through the {@link Feature} entry point
 * and are therefore capped.
 */
public record ShapeFeature(ShapeMaterial material, ShapeMetric metric, float radiusMin, float radiusMax)
        implements Feature {

    /** Placements logged at INFO this session; shapes are rare enough that a bounded burst is fine. */
    private static final java.util.concurrent.atomic.AtomicInteger PLACED =
            new java.util.concurrent.atomic.AtomicInteger();
    /** How many placements to log before going quiet (diagnostics for the M4b report). */
    private static final int MAX_LOGGED = 40;

    /** Dimensions that already reported a clipped shape (one WARN per dimension, bounded memory). */
    private static final Set<String> CLIP_REPORTED = ConcurrentHashMap.newKeySet();
    /** Upper bound of {@link #CLIP_REPORTED}; a server cannot build this many levels anyway. */
    private static final int MAX_CLIP_REPORTS = 2048;

    /**
     * How many features the shape search follows before giving up (a data-pack feature could nest
     * arbitrarily deep).
     */
    private static final int MAX_VISITED_FEATURES = 64;

    /** How many distinct shapes one feature tree may contribute to a cost estimate. */
    private static final int MAX_SHAPES = 16;

    /** Memoised {@code shapeMaxBlocks} (see {@link #blockCap()}); {@code MIN_VALUE} = not resolved. */
    private static volatile int blockCap = Integer.MIN_VALUE;

    /** {@code ShapeConfiguration.CODEC} equivalent; the type name is registered in {@code FEATURE_TYPE}. */
    public static final MapCodec<ShapeFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    ShapeMaterial.CODEC.fieldOf("material").forGetter(ShapeFeature::material),
                    Codec.STRING.xmap(ShapeMetric::fromId, ShapeMetric::id)
                            .fieldOf("metric").forGetter(ShapeFeature::metric),
                    Codec.FLOAT.fieldOf("radius_min").forGetter(ShapeFeature::radiusMin),
                    Codec.FLOAT.fieldOf("radius_max").forGetter(ShapeFeature::radiusMax)
            ).apply(instance, ShapeFeature::new));

    public ShapeFeature {
        if (material == null) {
            throw new IllegalArgumentException("shape material must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("shape metric must not be null");
        }
        if (radiusMin <= 0.0F || radiusMax < radiusMin) {
            throw new IllegalArgumentException(
                    "invalid shape radius range: " + radiusMin + ".." + radiusMax);
        }
    }

    @Override
    public MapCodec<ShapeFeature> codec() {
        return CODEC;
    }

    /**
     * The 26.3 feature entry point: capped by {@code shapeMaxBlocks} (default
     * {@value ShapeCost#DEFAULT_MAX_BLOCKS} block writes, {@code 0} disables the cap).
     */
    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random,
                         BlockPos origin) {
        place(level, random, origin, material, metric, radiusMin, radiusMax, blockCap());
        return true;
    }

    // ---------------------------------------------------------------------------------------
    // Static bodies
    // ---------------------------------------------------------------------------------------

    /**
     * The original body, <b>uncapped</b>.
     *
     * <p>Kept for the G-series generators ({@code G06ShapesGenerator#placeShapes}): they place one
     * shape per chunk by construction, so there is no multiplier to cap and their geometry is part of
     * the dimension's content. Random dimensions go through {@link #place(WorldGenLevel, ChunkGenerator,
     * RandomSource, BlockPos)} instead.
     */
    public static void place(WorldGenLevel level, RandomSource random, BlockPos origin,
                             ShapeMaterial material, ShapeMetric metric,
                             float radiusMin, float radiusMax) {
        place(level, random, origin, material, metric, radiusMin, radiusMax, ShapeCost.NO_CAP);
    }

    /**
     * The body with a block-write cap.
     *
     * <p>{@code maxBlocks <= 0} writes everything (20w14 behaviour). The cap only affects
     * {@code setBlock}: the material draw happens for every surviving candidate in the original
     * iteration order, so the RNG stream does not depend on the cap and two runs with different caps
     * place exactly the same blocks up to the cut-off.
     *
     * @param maxBlocks maximum number of block writes for this one placement, or
     *                  {@link ShapeCost#NO_CAP}
     */
    public static void place(WorldGenLevel level, RandomSource random, BlockPos origin,
                             ShapeMaterial material, ShapeMetric metric,
                             float radiusMin, float radiusMax, int maxBlocks) {
        float radius = Mth.lerp(random.nextFloat(), radiusMin, radiusMax);
        int extent = Mth.ceil(radius);
        if (PLACED.incrementAndGet() <= MAX_LOGGED) {
            InfinityMod.LOGGER.info(
                    "[shape] {} at {} radius={} range={}..{} material={} cap={}",
                    metric.id(), origin, String.format(java.util.Locale.ROOT, "%.2f", radius),
                    radiusMin, radiusMax, material.type(), capName(maxBlocks));
        }
        boolean cap = ShapeCost.capped(maxBlocks);
        // M17: a solid volume of non-occluding blocks (flower pots, walls, glass panes) is millions
        // of visible quads. Shapes in a random dimension write only their shell and only opaque full
        // blocks; the draw below is still consumed for every candidate, so the RNG stream is
        // unchanged. See InfinityConfig#SHAPE_OPTIMIZE_KEY.
        boolean randomWorld = RandomDimensions.isRandomDimension(level);
        boolean optimize = InfinityConfig.shapeOptimize() && randomWorld;
        int written = 0;
        boolean clipped = false;
        int minY = level.getMinY();
        int maxY = minY + level.getHeight();
        // Original iteration order: x fastest, then y, then z (BlockPos.betweenClosed in 1.16).
        for (int dz = -extent; dz <= extent; dz++) {
            for (int dy = -extent; dy <= extent; dy++) {
                for (int dx = -extent; dx <= extent; dx++) {
                    if (metric.distance(dx, dy, dz) >= radius) {
                        continue;
                    }
                    int x = origin.getX() + dx;
                    int y = origin.getY() + dy;
                    int z = origin.getZ() + dz;
                    if (y < minY || y >= maxY) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, y, z);
                    // Drawn unconditionally: keeping the draw keeps the RNG stream (and therefore every
                    // later feature of this chunk) identical whether the cap clips or not.
                    BlockState state = material.stateAt(random, pos);
                    if (optimize) {
                        state = ShapeMaterial.shapeOptimizeFallback(material, state);
                        if (isInterior(metric, dx, dy, dz, radius, origin.getY(), minY, maxY)) {
                            // Interior of an opaque shell: invisible from outside, millions of quads
                            // saved. The RNG draw above already happened, so determinism is intact.
                            continue;
                        }
                    }
                    if (cap && written >= maxBlocks) {
                        clipped = true;
                        continue;
                    }
                    if (level instanceof net.minecraft.server.level.WorldGenRegion region
                            && !region.isWithinWriteZone(pos)) continue;
                    if (randomWorld || state.isAir()) {
                        BlockState existing = level.getBlockState(pos);
                        if (randomWorld && !DecorationTargetTest.canReplace(existing)) continue;
                        if (state.isAir()) {
                            // Air is a real material choice. Skip the no-op of clearing air.
                            if (existing.isAir()) continue;
                            state = Blocks.AIR.defaultBlockState();
                        }
                    }
                    level.setBlock(pos, state, 3);
                    written++;
                }
            }
        }
        if (clipped) {
            reportClip(level, metric, radius, maxBlocks, written);
        }
    }

    /**
     * True when all six face neighbours are also inside the shape.
     *
     * <p>Such a block is interior: with the opaque shell materials {@link ShapeMaterial#solidFallback}
     * enforces, no outside face can ever see it, so writing it only costs quads and lighting work.
     * Neighbours outside the build height count as outside, so the bottom and top of a shape that
     * reaches the world limit still get their shell.
     */
    private static boolean isInterior(ShapeMetric metric, int dx, int dy, int dz, float radius,
                                      int originY, int minY, int maxY) {
        int y = originY + dy;
        return y > minY && y < maxY - 1 && metric.farthestFaceDistance(dx, dy, dz) < radius;
    }

    // ---------------------------------------------------------------------------------------
    // Cap configuration / reporting
    // ---------------------------------------------------------------------------------------
    /**
     * The configured {@code shapeMaxBlocks}, resolved once per JVM.
     *
     * <p>Falls back to the documented default when the config cannot be read (a unit-test JVM has no
     * Fabric loader), so the shape path never throws because of a missing config file.
     */
    public static int blockCap() {
        int cached = blockCap;
        if (cached != Integer.MIN_VALUE) {
            return cached;
        }
        int resolved;
        try {
            resolved = InfinityConfig.shapeMaxBlocks();
        } catch (Throwable t) {
            resolved = ShapeCost.DEFAULT_MAX_BLOCKS;
        }
        blockCap = resolved;
        return resolved;
    }

    private static String capName(int maxBlocks) {
        return ShapeCost.capped(maxBlocks) ? Integer.toString(maxBlocks) : "none";
    }

    /** Logs the first clip of a dimension (exactly once), so a clipped world is never silent. */
    private static void reportClip(WorldGenLevel level, ShapeMetric metric, float radius,
                                   int maxBlocks, int written) {
        String dimension = dimensionName(level);
        if (CLIP_REPORTED.size() >= MAX_CLIP_REPORTS || !CLIP_REPORTED.add(dimension)) {
            return;
        }
        InfinityMod.LOGGER.warn("[perf] shape clipped in {}: {} r={} wrote {} block(s), capped by "
                        + "shapeMaxBlocks={} (logged once per dimension; "
                        + "-Dinfinity.shapeMaxBlocks=0 disables the cap)",
                dimension, metric.id(), String.format(java.util.Locale.ROOT, "%.2f", radius), written,
                maxBlocks);
    }

    /** {@code infinity:dim_<id>} for a {@link WorldGenLevel}, or {@code "?"} when unreadable. */
    private static String dimensionName(WorldGenLevel level) {
        try {
            ServerLevel serverLevel = level.getLevel();
            if (serverLevel == null) {
                return "?";
            }
            Identifier identifier = serverLevel.dimension().identifier();
            return identifier == null ? "?" : identifier.toString();
        } catch (Throwable t) {
            return "?";
        }
    }

    // ---------------------------------------------------------------------------------------
    // "Is this feature tree a shape?"
    // ---------------------------------------------------------------------------------------

    /**
     * Whether {@code feature} is, or contains (through a selector), a {@link ShapeFeature}.
     *
     * <p>20w14's {@code random_selector}, {@code simple_random_selector}, {@code random_boolean_selector}
     * and {@code decorated} features hold child features; a shape can therefore sit one or two levels
     * below the root of a draw. The decorator's {@code CountPlacement} multiplies the whole tree, so the
     * count cap of {@code DrawContext#drawDecorated()} has to look through the selectors instead of only
     * at the root. 26.3 exposes exactly this through {@link Feature#getSubFeatures()}.
     */
    public static boolean contains(Feature feature) {
        return !collect(feature).isEmpty();
    }

    /**
     * Every distinct {@link ShapeFeature} in {@code feature}'s sub-tree, in traversal order.
     *
     * <p>26.3's {@code getSubFeatures()} is <b>recursive</b>: a selector already reports its children's
     * children (verified against 26.3: a selector around a selector around a shape yields the shape
     * twice). The walk therefore de-duplicates by <b>identity</b> and stops after
     * {@value #MAX_VISITED_FEATURES} features, which makes the result stable for both a recursive and a
     * one-level {@code getSubFeatures()} implementation, and bounded for a self-referencing data-pack
     * feature.
     */
    public static List<ShapeFeature> collect(Feature feature) {
        if (feature == null) {
            return List.of();
        }
        java.util.Set<Feature> seen =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<Feature> pending = new java.util.ArrayDeque<>();
        List<ShapeFeature> found = new ArrayList<>(1);
        pending.add(feature);
        seen.add(feature);
        int visited = 0;
        while (!pending.isEmpty()
                && found.size() < MAX_SHAPES
                && visited++ < MAX_VISITED_FEATURES) {
            Feature current = pending.poll();
            if (current instanceof ShapeFeature shape) {
                found.add(shape);
                continue;
            }
            try (Stream<Holder<Feature>> children = current.getSubFeatures()) {
                java.util.Iterator<Holder<Feature>> iterator = children.iterator();
                while (iterator.hasNext()) {
                    Holder<Feature> child = iterator.next();
                    if (child == null) {
                        continue;
                    }
                    Feature value = child.value();
                    if (value != null && seen.add(value)) {
                        pending.add(value);
                    }
                }
            } catch (Throwable t) {
                // A data-pack feature with a broken sub-feature list is "no shapes here".
            }
        }
        return List.copyOf(found);
    }
}
