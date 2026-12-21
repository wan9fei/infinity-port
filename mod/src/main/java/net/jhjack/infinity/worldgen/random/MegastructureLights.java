package net.jhjack.infinity.worldgen.random;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import net.jhjack.infinity.worldgen.loot.SingleItemPool;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** One representative per survival light. The block writer decides where each one can be placed. */
final class MegastructureLights {
    private static final BlockState[] ALL = collect();
    private static final BlockState[] STABLE = Arrays.stream(ALL)
            .filter(MegastructureLights::stable).toArray(BlockState[]::new);

    private MegastructureLights() {}

    static BlockState[] states() { return ALL.clone(); }
    static BlockState[] stableStates() { return STABLE.clone(); }

    private static BlockState[] collect() {
        // Use the bundled survival audit regardless of custom bonus chest settings. The
        // three composite forms are placeable through candles, glow berries and lava buckets.
        var survival = new HashSet<>(SingleItemPool.bundledTokens());
        if (survival.isEmpty()) return new BlockState[]{Blocks.GLOWSTONE.defaultBlockState()};
        var lights = new ArrayList<BlockState>();
        for (var block : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (!id.getNamespace().equals("minecraft")) continue;
            if (!survival.contains(id.toString()) && !(block instanceof CandleCakeBlock)
                    && block != Blocks.CAVE_VINES && block != Blocks.LAVA_CAULDRON) continue;
            var state = illuminated(block.defaultBlockState());
            if (state.getLightEmission() > 0) lights.add(state);
        }
        lights.sort(Comparator.comparing(s -> BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath()));
        return lights.toArray(BlockState[]::new);
    }

    private static BlockState illuminated(BlockState state) {
        // Preserve the default facing, support and idle machine properties. In particular,
        // copper bulbs stay lit without POWERED and campfires do not become signal fires.
        state = state.trySetValue(BlockStateProperties.LIT, true)
                .trySetValue(BlockStateProperties.WATERLOGGED, state.is(Blocks.SEA_PICKLE));
        if (state.getBlock() instanceof CandleBlock) return state.setValue(BlockStateProperties.CANDLES, 4);
        if (state.is(Blocks.SEA_PICKLE)) return state.setValue(BlockStateProperties.PICKLES, 4);
        if (state.is(Blocks.GLOW_LICHEN)) return state.setValue(BlockStateProperties.DOWN, true);
        if (state.is(Blocks.RESPAWN_ANCHOR)) return state.setValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES, 4);
        if (state.is(Blocks.CAVE_VINES)) {
            return state.setValue(BlockStateProperties.BERRIES, true)
                    .setValue(BlockStateProperties.AGE_25, BlockStateProperties.MAX_AGE_25);
        }
        return state;
    }

    /** Full cubes that retain light without neighbours, fuel, fluids or a block entity. */
    static boolean stable(BlockState state) {
        return state.is(Blocks.SEA_LANTERN) || state.is(Blocks.GLOWSTONE) || state.is(Blocks.SHROOMLIGHT)
                || state.is(Blocks.OCHRE_FROGLIGHT) || state.is(Blocks.PEARLESCENT_FROGLIGHT)
                || state.is(Blocks.VERDANT_FROGLIGHT) || state.is(Blocks.JACK_O_LANTERN)
                || state.is(Blocks.CRYING_OBSIDIAN) || state.getBlock() instanceof CopperBulbBlock;
    }
}
