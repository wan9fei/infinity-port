package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.jhjack.infinity.server.WorldgenUpdateFreeze;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * First ticks of a packed trial chamber mark hundreds of vaults and spawners dirty.
 * Their comparator scan can synchronously generate an entire adjacent chunk. Leave
 * the real blockEntityChanged notification, client update and reward state intact.
 */
@Mixin(BlockEntity.class)
abstract class TrialComparatorMixin {
    @WrapWithCondition(method = "setChanged(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/level/block/state/BlockState;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;updateNeighbourForOutputSignal("
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V"), require = 1)
    private static boolean infinity$skipInertTrialScan(Level caller, BlockPos origin, Block source,
            Level level, BlockPos pos, BlockState state) {
        return !WorldgenUpdateFreeze.inertTrialBlock(state)
                || !(level instanceof ServerLevel server)
                || !server.getServer().isSameThread()
                || !WorldgenUpdateFreeze.unobserved(server, pos);
    }
}
