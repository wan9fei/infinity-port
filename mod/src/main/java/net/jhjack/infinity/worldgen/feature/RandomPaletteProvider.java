package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.jhjack.infinity.worldgen.ContentTuning;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import org.jspecify.annotations.Nullable;

/**
 * A {@link BlockStateProvider} that hands out random decorative blocks for the vanilla basalt and
 * coral features (M39 item "玄武岩 / 珊瑚随机方块替换").
 *
 * <h2>Why a provider and not a feature copy</h2>
 *
 * <p>26.3 routes <b>every</b> block write of {@code basalt_pillar}, {@code large_basalt_columns} and
 * the coral tree/claw/block features through a {@code Holder<BlockStateProvider>}
 * ({@code SingleBlockPillarFeature#place}, {@code ProjectedRandomPatchySquare#place},
 * {@code SteppedColumnClusterFeature#placeColumn}, {@code SimpleBlockFeature#place}). Replacing the
 * provider therefore keeps the vanilla shape, the vanilla parameters and the vanilla RNG usage
 * without copying a single line of placement algorithm — it is the official extension point of 26.3.
 *
 * <h2>Modes</h2>
 *
 * <ul>
 *   <li>{@link Mode#SINGLE_STATE}: the provider instance is fixed to exactly one state (or to
 *       {@link #vanillaState()} when the replacement roll missed). This is what makes a whole basalt
 *       pillar / coral tree one material ("整体单色"), the user's preferred look.</li>
 *   <li>{@link Mode#PER_BLOCK}: every {@code getState} call is an independent draw using the
 *       <b>feature RNG</b> handed in by 26.3, so one feature is multi-coloured and the result is
 *       deterministic per chunk (the RNG is seeded by the decoration seed).</li>
 * </ul>
 *
 * <p>Both modes never touch {@code Math.random()} / {@code ThreadLocalRandom}: a {@code SINGLE_STATE}
 * draw uses pure SplitMix64 arithmetic on the seed baked by the caller, a {@code PER_BLOCK} draw
 * consumes the feature RNG in the exact order 26.3 already uses.
 *
 * <h2>Pool safety</h2>
 *
 * <p>The candidate lists are filtered by {@link BasaltCoralPalettes#isPlaceable}: no air, no fluid,
 * no block entity (a block-entity shape is a per-block ticker and often a full model), no
 * non-occluding / model-heavy block ({@code canOcclude} + {@code ShapeMaterial#isModelHeavy}), no
 * falling or melting block in the plain pool. This is the same policy as
 * {@code ShapeMaterial#solidFallback}, so a random basalt pillar never becomes a mesh bomb or a
 * ticker farm.
 *
 * <h2>Serialisation</h2>
 *
 * <p>Code-only: {@link #codec()} returns {@code MapCodec.unit(this)}. Nothing in this class is
 * written to a data pack; the rebuilt feature trees are runtime-only (like every other modern
 * feature of the port, see {@code ModernFeatures}).
 */
public final class RandomPaletteProvider implements BlockStateProvider {

    /** How the provider hands out states. */
    public enum Mode {
        /** One fixed state (or the vanilla state) for the whole provider lifetime. */
        SINGLE_STATE,
        /** Independent draw per placed block. */
        PER_BLOCK
    }

    /** Salt of the "replaced at all" roll in {@link #fromSeed}. */
    private static final long CHANCE_SALT = 0x4348414E43455F31L;   // "CHANCE_1"
    /** Salt of the "use a dyed family" roll in {@link #fromSeed}. */
    private static final long DYED_SALT = 0x445945445F46414DL;     // "DYED_FAM"
    /** Salt of the "which dyed family" roll. */
    private static final long FAMILY_SALT = 0x46414D494C595F53L;   // "FAMILY_S"
    /** Salt of the "which colour inside the family" roll. */
    private static final long COLOR_SALT = 0x434F4C4F525F5F53L;    // "COLOR__S"
    /** Salt of the "which plain-pool state" roll. */
    private static final long PLAIN_SALT = 0x504C41494E5F5F31L;    // "PLAIN__1"

    private final Mode mode;
    private final @Nullable BlockState singleState;
    private final List<BlockState> plainPool;
    private final List<List<BlockState>> dyedFamilies;
    private final @Nullable List<BlockState> fixedFamily;
    private final boolean dyedOnly;
    private final float chance;
    private final float dyedChance;
    private final BlockState vanillaState;

    private RandomPaletteProvider(Mode mode, @Nullable BlockState singleState,
                                  List<BlockState> plainPool,
                                  List<List<BlockState>> dyedFamilies,
                                  @Nullable List<BlockState> fixedFamily, boolean dyedOnly,
                                  float chance, float dyedChance, BlockState vanillaState) {
        if (mode == null || vanillaState == null || plainPool == null || dyedFamilies == null) {
            throw new IllegalArgumentException("incomplete random palette provider");
        }
        this.mode = mode;
        this.singleState = singleState;
        this.plainPool = List.copyOf(plainPool);
        this.dyedFamilies = List.copyOf(dyedFamilies);
        this.fixedFamily = fixedFamily == null ? null : List.copyOf(fixedFamily);
        this.dyedOnly = dyedOnly;
        this.chance = clamp01(chance);
        this.dyedChance = clamp01(dyedChance);
        this.vanillaState = vanillaState;
    }

    // ---------------------------------------------------------------------------------------
    // Factories
    // ---------------------------------------------------------------------------------------

    /**
     * Builds a provider from the configured {@link ContentTuning.DecorMode} and a stable seed.
     *
     * <p>The seed is the whole determinism contract: the same seed, mode, lists and config always
     * produce the same provider, on every machine and in every session. Callers derive it from the
     * dimension seed (modern basalt: the dimension's modern-pick salt) or from the 20w14 per-draw
     * seed (legacy coral: {@code ctx.random().nextLong()}).
     *
     * @param seed      stable seed of this palette decision
     * @param decorMode {@code single}, {@code multi} or {@code dyed}
     * @param plainPool non-empty filtered random block pool
     * @param dyed      filtered 16-colour families ({@code ColoredBlocks} subsets)
     * @param chance    probability that a block is replaced at all ({@code 0..1})
     * @param dyedChance share of the replacements that use a dyed family ({@code 0..1})
     * @param vanillaState state returned when the replacement roll misses
     */
    public static RandomPaletteProvider fromSeed(long seed, ContentTuning.DecorMode decorMode,
                                                 List<BlockState> plainPool,
                                                 List<List<BlockState>> dyed,
                                                 float chance, float dyedChance,
                                                 BlockState vanillaState) {
        if (plainPool == null || plainPool.isEmpty()) {
            throw new IllegalArgumentException("the plain random block pool must not be empty");
        }
        if (dyed == null) {
            dyed = List.of();
        }
        float safeChance = clamp01(chance);
        float safeDyedChance = clamp01(dyedChance);
        long mixed = Seeds.mix64(seed);
        switch (decorMode) {
            case SINGLE -> {
                BlockState baked = null;
                if (roll(mixed, CHANCE_SALT) < safeChance) {
                    if (!dyed.isEmpty() && safeDyedChance > 0.0F
                            && roll(mixed, DYED_SALT) < safeDyedChance) {
                        baked = pickDyed(mixed, dyed);
                    } else {
                        baked = plainPool.get(index(mixed, PLAIN_SALT, plainPool.size()));
                    }
                }
                return new RandomPaletteProvider(Mode.SINGLE_STATE, baked, plainPool, dyed, null,
                        false, safeChance, safeDyedChance, vanillaState);
            }
            case MULTI -> {
                return new RandomPaletteProvider(Mode.PER_BLOCK, null, plainPool, dyed, null,
                        false, safeChance, safeDyedChance, vanillaState);
            }
            case DYED -> {
                List<BlockState> family = dyed.isEmpty() ? null : dyed.get(
                        index(mixed, FAMILY_SALT, dyed.size()));
                return new RandomPaletteProvider(Mode.PER_BLOCK, null, plainPool, dyed, family,
                        family != null, safeChance, safeDyedChance, vanillaState);
            }
            default -> throw new IllegalArgumentException("unknown decor mode: " + decorMode);
        }
    }

    /** A plain per-block provider over {@code states}; exposed for tests and simple call sites. */
    public static RandomPaletteProvider perBlock(List<BlockState> states, BlockState vanillaState) {
        return new RandomPaletteProvider(Mode.PER_BLOCK, null, states, List.of(), null, false,
                1.0F, 0.0F, vanillaState);
    }

    /** A provider fixed to {@code state}; exposed for tests and call sites with a pre-baked state. */
    public static RandomPaletteProvider singleState(BlockState state, BlockState vanillaState) {
        return new RandomPaletteProvider(Mode.SINGLE_STATE, state, List.of(state), List.of(), null,
                false, 1.0F, 0.0F, vanillaState);
    }

    // ---------------------------------------------------------------------------------------
    // BlockStateProvider
    // ---------------------------------------------------------------------------------------

    /** Never serialised: the code-only instance is used via {@code Holder.direct}. */
    @Override
    public MapCodec<? extends BlockStateProvider> codec() {
        return MapCodec.unit(this);
    }

    @Override
    public BlockState getState(LevelAccessor level, RandomSource random, BlockPos pos) {
        if (this.mode == Mode.SINGLE_STATE) {
            return this.singleState == null ? this.vanillaState : this.singleState;
        }
        if (random.nextFloat() >= this.chance) {
            return this.vanillaState;
        }
        if (this.fixedFamily != null) {
            return this.fixedFamily.get(random.nextInt(this.fixedFamily.size()));
        }
        if (!this.dyedFamilies.isEmpty()
                && (this.dyedOnly || (this.dyedChance > 0.0F
                && random.nextFloat() < this.dyedChance))) {
            List<BlockState> family = this.dyedFamilies.get(random.nextInt(this.dyedFamilies.size()));
            return family.get(random.nextInt(family.size()));
        }
        return this.plainPool.get(random.nextInt(this.plainPool.size()));
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics (used by tests, /infinity and the research note)
    // ---------------------------------------------------------------------------------------

    public Mode mode() {
        return this.mode;
    }

    /** The baked single state, or {@code null} when the SINGLE_STATE roll missed (vanilla wins). */
    public @Nullable BlockState singleState() {
        return this.singleState;
    }

    /** The filtered random block pool (deduplicated, never empty). */
    public List<BlockState> plainPool() {
        return this.plainPool;
    }

    /** The filtered 16-colour families actually used. */
    public List<List<BlockState>> dyedFamilies() {
        return this.dyedFamilies;
    }

    /** In {@code dyed} mode: the one family colours are drawn from; {@code null} otherwise. */
    public @Nullable List<BlockState> fixedFamily() {
        return this.fixedFamily;
    }

    public boolean dyedOnly() {
        return this.dyedOnly;
    }

    public float chance() {
        return this.chance;
    }

    public float dyedChance() {
        return this.dyedChance;
    }

    /** The state placed when the replacement roll misses. */
    public BlockState vanillaState() {
        return this.vanillaState;
    }

    @Override
    public String toString() {
        return "RandomPaletteProvider[" + this.mode
                + " chance=" + this.chance
                + " dyed=" + this.dyedOnly + "/" + this.dyedChance
                + " pool=" + this.plainPool.size()
                + " families=" + this.dyedFamilies.size()
                + (this.singleState == null ? "" : " single=" + this.singleState)
                + " vanilla=" + this.vanillaState.getBlock()
                + "]";
    }

    // ---------------------------------------------------------------------------------------
    // Deterministic arithmetic
    // ---------------------------------------------------------------------------------------

    /** SplitMix64 index of {@code [0, bound)} from a seed and a domain salt (no RNG object). */
    private static int index(long seed, long salt, int bound) {
        return (int) Math.floorMod(Seeds.mix64(seed ^ salt) >>> 32, (long) bound);
    }

    /** A uniform float in {@code [0, 1)} from a seed and a domain salt. */
    private static float roll(long seed, long salt) {
        return (float) ((Seeds.mix64(seed ^ salt) >>> 40) / (double) (1L << 24));
    }

    private static BlockState pickDyed(long seed, List<List<BlockState>> dyed) {
        List<BlockState> family = dyed.get(index(seed, FAMILY_SALT, dyed.size()));
        return family.get(index(seed, COLOR_SALT, family.size()));
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
