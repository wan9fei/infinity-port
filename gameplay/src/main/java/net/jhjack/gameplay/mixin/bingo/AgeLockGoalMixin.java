package net.jhjack.gameplay.mixin.bingo;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.jhjack.gameplay.bingo.TeamAdvancementSync;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AgeableMob.class)
abstract class AgeLockGoalMixin {
    // The same golden dandelion interaction toggles the lock in both directions.
    // Inspect its final state, including for interactions performed without packets.
    @Inject(method = "setAgeLocked(Lnet/minecraft/world/entity/Mob;Ljava/util/function/Supplier;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Consumer;)V",
            at = @At("TAIL"), require = 1)
    private static void gameplay$checkAgeLock(Mob mob, Supplier<Boolean> locked, Player player,
                                              ItemStack stack, Consumer<Mob> update, CallbackInfo ci) {
        if (player instanceof ServerPlayer runner && mob.isBaby() && locked.get()) {
            TeamAdvancementSync.event(runner, "biomes/welcome_to_neverland");
        }
    }
}
