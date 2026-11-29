package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.worldgen.ContentTuning;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39: the random-block provider of the basalt / coral replacement.
 *
 * <p>These are pure-JVM checks: the provider only needs 26.3's block registry (for the pool and the
 * dyed families), no level and no running server. They pin the three contracts of the feature:
 *
 * <ol>
 *   <li><b>{@code SINGLE_STATE}</b> — one fixed state per provider instance, deterministic in the
 *       seed; a chance miss keeps the vanilla state;</li>
 *   <li><b>{@code PER_BLOCK}</b> — the feature RNG decides every block, in a reproducible order, and
 *       the replacement probability is the configured one;</li>
 *   <li><b>pool safety</b> — no air/fluid, no block entity, no non-occluding / model-heavy block,
 *       and the {@code dyed} mode really uses one full 16-colour family.</li>
 * </ol>
 */
class RandomPaletteProviderTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    private static final BlockState VANILLA = Blocks.BASALT.defaultBlockState();

    // ---------------------------------------------------------------------------------------
    // SINGLE_STATE
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("single mode bakes exactly one state and every getState call returns it")
    void singleStateIsFixed() {
        List<BlockState> plain = BasaltCoralPalettes.plainPool(4242L, 8);
        assertFalse(plain.isEmpty());
        RandomPaletteProvider provider = RandomPaletteProvider.fromSeed(4242L,
                ContentTuning.DecorMode.SINGLE, plain, BasaltCoralPalettes.dyedFamilies(),
                1.0F, 0.25F, VANILLA);

        assertEquals(RandomPaletteProvider.Mode.SINGLE_STATE, provider.mode());
        BlockState baked = provider.singleState();
        assertNotNull(baked, "chance=1.0 must always bake a replacement state");
        assertFalse(baked.isAir());

        RandomSource random = RandomSource.create(99L);
        for (int i = 0; i < 64; i++) {
            assertSame(baked, provider.getState(null, random, new BlockPos(i, i, -i)),
                    "a SINGLE_STATE provider must not change its block");
        }
        // The baked state is either a plain-pool block or one of the 16-colour family blocks.
        assertTrue(containsState(plain, baked)
                        || BasaltCoralPalettes.dyedFamilies().stream()
                                .anyMatch(family -> containsState(family, baked)),
                "baked state must come from the configured palette: " + baked);
    }

    @Test
    @DisplayName("single mode is a pure function of the seed (same seed, same block)")
    void singleStateIsDeterministic() {
        List<BlockState> plain = BasaltCoralPalettes.plainPool(7L, 8);
        List<List<BlockState>> dyed = BasaltCoralPalettes.dyedFamilies();
        for (long seed : new long[] {0L, 1L, 42L, -7L, 0x7FFF_FFFF_FFFF_FFFFL}) {
            RandomPaletteProvider first = RandomPaletteProvider.fromSeed(seed,
                    ContentTuning.DecorMode.SINGLE, plain, dyed, 1.0F, 0.25F, VANILLA);
            RandomPaletteProvider second = RandomPaletteProvider.fromSeed(seed,
                    ContentTuning.DecorMode.SINGLE, plain, dyed, 1.0F, 0.25F, VANILLA);
            assertEquals(first.singleState(), second.singleState(), "seed " + seed);
            assertEquals(first.toString(), second.toString(), "seed " + seed);
            // The value really depends on the seed (not accidentally constant).
            assertEquals(first.singleState(), RandomPaletteProvider.fromSeed(seed,
                    ContentTuning.DecorMode.SINGLE, plain, dyed, 1.0F, 0.25F, VANILLA)
                    .singleState());
        }
        Set<BlockState> distinct = new HashSet<>();
        for (long seed = 0; seed < 64; seed++) {
            distinct.add(RandomPaletteProvider.fromSeed(seed, ContentTuning.DecorMode.SINGLE,
                    plain, dyed, 1.0F, 0.0F, VANILLA).singleState());
        }
        assertTrue(distinct.size() >= 4, "the seed should spread over several blocks: " + distinct);
    }

    @Test
    @DisplayName("single mode with chance 0 never replaces: it returns the vanilla state")
    void singleStateChanceMissKeepsVanilla() {
        RandomPaletteProvider provider = RandomPaletteProvider.fromSeed(11L,
                ContentTuning.DecorMode.SINGLE, BasaltCoralPalettes.plainPool(11L, 8),
                BasaltCoralPalettes.dyedFamilies(), 0.0F, 0.25F, VANILLA);
        assertNull(provider.singleState());
        assertEquals(VANILLA, provider.getState(null, RandomSource.create(1L), BlockPos.ZERO));
        assertEquals(VANILLA, provider.vanillaState());
    }

    // ---------------------------------------------------------------------------------------
    // PER_BLOCK
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("multi mode draws the feature RNG in a reproducible order")
    void perBlockIsDeterministicPerRandomSource() {
        List<BlockState> plain = BasaltCoralPalettes.plainPool(123L, 8);
        RandomPaletteProvider provider = RandomPaletteProvider.fromSeed(123L,
                ContentTuning.DecorMode.MULTI, plain, BasaltCoralPalettes.dyedFamilies(),
                1.0F, 0.0F, VANILLA);
        assertEquals(RandomPaletteProvider.Mode.PER_BLOCK, provider.mode());

        List<BlockState> first = draw(provider, 100, 0xABCDEFL);
        List<BlockState> second = draw(provider, 100, 0xABCDEFL);
        assertEquals(first, second, "the feature RNG must replay identically");
        for (BlockState state : first) {
            assertTrue(containsState(plain, state), "multi mode must stay in the pool: " + state);
        }
        // ... and it must not always return the same block.
        assertTrue(new HashSet<>(first).size() >= 4, "multi mode should mix the pool: " + first);
    }

    @Test
    @DisplayName("the replacement probability is the configured chance")
    void perBlockChanceIsRespected() {
        RandomPaletteProvider provider = RandomPaletteProvider.fromSeed(9L,
                ContentTuning.DecorMode.MULTI, BasaltCoralPalettes.plainPool(9L, 8),
                List.of(), 0.8F, 0.0F, VANILLA);
        int draws = 4000;
        int replaced = 0;
        RandomSource random = RandomSource.create(0x5EEDL);
        for (int i = 0; i < draws; i++) {
            if (!provider.getState(null, random, BlockPos.ZERO).equals(VANILLA)) {
                replaced++;
            }
        }
        double share = replaced / (double) draws;
        assertTrue(share > 0.75 && share < 0.85,
                "chance=0.8 should replace about 80%, was " + share);
    }

    // ---------------------------------------------------------------------------------------
    // Dyed mode
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("dyed mode uses one full-block family and all of its 16 colours")
    void dyedModeUsesOneFamily() {
        List<List<BlockState>> families = BasaltCoralPalettes.dyedFamilies();
        assertTrue(families.size() >= 4, "the full-block families are the pool: " + families.size());
        for (List<BlockState> family : families) {
            assertEquals(16, family.size(), "every kept family must have all 16 colours: " + family);
        }

        RandomPaletteProvider provider = RandomPaletteProvider.fromSeed(31L,
                ContentTuning.DecorMode.DYED, BasaltCoralPalettes.plainPool(31L, 8), families,
                1.0F, 0.25F, VANILLA);
        List<BlockState> family = provider.fixedFamily();
        assertNotNull(family, "dyed mode must bake one family");
        assertTrue(families.contains(family), "the baked family must be a ColoredBlocks family");
        assertTrue(provider.dyedOnly());

        RandomSource random = RandomSource.create(0xD1EDL);
        Set<BlockState> colours = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            BlockState state = provider.getState(null, random, BlockPos.ZERO);
            assertTrue(containsState(family, state), "dyed mode must stay inside its family: " + state);
            colours.add(state);
        }
        assertTrue(colours.size() >= 12, "the 16 colours should show up, saw " + colours.size());
    }

    @Test
    @DisplayName("single/multi mode mixes the dyed families according to dyedChance")
    void dyedChanceMixesFamilies() {
        List<List<BlockState>> families = BasaltCoralPalettes.dyedFamilies();
        RandomPaletteProvider provider = RandomPaletteProvider.fromSeed(5L,
                ContentTuning.DecorMode.MULTI, BasaltCoralPalettes.plainPool(5L, 8), families,
                1.0F, 1.0F, VANILLA);
        RandomSource random = RandomSource.create(77L);
        boolean sawFamily = false;
        for (int i = 0; i < 200; i++) {
            BlockState state = provider.getState(null, random, BlockPos.ZERO);
            boolean inFamily = families.stream().anyMatch(family -> containsState(family, state));
            sawFamily |= inFamily;
            assertTrue(inFamily || containsState(provider.plainPool(), state), "unexpected " + state);
        }
        assertTrue(sawFamily, "dyedChance=1.0 must produce family blocks");
    }

    // ---------------------------------------------------------------------------------------
    // Pool safety
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the plain pool is deterministic, sized and physically safe")
    void plainPoolIsSafe() {
        for (long seed : new long[] {0L, 17L, 4242L, -4242L}) {
            List<BlockState> pool = BasaltCoralPalettes.plainPool(seed, 8);
            assertEquals(pool, BasaltCoralPalettes.plainPool(seed, 8), "pool must be stable");
            assertTrue(pool.size() >= 4 && pool.size() <= 8, "pool size " + pool.size());
            for (BlockState state : pool) {
                assertTrue(BasaltCoralPalettes.isPlaceable(state), "unsafe pool state " + state);
            }
            assertEquals(pool.size(), BasaltCoralPalettes.uniqueBlocks(pool),
                    "the pool must not contain duplicate blocks");
        }
        // Dyed families are full blocks too (occluding, no block entity, no fluid).
        for (List<BlockState> family : BasaltCoralPalettes.dyedFamilies()) {
            for (BlockState state : family) {
                assertTrue(BasaltCoralPalettes.isDyedSafe(state), "unsafe dyed state " + state);
                assertFalse(state.isAir());
                assertTrue(state.getFluidState().isEmpty());
                assertFalse(state.hasBlockEntity());
                assertTrue(state.canOcclude());
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static List<BlockState> draw(BlockStateProvider provider, int count, long seed) {
        RandomSource random = RandomSource.create(seed);
        List<BlockState> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(provider.getState(null, random, new BlockPos(i, 0, 0)));
        }
        return out;
    }

    private static boolean containsState(List<BlockState> states, BlockState expected) {
        for (BlockState state : states) {
            if (state == expected) {
                return true;
            }
        }
        return false;
    }
}
