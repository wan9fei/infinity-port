package net.jhjack.gameplay.mixin.bingo;

import me.jfenn.bingo.common.card.objective.BingoObjective;
import me.jfenn.bingo.common.card.objective.StatsObjectiveManager;
import me.jfenn.bingo.platform.IPlayerHandle;
import me.jfenn.bingo.platform.IStatHandle;
import net.jhjack.gameplay.bingo.TeamKillProgress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** YAMB takes the maximum individual delta. For legacy kills every member sees the same team count. */
@Mixin(value = StatsObjectiveManager.class, remap = false)
public abstract class LegacyKillStatsMixin {
    @Inject(method = "getStatValue", at = @At("HEAD"), cancellable = true)
    private void gameplay$readTeamKills(BingoObjective.StatsEntry entry, IStatHandle stat,
                                        IPlayerHandle player, CallbackInfoReturnable<Integer> cir) {
        int value = TeamKillProgress.value(entry, player.getUuid());
        if (value >= 0) cir.setReturnValue(value);
    }
}
