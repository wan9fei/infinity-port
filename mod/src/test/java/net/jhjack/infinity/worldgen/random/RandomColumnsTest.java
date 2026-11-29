package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.BlockColumnFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The four palette entries that build a {@link BlockColumnFeature} (52 kelp, 61 weeping_vines,
 * 62 twisting_vines, 65 basalt_pillar) after the 20w14 column feedback:
 *
 * <ul>
 *   <li>the material is the draw's random safe state, never a hard-coded basalt/vine/kelp state;</li>
 *   <li>kelp is removed from every column (it is a lag source when broken);</li>
 *   <li>the column is short (2–4, 2–3 for index 52), so it looks like the observed ~2-block stubs;</li>
 *   <li>a non-full material such as a glass pane is really written by {@code BlockColumnFeature};</li>
 *   <li>the column is vertical and never moves in x/z, so it cannot leave the generating chunk.</li>
 * </ul>
 *
 * <p><b>M65:</b> the drained seeds below are properties of the 1.16 {@code SAFE_BLOCKS} pool, so the
 * class pins {@code infinity.palette=116} / {@code infinity.palette.safe=116} for its lifetime (the
 * loader default is now the full 26.3 pool).
 *
 * <p>{@code BlockColumnFeature} is a record with public {@code layers()}/{@code direction()}
 * accessors (verified with {@code javap}), which is why the shape and material can be asserted
 * without a live world. The placement checks use a dynamic {@link WorldGenLevel} proxy: the feature
 * only calls {@code getBlockState} (through the placement predicate) and {@code setBlock}, so a proxy
 * is enough to prove that arbitrary states — including non-full ones — are handed to the level.
 */
class RandomColumnsTest {

    private static final int KELP_INDEX = 52;
    private static final int WEEPING_VINES_INDEX = 61;
    private static final int TWISTING_VINES_INDEX = 62;
    private static final int BASALT_PILLAR_INDEX = 65;
    private static final int[] COLUMN_INDICES = {
            KELP_INDEX, WEEPING_VINES_INDEX, TWISTING_VINES_INDEX, BASALT_PILLAR_INDEX
    };

    /** Seeds found by draining the 0..20_000 range; they are stable properties of the 1.16 pool. */
    private static final long GLASS_PANE_SEED = 14L;
    private static final long WATER_SEED = 12_559L;
    private static final long LAVA_SEED = 3_075L;
    private static final long KELP_DRAW_SEED = 10L;

    private static String previousPalette;
    private static String previousSafePalette;

    /** M65: the scripted seeds assume the bit-faithful 1.16 SAFE_BLOCKS pool. */
    @BeforeAll
    static void pinThe116Palette() {
        previousPalette = System.getProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY);
        previousSafePalette = System.getProperty(
                net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY);
        System.setProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY,
                net.jhjack.infinity.core.GeneratorSpec.PALETTE_116);
        System.setProperty(net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY,
                net.jhjack.infinity.core.GeneratorSpec.PALETTE_116);
    }

    @AfterAll
    static void restorePalette() {
        if (previousPalette == null) {
            System.clearProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY);
        } else {
            System.setProperty(net.jhjack.infinity.core.GeneratorSpec.PALETTE_PROPERTY, previousPalette);
        }
        if (previousSafePalette == null) {
            System.clearProperty(net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY);
        } else {
            System.setProperty(net.jhjack.infinity.core.GeneratorSpec.SAFE_PALETTE_PROPERTY,
                    previousSafePalette);
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // ---------------------------------------------------------------------------------------
    // Palette-level shape/material
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("indices 52/61/62/65 are short single-material vertical columns")
    void allColumnEntriesAreSmallVerticalColumns() {
        for (int index : COLUMN_INDICES) {
            for (long seed = 0; seed < 100; seed++) {
                BlockColumnFeature column = column(index, seed);
                assertEquals(1, column.layers().size(),
                        "index " + index + " seed " + seed + " must have exactly one layer");
                assertEquals(Direction.UP, column.direction(),
                        "index " + index + " seed " + seed + " must grow upward");
                assertFalse(column.prioritizeTip(),
                        "index " + index + " must not bias the truncation to the tip");
                BlockColumnFeature.Layer layer = column.layers().get(0);
                assertTrue(layer.height().minInclusive() >= 2,
                        "index " + index + " seed " + seed + " is shorter than 2: " + layer.height());
                assertTrue(layer.height().maxInclusive() <= 4,
                        "index " + index + " seed " + seed + " is taller than 4: " + layer.height());
                assertEquals(index == KELP_INDEX ? UniformInt.of(2, 3) : UniformInt.of(2, 4),
                        layer.height(),
                        "index " + index + " must use the documented random height range");
                BlockState material = material(column);
                assertColumnMaterial(material, index, seed);
            }
        }
    }

    @Test
    @DisplayName("index 52 never produces KELP/KELP_PLANT any more")
    void index52NoLongerPlacesKelp() {
        for (long seed = 0; seed < 2_000; seed++) {
            BlockColumnFeature column = column(KELP_INDEX, seed);
            BlockState material = material(column);
            assertNotEquals(Blocks.KELP, material.getBlock(),
                    "seed " + seed + " still places minecraft:kelp");
            assertNotEquals(Blocks.KELP_PLANT, material.getBlock(),
                    "seed " + seed + " still places minecraft:kelp_plant");
            assertEquals(UniformInt.of(2, 3), column.layers().get(0).height(),
                    "index 52 is a 2..3 column, not the old 1..10 kelp stem");
        }
    }

    @Test
    @DisplayName("the material is the draw's safeState, not a hard-coded block")
    void materialComesFromTheDraw() {
        for (int index : COLUMN_INDICES) {
            Set<BlockState> materials = new HashSet<>();
            for (long seed = 0; seed < 200; seed++) {
                long drawSeed = index * 1_000L + seed;
                BlockState expected = new DrawContext(RandomSource.create(drawSeed), 1, 0).safeState();
                BlockState actual = material(column(index, drawSeed));
                if (isUnsafe(expected)) {
                    assertEquals(Blocks.STONE.defaultBlockState(), actual,
                            "index " + index + " seed " + seed
                                    + " must map the unsafe draw " + expected + " to stone");
                } else {
                    assertEquals(expected, actual,
                            "index " + index + " seed " + seed
                                    + " must use the draw's safeState, not a constant");
                }
                materials.add(actual);
            }
            assertTrue(materials.size() > 5,
                    "index " + index + " only drew " + materials.size() + " distinct materials: "
                            + materials);
        }
    }

    @Test
    @DisplayName("water, lava and kelp draws fall back to stone")
    void unsafeDrawsFallBackToStone() {
        // The raw safeState, before the column helper filters it. Asserting these first makes the
        // fallback tests meaningful even if the block pool ever changes.
        assertEquals(Blocks.WATER, rawSafeState(WATER_SEED).getBlock(),
                "seed " + WATER_SEED + " is expected to draw water");
        assertEquals(Blocks.LAVA, rawSafeState(LAVA_SEED).getBlock(),
                "seed " + LAVA_SEED + " is expected to draw lava");
        assertEquals(Blocks.KELP_PLANT, rawSafeState(KELP_DRAW_SEED).getBlock(),
                "seed " + KELP_DRAW_SEED + " is expected to draw kelp_plant");

        for (long seed : new long[] {WATER_SEED, LAVA_SEED, KELP_DRAW_SEED}) {
            for (int index : COLUMN_INDICES) {
                BlockState actual = material(column(index, seed));
                assertEquals(Blocks.STONE.defaultBlockState(), actual,
                        "index " + index + " seed " + seed
                                + " must not place a fluid/kelp column material");
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Placement: non-full states and chunk safety
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("a glass-pane column really calls setBlock for every pane (non-full states place)")
    void glassPaneColumnIsWrittenByTheFeature() {
        BlockColumnFeature column = column(BASALT_PILLAR_INDEX, GLASS_PANE_SEED);
        assertEquals(Blocks.GLASS_PANE.defaultBlockState(), material(column),
                "seed " + GLASS_PANE_SEED + " must draw minecraft:glass_pane");

        FakeLevel level = new FakeLevel(Blocks.AIR.defaultBlockState());
        RandomSource random = RandomSource.create(0xC0FFEEL);
        int expectedHeight = column.layers().get(0).height().sample(RandomSource.create(0xC0FFEEL));
        BlockPos origin = BlockPos.ZERO;
        assertTrue(column.place(level.level(), null, random, origin),
                "BlockColumnFeature.place must report success");
        assertEquals(expectedHeight, level.writes.size(),
                "the feature must write one block per height sample");
        for (FakeLevel.Write write : level.writes) {
            assertEquals(Blocks.GLASS_PANE.defaultBlockState(), write.state(),
                    "the non-full pane state must be passed to setBlock unchanged");
            assertEquals(2, write.flags(),
                    "features write with flag 2 (no neighbour update / no immediate pane pop)");
        }
        assertVertical(level.writes, origin, expectedHeight);
    }

    @Test
    @DisplayName("the replaceable target predicate lets a column grow through grass, not only air")
    void columnGrowsThroughReplaceableDecoration() {
        BlockColumnFeature column = column(BASALT_PILLAR_INDEX, GLASS_PANE_SEED);
        FakeLevel level = new FakeLevel(Blocks.SHORT_GRASS.defaultBlockState());
        RandomSource random = RandomSource.create(0xBEEFL);
        int expectedHeight = column.layers().get(0).height().sample(RandomSource.create(0xBEEFL));
        assertTrue(column.place(level.level(), null, random, BlockPos.ZERO));
        assertEquals(expectedHeight, level.writes.size(),
                "an air-only predicate would truncate this column to 0; replaceable() must pass");
        assertVertical(level.writes, BlockPos.ZERO, expectedHeight);
    }

    @Test
    @DisplayName("the column never moves in x/z and has at most 4 blocks (chunk-boundary safety)")
    void columnStaysVerticalAndShort() {
        for (long seed = 0; seed < 100; seed++) {
            BlockColumnFeature column = column(BASALT_PILLAR_INDEX, seed);
            FakeLevel level = new FakeLevel(Blocks.AIR.defaultBlockState());
            int expectedHeight = column.layers().get(0).height().sample(RandomSource.create(seed));
            column.place(level.level(), null, RandomSource.create(seed), BlockPos.ZERO);
            assertEquals(expectedHeight, level.writes.size(), "seed " + seed);
            assertTrue(level.writes.size() <= 4, "seed " + seed + " wrote " + level.writes.size());
            assertVertical(level.writes, BlockPos.ZERO, expectedHeight);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static BlockColumnFeature column(int index, long seed) {
        PlacedFeature placed = FeaturePalette.create(index,
                new DrawContext(RandomSource.create(seed), 1, 0));
        return assertInstanceOf(BlockColumnFeature.class, placed.feature().value(),
                "index " + index + " seed " + seed + " is not a BlockColumnFeature");
    }

    private static BlockState material(BlockColumnFeature column) {
        assertEquals(1, column.layers().size(), "the palette columns have one layer");
        SimpleStateProvider provider = assertInstanceOf(SimpleStateProvider.class,
                column.layers().get(0).state().value());
        return provider.state();
    }

    private static BlockState rawSafeState(long seed) {
        return new DrawContext(RandomSource.create(seed), 1, 0).safeState();
    }

    private static boolean isUnsafe(BlockState state) {
        return state.isAir() || !state.getFluidState().isEmpty()
                || state.getBlock() == Blocks.KELP || state.getBlock() == Blocks.KELP_PLANT;
    }

    private static void assertColumnMaterial(BlockState material, int index, long seed) {
        assertNotNull(material);
        assertFalse(material.isAir(), "index " + index + " seed " + seed + " placed air");
        assertTrue(material.getFluidState().isEmpty(),
                "index " + index + " seed " + seed + " placed a fluid: " + material);
        assertNotEquals(Blocks.KELP, material.getBlock(), "index " + index + " placed kelp");
        assertNotEquals(Blocks.KELP_PLANT, material.getBlock(),
                "index " + index + " placed kelp_plant");
    }

    private static void assertVertical(List<FakeLevel.Write> writes, BlockPos origin, int height) {
        assertEquals(height, writes.size(), "unexpected write count");
        for (int i = 0; i < writes.size(); i++) {
            BlockPos pos = writes.get(i).pos();
            assertEquals(origin.getX(), pos.getX(), "a column must not move in x");
            assertEquals(origin.getZ(), pos.getZ(), "a column must not move in z");
            assertEquals(origin.getY() + i, pos.getY(), "a column must be a contiguous upward line");
        }
    }

    /**
     * Records {@code setBlock} calls and answers {@code getBlockState} with a fixed target state.
     *
     * <p>This is enough for {@code BlockColumnFeature.place}: the bytecode only calls those two
     * level methods (the predicate via {@code getBlockState}, the placement via {@code setBlock}).
     */
    private static final class FakeLevel implements InvocationHandler {

        private record Write(BlockPos pos, BlockState state, int flags) {}

        private final BlockState target;
        private final List<Write> writes = new ArrayList<>();
        private final WorldGenLevel level;

        FakeLevel(BlockState target) {
            this.target = target;
            this.level = (WorldGenLevel) Proxy.newProxyInstance(
                    FakeLevel.class.getClassLoader(),
                    new Class<?>[] {WorldGenLevel.class},
                    this);
        }

        WorldGenLevel level() {
            return this.level;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "setBlock" -> {
                    this.writes.add(new Write(
                            ((BlockPos) args[0]).immutable(),
                            (BlockState) args[1],
                            (Integer) args[2]));
                    yield true;
                }
                case "getBlockState" -> this.target;
                case "toString" -> "FakeWorldGenLevel";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> defaultValue(method.getReturnType());
            };
        }

        private static Object defaultValue(Class<?> type) {
            if (!type.isPrimitive()) {
                return null;
            }
            if (type == boolean.class) {
                return false;
            }
            if (type == byte.class) {
                return (byte) 0;
            }
            if (type == short.class) {
                return (short) 0;
            }
            if (type == int.class) {
                return 0;
            }
            if (type == long.class) {
                return 0L;
            }
            if (type == float.class) {
                return 0.0F;
            }
            if (type == double.class) {
                return 0.0D;
            }
            if (type == char.class) {
                return (char) 0;
            }
            return null;
        }
    }
}
