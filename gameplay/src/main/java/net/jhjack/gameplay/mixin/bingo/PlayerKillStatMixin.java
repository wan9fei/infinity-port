package net.jhjack.gameplay.mixin.bingo;

import net.jhjack.gameplay.bingo.TeamKillProgress;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class PlayerKillStatMixin {
    @Inject(method = "awardStat(Lnet/minecraft/stats/Stat;I)V", at = @At("TAIL"))
    private void gameplay$countTeamKill(Stat<?> stat, int amount, CallbackInfo ci) {
        if (stat.getType() == Stats.ENTITY_KILLED && stat.getValue() instanceof EntityType<?> type) {
            TeamKillProgress.killed((ServerPlayer) (Object) this, type, amount);
        }
    }
}
