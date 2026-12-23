package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.worldgen.shape.ShapeCost;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.BlockColumnFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

/**
 * One feature draw of a 20w14 biome — the port's stand-in for
 * {@code Registry.FEATURE.getRandom(random).random(random).decorated(Registry.DECORATOR.getRandom(random).random(random))}.
 *
 * <p>A context owns the {@link RandomSource} of exactly one draw (see {@link Seeds}) and hands it to
 * the palette entry that builds the feature. Because the stream is per draw and not shared, a
 * palette entry may consume as many values as its 26.3 construction needs without shifting any
 * other draw; the original order inside the draw is still mirrored:
 *
 * <pre>
 * step            (drawn by the caller)
 * feature index   nextInt(75)
 * feature config  whatever the feature needs
 * decorator index nextInt(38)
 * decorator config
 * </pre>
 *
 * <h2>Nesting</h2>
 * 20w14's {@code random_selector}, {@code simple_random_selector}, {@code random_boolean_selector},
 * {@code random_random_selector} and {@code decorated} features hold <b>child</b> configured
 * features, and the child's own configuration is drawn from the same stream. {@link
 * #drawConfigured()} and {@link #drawDecorated()} reproduce that recursively; {@link #child()}
 * bounds the recursion so a pathological self-nesting provider cannot overflow the stack.
 */
public final class DrawContext {

    /** {@code Registry.FEATURE} size in 20w14 — the bound of the feature index draw. */
    public static final int FEATURE_COUNT = 75;

    /** {@code Registry.DECORATOR} size in 20w14 — the bound of the decorator index draw. */
    public static final int DECORATOR_COUNT = 38;

    /** 20w14's {@code GeneratedBiome} draws 32 features. */
    public static final int DRAW_COUNT = 32;

    /** Deepest nesting the port follows ({@code decorated} inside {@code random_selector} inside …). */
    private static final int MAX_DEPTH = 8;

    private final RandomSource random;
    private final int oldBiomeId;
    private final int drawIndex;
    private final int depth;

    /** Root feature index of the last completed draw; diagnostics only. */
    private int lastFeatureIndex = -1;
    /** Root decorator index of the last completed draw; diagnostics only. */
    private int lastDecoratorIndex = -1;

    /** Memoised {@code shapeMaxCount} (see {@link #configuredShapeMaxCount()}). */
    private static volatile int shapeMaxCount = Integer.MIN_VALUE;

    /** Memoised {@code columnModelMaxCount} (see {@link #configuredColumnModelMaxCount()}). */
    private static volatile int columnModelMaxCount = Integer.MIN_VALUE;

    public DrawContext(RandomSource random, int oldBiomeId, int drawIndex) {
        this(random, oldBiomeId, drawIndex, 0);
    }

    private DrawContext(RandomSource random, int oldBiomeId, int drawIndex, int depth) {
        this.random = random;
        this.oldBiomeId = oldBiomeId;
        this.drawIndex = drawIndex;
        this.depth = depth;
    }

    /** The draw's RNG — the only source palette entries may use. */
    public RandomSource random() {
        return random;
    }

    /** The 1.16 biome id this draw belongs to (diagnostics and per-biome salts). */
    public int oldBiomeId() {
        return oldBiomeId;
    }

    /** 0..{@value #DRAW_COUNT}-1, the position of this draw inside the biome. */
    public int drawIndex() {
        return drawIndex;
    }

    /** Whether child features may still be drawn (recursion guard). */
    public boolean canNest() {
        return depth < MAX_DEPTH;
    }

    /** A context that shares this stream but counts one nesting level. */
    public DrawContext child() {
        return new DrawContext(random, oldBiomeId, drawIndex, depth + 1);
    }

    // ---------------------------------------------------------------------------------------
    // What the original feature config factories draw
    // ---------------------------------------------------------------------------------------

    /**
     * {@code BlockStateProvider#random(random)} reduced to one concrete state, never air.
     *
     * <p>20w14's provider lottery is 3/4 constant (1/5 of which is air, which a feature then
     * ignores) and 1/4 a striped or weighted provider. Features that take a single state — iceberg,
     * end island, fill layer — therefore sample one state up front, exactly like the original's
     * {@code BlockStateConfiguration#safeRandom}.
     *
     * <p><b>Leaves are made persistent here.</b> 20w14 generates leaves with {@code persistent=false},
     * i.e. with {@code distance=7}, which means every leaf block in every generated tree becomes a
     * decaying leaf: 26.3 random-ticks it, drops a sapling/stick, then removes it. A random dimension
     * made of trees therefore turns into a permanent item-entity factory and lags the server to death
     * (user-reported). Forcing {@code PERSISTENT=true} on every leaf state handed to a feature keeps
     * the tree shape, stops {@code LeavesBlock#randomTick} from ever calling {@code decaying()}, and
     * costs nothing at generation time. This is a deliberate, user-approved deviation from 20w14;
     * {@code net.jhjack.infinity.mixin.LeavesBlockMixin} does the same for leaves that vanilla places
     * itself (or that a feature places from a {@link ShapeMaterial} provider, see {@link #material()}).
     */
    public BlockState safeState() {
        BlockState state = ShapeMaterial.pickSafe(random);
        if (state.isAir()) {
            return Blocks.STONE.defaultBlockState();
        }
        if (ShapeMaterial.expensiveInBulk(state)) return ShapeMaterial.solidFallback(state);
        return persistentLeaves(state);
    }

    /**
     * The full provider lottery, for features that can carry a provider.
     *
     * <p>See {@link #safeState()} for the persistent-leaf wrapper. This variant is for the
     * <b>bulk</b> features (a 16×16 fill layer, a radius-22 disk, an iceberg, a block pile): a single
     * random state repeated over hundreds of blocks is cheap when it is an opaque full block and
     * catastrophic when it is a glass pane, wall or flower pot, because none of those occlude and the
     * client then draws every one of them as a model. {@code ShapeMaterial#solidFallback} maps such a
     * state deterministically to an opaque full block; the RNG draw is unchanged, so the dimension's
     * determinism is preserved. See {@code InfinityConfig#SHAPE_OPTIMIZE_KEY}.
     */
    public BlockState bulkState() {
        return ShapeMaterial.terrainOrGlassFallback(safeState());
    }

    /**
     * The full provider lottery, for features that can carry a provider.
     *
     * <p>The provider is wrapped so that any leaf state it produces is persistent as well: a
     * {@code ShapeFeature}'s material is drawn from the same 1.16 safe-block pool as
     * {@link #safeState()}, and a sphere of decaying leaves would spam items exactly like a tree
     * would. The wrapper consumes the delegate's RNG stream unchanged, so the generated dimension is
     * bit-for-bit the same apart from the {@code PERSISTENT} property.
     *
     * <p>Note that {@code MiscGroup} draws its shape/char materials through
     * {@code RandomFeatureFactory} rather than through this method, so this wrapper is the
     * belt-and-braces layer; {@code LeavesBlockMixin} is what guarantees that no leaf inside an
     * {@code infinity:dim_<id>} dimension ever decays, whichever code path placed it.
     */
    public ShapeMaterial material() {
        ShapeMaterial material = ShapeMaterial.random(random);
        return new PersistentLeavesMaterial(material);
    }

    /**
     * {@code state} with {@code LeavesBlock.PERSISTENT=true} when it is a leaf block, unchanged
     * otherwise.
     *
     * <p>{@code hasProperty} (not {@code instanceof LeavesBlock}) is the test because a data-pack block
     * may extend leaves; the property is the actual contract {@code randomTick} checks.
     */
    public static BlockState persistentLeaves(BlockState state) {
        if (state == null || !state.hasProperty(LeavesBlock.PERSISTENT)) {
            return state;
        }
        if (Boolean.TRUE.equals(state.getValue(LeavesBlock.PERSISTENT))) {
            return state;
        }
        return state.setValue(LeavesBlock.PERSISTENT, Boolean.TRUE);
    }

    /** Wraps a feature in the placement-less {@link PlacedFeature} the palette returns. */
    public PlacedFeature of(Feature feature) {
        return new PlacedFeature(Holder.direct(feature), List.of());
    }

    // ---------------------------------------------------------------------------------------
    // Nesting
    // ---------------------------------------------------------------------------------------

    /** {@code Registry.FEATURE.getRandom(random).random(random)} — a child feature. */
    public PlacedFeature drawConfigured() {
        if (!canNest()) {
            return of(new net.minecraft.world.level.levelgen.feature.NoOpFeature());
        }
        int drawn = random.nextInt(FEATURE_COUNT);
        // M39 feature.weight.*: a post-draw, deterministic remap of the already drawn index. The RNG
        // stream is untouched (the remap uses its own SplitMix64 stream keyed by biome/draw/depth),
        // and with the default weights (all 1) the function is the identity.
        int index = PlanTuning.remapFeatureIndex(drawn, remapSalt());
        if (FeatureBalance.canopy(index) && PlanTuning.balanceFamilies()) {
            // Include the actual draw in the salt. Siblings share drawIndex and depth.
            index = FeatureBalance.choose(index, remapSalt() ^ ((long) drawn << 32),
                    PlanTuning.featureWeightShape() > 0);
        }
        PlacedFeature feature = FeaturePalette.create(index, child());
        lastFeatureIndex = index;
        return feature;
    }

    /** Per-draw salt of the M39 feature-index remap ({@code mix64(biome, draw, depth)} domain). */
    private long remapSalt() {
        long seed = (long) oldBiomeId * 0x9E3779B97F4A7C15L + drawIndex + (long) depth * 131L;
        return Seeds.mix64(seed ^ 0x5245_4D41_505F_444CL); // "REMAP_DL"
    }

    /**
     * {@code ….decorated(Registry.DECORATOR.getRandom(random).random(random))} — a child feature
     * with its own decorator, which is what {@code decorated} stores.
     *
     * <h2>{@code shapeMaxCount}</h2>
     * When the drawn feature is — or contains, through a selector — a {@link ShapeFeature}, the
     * decorator's {@code CountPlacement} is clamped to {@link #configuredShapeMaxCount()} placements
     * (default {@link ShapeCost#DEFAULT_MAX_COUNT}, {@code 0} disables the cap). The clamp happens
     * <b>after</b> {@link DecoratorPalette#build(int, RandomSource)} has drawn the decorator's
     * configuration and only lowers the value the provider samples, so the RNG stream is unchanged.
     *
     * <p>This is the 49× multiplier of the original: the shape and the decorator are drawn
     * independently ({@code 1/75} × {@code dungeons} 10–49), so a shape draw can fill its solid 49
     * times per chunk. Every other feature keeps 20w14's density unchanged.
     */
    public PlacedFeature drawDecorated() {
        PlacedFeature inner = drawConfigured();
        if (!canNest()) {
            return inner;
        }
        int decorator = random.nextInt(DECORATOR_COUNT);
        List<PlacementModifier> outer = DecoratorPalette.build(decorator, random);
        int cap = configuredShapeMaxCount();
        // Only the top-level decorator can multiply a feature: a nested one is reduced to its filters
        // by DecoratorPalette#anchored below, so its count is dropped anyway.
        if (depth == 0 && cap > 0 && ShapeFeature.contains(inner.feature().value())) {
            outer = DecoratorPalette.clampCounts(outer, cap);
        }
        // M17: a column of a model-heavy material (glass pane, wall, flower pot, ...) repeated by a
        // count decorator is thousands of visible models per chunk. The material stays random (the
        // user explicitly wanted pane/vine columns), only that column's density is bounded.
        if (depth == 0 && FeatureBalance.canopy(lastFeatureIndex) && PlanTuning.balanceFamilies()) {
            outer = DecoratorPalette.clampCounts(outer, 6);
        }
        if (depth == 0 && isModelHeavyColumn(inner.feature().value())) {
            int columnCap = configuredColumnModelMaxCount();
            if (columnCap > 0) {
                outer = DecoratorPalette.clampCounts(outer, columnCap);
            }
        }
        if (depth > 0) {
            // Nested draw: keep the decorator's filters but drop the position-moving modifiers, so
            // the second spread cannot push the feature outside the write radius (see
            // DecoratorPalette#anchored).
            outer = DecoratorPalette.anchored(outer);
        }
        lastDecoratorIndex = decorator;
        return new PlacedFeature(inner.feature(), concat(outer, inner.placement()));
    }

    /**
     * The effective {@code shapeMaxCount}, resolved once per JVM.
     *
     * <p>Falls back to the documented default when the config cannot be read (a unit-test JVM has no
     * Fabric loader); the draw path must never throw because of a missing config file.
     */
    public static int configuredShapeMaxCount() {
        int cached = shapeMaxCount;
        if (cached != Integer.MIN_VALUE) {
            return cached;
        }
        int resolved;
        try {
            resolved = InfinityConfig.shapeMaxCount();
        } catch (Throwable t) {
            resolved = ShapeCost.DEFAULT_MAX_COUNT;
        }
        shapeMaxCount = resolved;
        return resolved;
    }

    /**
     * The effective {@code columnModelMaxCount}, resolved once per JVM; {@code 0} disables the cap.
     *
     * <p>Only used for columns whose material is model-heavy (see {@link #isModelHeavyColumn}); an
     * ordinary stone/wool column keeps 20w14's decorator density.
     */
    public static int configuredColumnModelMaxCount() {
        int cached = columnModelMaxCount;
        if (cached != Integer.MIN_VALUE) {
            return cached;
        }
        int resolved;
        try {
            resolved = InfinityConfig.columnModelMaxCount();
        } catch (Throwable t) {
            resolved = InfinityConfig.DEFAULT_COLUMN_MODEL_MAX_COUNT;
        }
        columnModelMaxCount = resolved;
        return resolved;
    }

    /**
     * True when {@code feature} is a {@link BlockColumnFeature} whose material is model-heavy.
     *
     * <p>{@link RandomColumns} builds exactly one layer with a {@link SimpleStateProvider}, which is
     * the only form this check needs to understand; any other provider (weighted/rainbow) is left
     * alone because its per-placement cost is not a single repeated model.
     */
    public static boolean isModelHeavyColumn(Feature feature) {
        if (!(feature instanceof BlockColumnFeature column)) {
            return false;
        }
        for (BlockColumnFeature.Layer layer : column.layers()) {
            BlockStateProvider provider = layer.state().value();
            if (provider instanceof SimpleStateProvider simple
                    && ShapeMaterial.isModelHeavy(simple.state())) {
                return true;
            }
        }
        return false;
    }

    /** The 20w14 feature index of the most recently completed {@link #drawConfigured()}, or -1. */
    public int lastFeatureIndex() {
        return lastFeatureIndex;
    }

    /** The 20w14 decorator index of the most recently completed {@link #drawDecorated()}, or -1. */
    public int lastDecoratorIndex() {
        return lastDecoratorIndex;
    }

    /** {@code outer + inner}: the outer decorator positions, the inner one refines. */
    public static List<PlacementModifier> concat(List<PlacementModifier> outer,
                                                 List<PlacementModifier> inner) {
        if (outer.isEmpty()) {
            return inner;
        }
        if (inner.isEmpty()) {
            return outer;
        }
        List<PlacementModifier> all = new ArrayList<>(outer.size() + inner.size());
        all.addAll(outer);
        all.addAll(inner);
        return List.copyOf(all);
    }

    // ---------------------------------------------------------------------------------------
    // Persistent leaves
    // ---------------------------------------------------------------------------------------

    /**
     * A {@link ShapeMaterial} that maps every state it hands out through
     * {@link DrawContext#persistentLeaves(BlockState)}.
     *
     * <p>Only {@link #stateAt} and {@link #states()} need mapping; the weights and the provider type
     * are passed through untouched so a serialised {@code ShapeFeature} still round-trips. The RNG
     * usage is exactly the delegate's, which is what keeps the generated dimension deterministic.
     */
    private record PersistentLeavesMaterial(ShapeMaterial delegate) implements ShapeMaterial {

        @Override
        public String type() {
            return delegate.type();
        }

        @Override
        public List<BlockState> states() {
            List<BlockState> mapped = new ArrayList<>(delegate.states().size());
            for (BlockState state : delegate.states()) {
                mapped.add(persistentLeaves(state));
            }
            return List.copyOf(mapped);
        }

        @Override
        public List<Integer> weights() {
            return delegate.weights();
        }

        @Override
        public BlockState stateAt(RandomSource random, BlockPos pos) {
            return persistentLeaves(delegate.stateAt(random, pos));
        }
    }
}
