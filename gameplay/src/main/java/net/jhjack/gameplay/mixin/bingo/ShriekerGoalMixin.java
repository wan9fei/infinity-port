package net.jhjack.gameplay.mixin.bingo;

import net.jhjack.gameplay.bingo.TeamAdvancementSync;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SculkShriekerBlockEntity.class)
abstract class ShriekerGoalMixin {
    @Inject(method = "shriek", at = @At("TAIL"), require = 1)
    private void gameplay$actualShriek(ServerLevel level, Entity cause, CallbackInfo ci) {
        if (cause instanceof ServerPlayer player) {
            TeamAdvancementSync.event(player, "mining/shriek_forever_after");
        }
    }
}
