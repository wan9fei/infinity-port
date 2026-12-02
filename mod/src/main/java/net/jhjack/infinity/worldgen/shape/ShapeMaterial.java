package net.jhjack.infinity.worldgen.shape;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The material of a 20w14inf shape: 1.16's {@code BlockStateProvider}, reduced to what
 * {@code ShapeFeature} actually calls ({@code getState(random, pos)}).
 *
 * <p>The original has five providers, and {@code BlockStateProvider#random(Random)} picks between
 * them with this exact sequence (the sequence is the contract — it consumes the dimension's spec
 * RNG):
 *
 * <pre>
 * if (nextInt(20) != 0) {                       // 19/20
 *     if (nextBoolean()) {                      // 1/2
 *         if (nextInt(5) == 0) -&gt; constant AIR  // 1/5
 *         else                -&gt; constant(SAFE_BLOCKS[nextInt(436)])
 *     } else if (nextBoolean()) {               // 1/4
 *         n = 1 + nextInt(5)                    // 1..5 entries
 *         repeat n: SAFE_BLOCKS[nextInt(436)], weight = nextInt(5)
 *     } else {                                  // 1/4
 *         -&gt; rainbow(COLORED_BLOCKS[nextInt(8)])
 *     }
 * } else {                                      // 1/20
 *     -&gt; rotated(ROTATABLE_BLOCKS[nextInt(size)])
 * }
 * </pre>
 *
 * <p>The providers are modelled as this sealed-ish interface with a flat codec so that a
 * {@code ShapeFeature} stays serializable: {@code {type, states, weights}}.
 */
public interface ShapeMaterial {

    /** Provider id used by the codec ({@code constant}, {@code uniform}, {@code weighted}, …). */
    String type();

    /** The states this material may place; the single state for {@code constant}/{@code rotated}. */
    List<BlockState> states();

    /** Weights for {@code weighted}; empty for every other provider. */
    List<Integer> weights();

    /** {@code BlockStateProvider#getState(random, pos)}. */
    BlockState stateAt(RandomSource random, BlockPos pos);

    // ---------------------------------------------------------------------------------------
    // Providers
    // ---------------------------------------------------------------------------------------

    /** {@code SimpleStateProvider}: always the same state. */
    record Constant(BlockState state) implements ShapeMaterial {
        @Override
        public String type() {
            return "constant";
        }

        @Override
        public List<BlockState> states() {
            return List.of(state);
        }

        @Override
        public List<Integer> weights() {
            return List.of();
        }

        @Override
        public BlockState stateAt(RandomSource random, BlockPos pos) {
            return state;
        }
    }

    /**
     * {@code RainbowBlockProvider}: diagonal stripes, {@code states.get(abs(x+y+z) % size)}.
     *
     * <p>This is the provider the wiki describes as "striped" shapes, and the one G06 uses for every
     * family × metric combination. It consumes <b>no</b> RNG.
     */
    record Rainbow(List<BlockState> states) implements ShapeMaterial {
        @Override
        public String type() {
            return "rainbow";
        }

        @Override
        public List<Integer> weights() {
            return List.of();
        }

        @Override
        public BlockState stateAt(RandomSource random, BlockPos pos) {
            int index = Math.abs(pos.getX() + pos.getY() + pos.getZ()) % states.size();
            return states.get(index);
        }
    }

    /**
     * {@code WeightedStateProvider}: weighted random pick per block.
     *
     * <p>A total weight of zero cannot be rolled (the original would call {@code nextInt(0)} and
     * throw); the port falls back to a uniform pick so a generated dimension can never crash on a
     * degenerate 1..5 entry table whose weights all rolled zero.
     */
    record Weighted(List<BlockState> states, List<Integer> weights) implements ShapeMaterial {
        public Weighted {
            if (states.isEmpty()) {
                throw new IllegalArgumentException("weighted shape material needs at least one state");
            }
            if (states.size() != weights.size()) {
                throw new IllegalArgumentException("states/weights size mismatch: "
                        + states.size() + " vs " + weights.size());
            }
            states = List.copyOf(states);
            weights = List.copyOf(weights);
        }

        @Override
        public String type() {
            return "weighted";
        }

        @Override
        public BlockState stateAt(RandomSource random, BlockPos pos) {
            int total = 0;
            for (int weight : weights) {
                total += Math.max(0, weight);
            }
            if (total <= 0) {
                return states.get(random.nextInt(states.size()));
            }
            int roll = random.nextInt(total);
            for (int i = 0; i < states.size(); i++) {
                roll -= Math.max(0, weights.get(i));
                if (roll < 0) {
                    return states.get(i);
                }
            }
            return states.get(states.size() - 1);
        }
    }

    /** {@code RotatedBlockProvider}: a pillar block with a random axis per placed block. */
    record Rotated(Block block) implements ShapeMaterial {
        @Override
        public String type() {
            return "rotated";
        }

        @Override
        public List<BlockState> states() {
            return List.of(block.defaultBlockState());
        }

        @Override
        public List<Integer> weights() {
            return List.of();
        }

        @Override
        public BlockState stateAt(RandomSource random, BlockPos pos) {
            BlockState state = block.defaultBlockState();
            return state.hasProperty(RotatedPillarBlock.AXIS)
                    ? state.setValue(RotatedPillarBlock.AXIS, Direction.Axis.getRandom(random))
                    : state;
        }
    }

    // ---------------------------------------------------------------------------------------
    // 1.16 BlockStateProvider.random
    // ---------------------------------------------------------------------------------------

    /** {@code BlockStateProvider#random(Random)}: the 19/20 + 1/20 provider lottery. */
    static ShapeMaterial random(RandomSource random) {
        if (random.nextInt(20) != 0) {
            if (random.nextBoolean()) {
                if (random.nextInt(5) == 0) {
                    return constant(Blocks.AIR.defaultBlockState());
                }
                return constant(pickSafe(random));
            }
            if (random.nextBoolean()) {
                int count = 1 + random.nextInt(5);
                List<BlockState> states = new ArrayList<>(count);
                List<Integer> weights = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    states.add(pickSafe(random));
                    weights.add(random.nextInt(5));
                }
                return new Weighted(states, weights);
            }
            List<Block> group = ColoredBlocks.GROUPS.get(random.nextInt(ColoredBlocks.GROUPS.size()));
            List<BlockState> states = new ArrayList<>(group.size());
            for (Block block : group) {
                states.add(block.defaultBlockState());
            }
            return new Rainbow(states);
        }
        List<Block> rotatable = rotatableBlocks();
        return new Rotated(rotatable.get(random.nextInt(rotatable.size())));
    }

    /** {@code Util.randomObject(random, OverworldGeneratorSettings.SAFE_BLOCKS)}. */
    static BlockState pickSafe(RandomSource random) {
        List<String> pool = GeneratorSpec.safePool();
        return BlockMapper.resolve(pool.get(random.nextInt(pool.size())));
    }

    /**
     * Maps a drawn material to an opaque full block when the bytecode-accurate one would be
     * model-heavy and non-occluding (flower pot, wall, glass pane, stair, plant, ...).
     *
     * <p>See {@code InfinityConfig#SHAPE_OPTIMIZE_KEY}: a solid shape made of such blocks is millions
     * of visible quads, because none of them occlude, so every interior block is still drawn. The
     * mapping is deterministic (registry id based, no RNG), so a dimension stays identical between
     * runs and the palette's draw order is untouched.
     */
    static BlockState solidFallback(BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            // Air is a deliberate carve, and a fluid shape keeps its own-face culling
            // (water/water faces are not drawn).
            return state;
        }
        // M36.10: a block entity is a per-block ticker and (for bells/beehives/jukeboxes/enchanting
        // tables/...) a full model. A shape can repeat one material thousands of times, so a dense
        // block-entity shape produced ~1M bells in loaded chunks on 2026-11-22. Generate the opaque
        // full-block fallback instead of the literal block entity; the shape looks the same from
        // outside and costs one block state instead of a ticker.
        boolean blockEntity = state.hasBlockEntity() && InfinityConfig.shapeBlockEntityFallback();
        if (!blockEntity && !isModelHeavy(state)) {
            // An occluding full cube is already cheap.
            return state;
        }
        int id = BuiltInRegistries.BLOCK.getId(state.getBlock());
        return SOLID_FALLBACK[Math.floorMod(id * 31 + 17, SOLID_FALLBACK.length)];
    }

    /**
     * True for full 1x1x1 glass blocks ({@code glass}, {@code *_stained_glass},
     * {@code tinted_glass}), whose adjacent identical faces cull natively via
     * {@code HalfTransparentBlock#skipRendering}. Glass panes are {@code IronBarsBlock} and stay false.
     */
    static boolean isSolidGlassCube(BlockState state) {
        return state != null && state.getBlock() instanceof TransparentBlock;
    }

    /** True for glass panes ({@code minecraft:glass_pane} and {@code *_stained_glass_pane}). */
    static boolean isGlassPane(BlockState state) {
        return state != null
                && (state.getBlock() instanceof StainedGlassPaneBlock || state.getBlock() == Blocks.GLASS_PANE);
    }

    /**
     * Terrain / pure-colour shape variant of {@link #solidFallback(BlockState)}: keeps 1x1x1 pure
     * glass blocks intact while mapping glass panes, walls, stairs, flower pots, block entities, and
     * other non-occluding models to opaque full blocks.
     */
    static BlockState terrainOrGlassFallback(BlockState state) {
        if (isSolidGlassCube(state)
                && !(state.hasBlockEntity() && InfinityConfig.shapeBlockEntityFallback())) {
            return state;
        }
        return solidFallback(state);
    }

    /**
     * Shape-optimisation material policy for random dimensions:
     * <ul>
     *   <li>{@link Rainbow} (striped) shapes keep both {@code STAINED_GLASS} and
     *       {@code STAINED_GLASS_PANES} intact (live client benchmark stayed >= 247 FPS even under 25
     *       large radius-12 shapes); striped carpets still fall back to opaque cubes.</li>
     *   <li>Other shape providers keep 1x1x1 pure-colour glass cubes ({@link #isSolidGlassCube})
     *       and fall back panes/walls/pots/etc. to opaque full blocks.</li>
     * </ul>
     */
    public static BlockState shapeOptimizeFallback(ShapeMaterial material, BlockState state) {
        if (material instanceof Rainbow
                && (isSolidGlassCube(state) || isGlassPane(state))
                && !(state.hasBlockEntity() && InfinityConfig.shapeBlockEntityFallback())) {
            return state;
        }
        return terrainOrGlassFallback(state);
    }

    /**
     * True for blocks whose model is not a plain occluding cube.
     *
     * <p>{@code canOcclude()} alone is not enough: a wall, stair or slab is a partial shape but still
     * "occludes" (it stops light), so the earlier {@code canOcclude}-only filter let a tree of walls
     * through. The class list below covers the families whose per-block model is expensive and whose
     * interior faces are not culled (the measured dim 59 had 73 815 walls and 7 242 stairs in 25
     * chunks even after the opaque-only fallback).
     */
    static boolean isModelHeavy(BlockState state) {
        if (!state.canOcclude()) {
            return true;
        }
        Block block = state.getBlock();
        return block instanceof WallBlock
                || block instanceof StairBlock
                || block instanceof SlabBlock
                || block instanceof FenceBlock
                || block instanceof FenceGateBlock
                || block instanceof DoorBlock
                || block instanceof TrapDoorBlock
                || block instanceof FlowerPotBlock
                || block instanceof VineBlock
                || block instanceof LadderBlock
                || block instanceof SignBlock;
    }

    /**
     * Foliage variant of {@link #solidFallback}: leaves keep their random block (a leaf canopy is
     * cheap and culled), everything else non-occluding is mapped to an opaque full block.
     *
     * <p>Why: a tree's foliage placer repeats one state over dozens of positions and the palette can
     * draw that state from the whole registry, so a tree of glass panes or walls is thousands of
     * visible quads per tree. Leaves are the one model family that is both expected and cheap, so
     * they are preserved; a "pane tree" becomes a stone/plank tree instead of a mesh bomb.
     */
    static BlockState foliageFallback(BlockState state) {
        if (state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock
                || !state.getFluidState().isEmpty()) {
            return state;
        }
        return solidFallback(state);
    }

    /** Full, opaque palette the fallback picks from; filtered once by {@link BlockState#canOcclude()}. */
    BlockState[] SOLID_FALLBACK = buildSolidFallback();

    static BlockState[] buildSolidFallback() {
        Block[] candidates = {
                Blocks.STONE, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.ANDESITE,
                Blocks.DIORITE, Blocks.GRANITE, Blocks.CALCITE, Blocks.TUFF, Blocks.DRIPSTONE_BLOCK,
                Blocks.DEEPSLATE, Blocks.NETHERRACK, Blocks.BLACKSTONE, Blocks.BASALT,
                Blocks.TERRACOTTA, Blocks.BRICKS, Blocks.NETHER_BRICKS, Blocks.SANDSTONE,
                Blocks.RED_SANDSTONE, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS,
                Blocks.IRON_BLOCK,
                Blocks.GOLD_BLOCK, Blocks.QUARTZ_BLOCK,
                Blocks.PURPUR_BLOCK, Blocks.END_STONE, Blocks.PRISMARINE, Blocks.DARK_PRISMARINE,
        };
        List<BlockState> pool = new ArrayList<>(candidates.length);
        for (Block block : candidates) {
            BlockState state = block.defaultBlockState();
            if (state.canOcclude()) {
                pool.add(state);
            }
        }
        return pool.toArray(BlockState[]::new);
    }

    /** {@code BlockStateProvider.ROTATABLE_BLOCKS}: every block whose default state has {@code AXIS}. */
    static List<Block> rotatableBlocks() {
        return RotatableHolder.BLOCKS;
    }

    final class RotatableHolder {
        private static final List<Block> BLOCKS = collectRotatable();

        private RotatableHolder() {}

        private static List<Block> collectRotatable() {
            List<Block> blocks = new ArrayList<>();
            for (Block block : BuiltInRegistries.BLOCK) {
                if (block.defaultBlockState().hasProperty(RotatedPillarBlock.AXIS)) {
                    blocks.add(block);
                }
            }
            return Collections.unmodifiableList(blocks);
        }
    }

    static ShapeMaterial constant(BlockState state) {
        return new Constant(state);
    }

    static ShapeMaterial rainbow(List<BlockState> states) {
        return new Rainbow(List.copyOf(states));
    }

    // ---------------------------------------------------------------------------------------
    // Codec
    // ---------------------------------------------------------------------------------------

    /** Flat codec: {@code {type, states, weights}}; used only when a {@code ShapeFeature} is serialized. */
    Codec<ShapeMaterial> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("type").forGetter(ShapeMaterial::type),
                    BlockState.CODEC.listOf().optionalFieldOf("states", List.of())
                            .forGetter(ShapeMaterial::states),
                    Codec.INT.listOf().optionalFieldOf("weights", List.of())
                            .forGetter(ShapeMaterial::weights)
            ).apply(instance, ShapeMaterial::fromCodec));

    /** Rebuilds a provider from the flat codec. Unknown types and empty state lists fail loudly. */
    static ShapeMaterial fromCodec(String type, List<BlockState> states, List<Integer> weights) {
        if (states.isEmpty()) {
            throw new IllegalArgumentException("shape material '" + type + "' has no states");
        }
        return switch (type) {
            case "constant" -> constant(states.get(0));
            case "rainbow" -> rainbow(states);
            case "weighted" -> new Weighted(states, weights);
            case "rotated" -> new Rotated(states.get(0).getBlock());
            default -> throw new IllegalArgumentException("unknown shape material type: " + type);
        };
    }
}
