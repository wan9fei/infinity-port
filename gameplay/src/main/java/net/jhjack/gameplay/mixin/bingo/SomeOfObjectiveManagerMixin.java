package net.jhjack.gameplay.mixin.bingo;

import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.card.objective.ObjectiveService;
import me.jfenn.bingo.common.card.objective.SomeOfObjectiveManager;
import net.jhjack.gameplay.bingo.CompositeProgressEvaluator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces inventory-simultaneous progress checks for composite ({@code some_of}/{@code all_of}/
 * {@code one_of}) objectives with team-shared historical ownership when Inventory Mode is off (#5).
 */
@Mixin(value = SomeOfObjectiveManager.class, remap = false)
public class SomeOfObjectiveManagerMixin {

    @Shadow
    @Final
    private ObjectiveService objectiveService;

    @Inject(
            method = "tick(Lme/jfenn/bingo/common/card/BingoCard;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void gameplay$evaluateTeamHistoricalProgress(BingoCard card, CallbackInfo ci) {
        if (card == null || card.getOptions().isInventoryMode()) {
            return;
        }
        if (CompositeProgressEvaluator.tickTeamHistorical(card, this.objectiveService)) {
            ci.cancel();
        }
    }
}
