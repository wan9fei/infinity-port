package net.jhjack.gameplay.mixin.bingo;

import net.jhjack.gameplay.speedrun.PlacedBlocks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class RunnerPlacementMixin {
    @Inject(method = "placeBlock", at = @At("RETURN"), require = 1)
    private void gameplay$markPlaced(BlockPlaceContext context, BlockState state, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && context.getPlayer() instanceof ServerPlayer
                && context.getLevel() instanceof ServerLevel level)
            PlacedBlocks.remember(level, context.getClickedPos(), state.getBlock());
    }
}

