package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Packed chambers can start ticking while a neighbour is being generated. In 26.3
 * hasChunkAt does not promise a ready FULL chunk, and the read beyond a conductor
 * has no such check. Never acquire a chunk ticket for either trial-block probe.
 * Missing targets act like air for this read only. Vanilla still handles all
 * directions, conductor checks and notifications to loaded comparators.
 */
@Mixin(Level.class)
abstract class TrialComparatorReadMixin {
    @WrapOperation(method = "updateNeighbourForOutputSignal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"), require = 2, allow = 2)
    private BlockState infinity$readReadyTrialNeighbour(Level level, BlockPos target,
            Operation<BlockState> original, BlockPos origin, Block source) {
        if (WorldgenUpdateFreeze.trialScanCrossesChunk(source, origin, target)
                && level instanceof ServerLevel server && server.getServer().isSameThread()
                && InfinityConfig.worldgenUpdateFreeze() && InfinityConfig.worldgenFreezeRadius() > 0
                && RandomDimensions.isRandomDimension(server)) {
            var chunk = server.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4);
            return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(target);
        }
        return original.call(level, target);
    }
}
