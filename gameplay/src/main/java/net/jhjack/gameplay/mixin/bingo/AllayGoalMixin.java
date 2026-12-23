package net.jhjack.gameplay.mixin.bingo;

import net.jhjack.gameplay.bingo.TeamAdvancementSync;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Allay.class)
abstract class AllayGoalMixin {
    // In 26.3 only the successful give branch puts a stack into the Allay's hand.
    @Inject(method = "mobInteract", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/animal/allay/Allay;setItemInHand(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V",
            shift = At.Shift.AFTER), require = 1)
    private void gameplay$given(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (player instanceof ServerPlayer runner) TeamAdvancementSync.event(runner, "adventure/allayance");
    }
}
