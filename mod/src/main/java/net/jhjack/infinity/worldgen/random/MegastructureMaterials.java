package net.jhjack.infinity.worldgen.random;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.worldgen.BlockMapper;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A dimension owns one set of building materials. Site and climate select distinct role assignments. */
final class MegastructureMaterials {
    private static final Block[] GLASS = Blocks.STAINED_GLASS.asList().toArray(Block[]::new);
    private static final Block[] LIGHTS = {
            Blocks.SEA_LANTERN, Blocks.GLOWSTONE, Blocks.OCHRE_FROGLIGHT, Blocks.PEARLESCENT_FROGLIGHT,
            Blocks.VERDANT_FROGLIGHT, Blocks.SHROOMLIGHT
    };
    private static final Block[] STAIRS = {
            Blocks.STONE_BRICK_STAIRS, Blocks.POLISHED_ANDESITE_STAIRS, Blocks.POLISHED_GRANITE_STAIRS,
            Blocks.DEEPSLATE_TILE_STAIRS, Blocks.BRICK_STAIRS, Blocks.SANDSTONE_STAIRS, Blocks.TUFF_BRICK_STAIRS,
            Blocks.RED_NETHER_BRICK_STAIRS, Blocks.PURPUR_STAIRS, Blocks.POLISHED_BLACKSTONE_STAIRS,
            Blocks.END_STONE_BRICK_STAIRS, Blocks.QUARTZ_STAIRS, Blocks.DARK_PRISMARINE_STAIRS,
            Blocks.RED_SANDSTONE_STAIRS, Blocks.POLISHED_DIORITE_STAIRS, Blocks.PRISMARINE_BRICK_STAIRS
    };
    private final BlockState[] solids;

    MegastructureMaterials(long seed, BlockState ground, int biomeCount) {
        var states = new LinkedHashSet<BlockState>();
        if (eligible(ground)) states.add(ground);
        var pool = GeneratorSpec.groundPool();
        int target = Math.max(32, biomeCount);
        // Visit the configured pool in a seeded order, without replacement. Consecutive
        // registry IDs often belong to a single material family.
        for (int i = 0; i < pool.size() && states.size() < target; i++) {
            BlockState state = BlockMapper.resolve(pool.get(pick(seed, i, pool.size())));
            if (eligible(state)) states.add(state);
        }
        if (states.size() < target) {
            for (var state : ShapeMaterial.SOLID_FALLBACK) {
                if (eligible(state)) states.add(state);
                if (states.size() == target) break;
            }
        }
        // Separate bright and dark surfaces on the ring so walls and their frames contrast.
        solids = states.toArray(BlockState[]::new);
        Arrays.sort(solids, Comparator.comparingInt(MegastructureMaterials::brightness));
    }

    private static int brightness(BlockState state) {
        int rgb = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
        return (rgb >> 16 & 255) * 30 + (rgb >> 8 & 255) * 59 + (rgb & 255) * 11;
    }

    static boolean eligible(BlockState state) {
        return state != null && !state.isAir() && !state.hasBlockEntity() && !ShapeMaterial.expensiveInBulk(state)
                && state.getFluidState().isEmpty() && !(state.getBlock() instanceof DropExperienceBlock)
                && state.isSolidRender() && !state.isRandomlyTicking() && !state.isSignalSource()
                && state.getBlock().getStateDefinition().getProperties().isEmpty()
                && state.getLightEmission() == 0
                && !(state.getBlock() instanceof FallingBlock) && !SpawnFinder.isHazard(state)
                && !SpawnFinder.isBrittleFloor(state) && !ShapeMaterial.isModelHeavy(state)
                && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                && state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0;
    }

    // A step coprime to the family size visits every material before repeating. Using a
    // separate hash modulo N per biome would let adjacent biomes roll the same entire wall.
    private static int pick(long seed, int biome, int n) {
        long bits = Seeds.mix64(seed);
        int step = n / 3 + (int) ((bits >>> 33) % Math.max(1, n / 3));
        while (gcd(step, n) != 1) step++;
        return Math.floorMod(Math.floorMod(bits, n) + biome * step, n);
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int r = a % b;
            a = b;
            b = r;
        }
        return a;
    }

    BlockState[] palette(long site, int biome, boolean turned) {
        int n = solids.length;
        int wall = pick(site, biome, n);
        int glass = pick(site + 19, biome, GLASS.length);
        var stair = STAIRS[pick(site + 37, biome, STAIRS.length)].defaultBlockState();
        Direction forward = turned ? Direction.EAST : Direction.SOUTH;
        // Site BODY/RIB/EDGE/WINDOW/LAMP use the same first five slots as CityColumn.
        var states = new BlockState[CityColumn.CLEAR + 1];
        states[CityColumn.WALL] = solids[wall];
        states[CityColumn.FRAME] = solids[(wall + n / 2) % n];
        states[CityColumn.TRIM] = solids[(wall + n / 4) % n];
        states[CityColumn.GLASS] = GLASS[glass].defaultBlockState();
        states[CityColumn.LAMP] = LIGHTS[pick(site + 59, biome, LIGHTS.length)].defaultBlockState();
        states[CityColumn.DARK] = solids[(wall + n * 5 / 8) % n];
        states[CityColumn.ROOF] = solids[(wall + n / 8) % n];
        states[CityColumn.ACCENT] = solids[(wall + n * 3 / 4) % n];
        states[CityColumn.STAIR] = stair.setValue(StairBlock.FACING, forward);
        states[CityColumn.RETURN] = stair.setValue(StairBlock.FACING, forward.getOpposite());
        states[CityColumn.CLEAR] = GLASS[(glass + GLASS.length / 2) % GLASS.length].defaultBlockState();
        return states;
    }
}
