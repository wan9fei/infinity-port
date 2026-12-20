package net.jhjack.gameplay.mixin.bingo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import kotlin.sequences.Sequence;
import me.jfenn.bingo.common.card.objective.ItemObjectiveManager;
import net.jhjack.gameplay.bingo.BingoInventorySnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/** Only materialize the player/stack triples. The later map over item IDs stays lazy. */
@Mixin(value = ItemObjectiveManager.class, remap = false)
public abstract class ItemObjectiveManagerMixin {
    @ModifyExpressionValue(
            method = "tick(Lme/jfenn/bingo/common/card/BingoCard;)V",
            slice = @Slice(
                    from = @At(value = "INVOKE", target = "Lme/jfenn/bingo/common/card/objective/ObjectiveService;"
                            + "getTeamPlayers(Lme/jfenn/bingo/common/card/BingoCard;)Lkotlin/sequences/Sequence;"),
                    to = @At(value = "INVOKE", ordinal = 0,
                            target = "Lme/jfenn/bingo/common/card/BingoCard;getObjectives()Ljava/util/Map;")),
            at = @At(value = "INVOKE", ordinal = 0, target = "Lkotlin/sequences/SequencesKt;"
                    + "map(Lkotlin/sequences/Sequence;Lkotlin/jvm/functions/Function1;)Lkotlin/sequences/Sequence;"),
            require = 0)
    private Sequence<?> gameplay$snapshotInventories(Sequence<?> players) {
        return BingoInventorySnapshot.capture(players);
    }
}
