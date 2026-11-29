package net.jhjack.infinity.worldgen.feature;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.ContentTuning;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The random-block palettes of the M39 decorative replacement (basalt pillars, coral palette) and
 * the two provider factories that {@code ModernFeatures} / {@code MiscGroup} call.
 *
 * <h2>The pool</h2>
 *
 * <p>{@link #plainPool(long, int)} derives a deterministic subset of 20w14's 436-entry
 * {@code SAFE_BLOCKS} pool ({@link GeneratorSpec#safePool()}): the seed picks indices with
 * SplitMix64, duplicates are skipped, and every state goes through
 * {@code BlockMapper.resolve -> ShapeMaterial.solidFallback -> }{@link #isPlaceable}. The result is
 * an opaque, non-block-entity, non-fluid full block — a decorative replacement of a basalt pillar
 * must never become a pane/wall/plant mesh or a ticker farm in a dimension the server generates
 * forever.
 *
 * <h2>The dyed families</h2>
 *
 * <p>20w14's {@code ColoredBlocks} has eight families of sixteen colours. The full-block families
 * are kept (wool, terracotta, glazed terracotta, concrete, concrete powder); carpet, stained glass
 * and glass panes are dropped because they are not occluding (see {@link #isPlaceable}). This
 * implements the user's worked example "玄武岩被替换成 16 色混凝土粉末".
 *
 * <p><b>Falling blocks:</b> concrete powder is a {@code FallingBlock}. It is deliberately kept in
 * the dyed families: random dimensions already freeze generation-time gravity ticks
 * ({@code GravityTickGuard} M36.8), so a generated powder block does not fall. If the operator
 * disables that guard the powder would settle into concrete, which is a cosmetic change, not a
 * crash. The <i>plain</i> pool excludes falling blocks defensively (the 1.16 safe pool has none
 * anyway).
 *
 * <h2>Determinism</h2>
 *
 * <p>Every method here is a pure function of its seed; the seeds are derived from the dimension's
 * modern-pick salt (basalt rebuild) or from the 20w14 per-draw RNG (coral palette), never from
 * wall-clock time or {@code Math.random()}.
 */
public final class BasaltCoralPalettes {

    /** Domain salt of the plain-pool subset draw. */
    private static final long POOL_SALT = 0x50414C455454455FL;   // "PALETTE_"

    /** Domain salt of the basalt palette (keeps it independent of the coral palette). */
    public static final long BASALT_SALT = 0x424153414C545F31L;  // "BASALT_1"

    /** Domain salt of the coral palette. */
    public static final long CORAL_SALT = 0x434F52414C5F5F31L;    // "CORAL__1"

    /** SplitMix64's golden gamma, same primitive the rest of the package uses. */
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    /** Lazily built, immutable list of filtered 16-colour families. */
    private static volatile List<List<BlockState>> dyedFamilies;

    /** {@code true} once the "pool fell back to stone" warning was logged. */
    private static boolean warnedEmptyPool;

    private BasaltCoralPalettes() {}

    // ---------------------------------------------------------------------------------------
    // Provider factories (called by ModernFeatures / MiscGroup)
    // ---------------------------------------------------------------------------------------

    /**
     * The random provider of {@code minecraft:basalt_pillar} and
     * {@code minecraft:large_basalt_columns}.
     *
     * @param seed     stable per-dimension seed (see {@code ModernFeatures#resolve})
     * @param vanillaState the exact vanilla block state both features used ({@code basalt[axis=y]})
     */
    public static RandomPaletteProvider basaltProvider(long seed, BlockState vanillaState) {
        return provider(seed ^ BASALT_SALT, ContentTuning.basaltMode(),
                ContentTuning.basaltChance(), ContentTuning.dyedChance(), vanillaState);
    }

    /**
     * The random provider of the 20w14 coral palette (legacy feature indices 53/54/55).
     *
     * @param seed     the {@code DecoratorPalette} draw seed / RNG draw of that palette entry
     * @param vanillaState the vanilla coral block state that state is returned on a chance miss
     */
    public static RandomPaletteProvider coralProvider(long seed, BlockState vanillaState) {
        return provider(seed ^ CORAL_SALT, ContentTuning.coralMode(),
                ContentTuning.coralChance(), ContentTuning.dyedChance(), vanillaState);
    }

    /** Shared provider construction for both content families. */
    public static RandomPaletteProvider provider(long seed, ContentTuning.DecorMode mode,
                                                 double chance, double dyedChance,
                                                 BlockState vanillaState) {
        int size = ContentTuning.poolSize();
        List<BlockState> plain = plainPool(seed, size);
        List<List<BlockState>> dyed = dyedFamilies();
        return RandomPaletteProvider.fromSeed(seed, mode, plain, dyed, (float) chance,
                (float) dyedChance, vanillaState);
    }

    // ---------------------------------------------------------------------------------------
    // The plain pool
    // ---------------------------------------------------------------------------------------

    /**
     * A deterministic, filtered subset of {@link GeneratorSpec#safePool()}.
     *
     * <p>Indices are drawn with SplitMix64 over {@code [0, pool.size())}; a duplicate or a state
     * that fails {@link #isPlaceable} probes the next pool entry (linear, deterministic). The
     * returned list is non-empty: an empty result would make a feature place nothing, so the
     * builder falls back to {@link Blocks#STONE} and warns once.
     *
     * @param seed  palette seed (already domain-separated by the caller)
     * @param count wanted size; at least one state is always returned
     */
    public static List<BlockState> plainPool(long seed, int count) {
        List<String> pool = GeneratorSpec.safePool();
        int wanted = Math.max(1, count);
        List<BlockState> states = new ArrayList<>(wanted);
        Set<Block> seen = new HashSet<>();
        long state = Seeds.mix64(seed ^ POOL_SALT);
        for (int i = 0; i < wanted && !pool.isEmpty(); i++) {
            int start = (int) Math.floorMod(state >>> 32, (long) pool.size());
            for (int probe = 0; probe < pool.size(); probe++) {
                int at = (start + probe) % pool.size();
                BlockState candidate = ShapeMaterial.solidFallback(BlockMapper.resolve(pool.get(at)));
                if (candidate != null && isPlaceable(candidate) && seen.add(candidate.getBlock())) {
                    states.add(candidate);
                    break;
                }
            }
            state = Seeds.mix64(state + GOLDEN);
        }
        if (states.isEmpty()) {
            if (!warnedEmptyPool) {
                warnedEmptyPool = true;
                net.jhjack.infinity.InfinityMod.LOGGER.warn(
                        "[decor] the filtered random block pool is empty; basalt/coral replacement"
                                + " falls back to stone");
            }
            states.add(Blocks.STONE.defaultBlockState());
        }
        return List.copyOf(states);
    }

    // ---------------------------------------------------------------------------------------
    // The dyed families
    // ---------------------------------------------------------------------------------------

    /**
     * The full-block subsets of 20w14's eight {@code ColoredBlocks} families, in the original
     * family order, each filtered through {@link #isDyedSafe}.
     *
     * <p>Carpet/glass/panes are removed because they do not occlude (a shape of them is a mesh
     * bomb); the five full-block families keep all sixteen colours.
     */
    public static List<List<BlockState>> dyedFamilies() {
        List<List<BlockState>> cached = dyedFamilies;
        if (cached != null) {
            return cached;
        }
        List<List<BlockState>> built = new ArrayList<>(ColoredBlocks.GROUPS.size());
        for (List<Block> family : ColoredBlocks.GROUPS) {
            List<BlockState> states = new ArrayList<>(family.size());
            for (Block block : family) {
                BlockState state = block.defaultBlockState();
                if (isDyedSafe(state)) {
                    states.add(state);
                }
            }
            if (!states.isEmpty()) {
                built.add(List.copyOf(states));
            }
        }
        cached = List.copyOf(built);
        dyedFamilies = cached;
        return cached;
    }

    // ---------------------------------------------------------------------------------------
    // Safety filters
    // ---------------------------------------------------------------------------------------

    /**
     * The plain-pool policy: an opaque full block (so the feature keeps its own-face culling, see
     * {@code docs/research/84}), no block entity (no per-block ticker), no fluid/air.
     */
    public static boolean isPlaceable(@Nullable BlockState state) {
        if (state == null || state.isAir() || !state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.hasBlockEntity()) {
            return false;
        }
        if (!state.canOcclude() || ShapeMaterial.isModelHeavy(state)) {
            return false;
        }
        Block block = state.getBlock();
        // A generated falling block would at best be frozen by GravityTickGuard, at worst create a
        // falling-block entity per block; the plain pool excludes them defensively.
        if (block instanceof FallingBlock) {
            return false;
        }
        // Ice melts under light into water pockets, which would leave holes in a decorative column.
        if (block instanceof IceBlock) {
            return false;
        }
        return true;
    }

    /**
     * The dyed-family policy: same as {@link #isPlaceable} but without the falling-block exclusion
     * (concrete powder is a deliberate colour family; see the class javadoc). Leaves are excluded
     * as well: the dyed families contain none, and a leaf would decay.
     */
    public static boolean isDyedSafe(@Nullable BlockState state) {
        if (state == null || state.isAir() || !state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.hasBlockEntity() || !state.canOcclude() || ShapeMaterial.isModelHeavy(state)) {
            return false;
        }
        return !(state.getBlock() instanceof LeavesBlock)
                && !(state.getBlock() instanceof IceBlock);
    }

    // ---------------------------------------------------------------------------------------
    // Feature-tree helpers (kept next to the palettes so the rebuild is one call)
    // ---------------------------------------------------------------------------------------

    /**
     * The vanilla state both basalt features used for every block: {@code basalt[axis=y]}.
     *
     * <p>Kept here (not in {@code ModernFeatures}) so the rebuilt tree and its fallback state stay
     * in one place; a data pack that changed the vanilla JSON would still get a valid block.
     */
    public static BlockState vanillaBasalt() {
        BlockState state = Blocks.BASALT.defaultBlockState();
        return state.hasProperty(RotatedPillarBlock.AXIS)
                ? state.setValue(RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.Y)
                : state;
    }

    /** Unique-block count of a state list, for diagnostics. */
    public static int uniqueBlocks(List<BlockState> states) {
        Set<Block> blocks = new LinkedHashSet<>();
        for (BlockState state : states) {
            blocks.add(state.getBlock());
        }
        return blocks.size();
    }
}
