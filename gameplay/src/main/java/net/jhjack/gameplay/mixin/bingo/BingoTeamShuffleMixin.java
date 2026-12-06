package net.jhjack.gameplay.mixin.bingo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import me.jfenn.bingo.common.team.TeamService;
import me.jfenn.bingo.platform.IPlayerHandle;
import me.jfenn.bingo.platform.IPlayerManager;
import net.jhjack.gameplay.bingo.BingoTeamShuffleFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Filters players on vanilla scoreboard team {@code relay_gray} out of
 * {@link TeamService#shuffleTeams(int)} so {@code /bingo shuffleteams} respects relay spectators (#3).
 */
@Mixin(value = TeamService.class, remap = false)
public class BingoTeamShuffleMixin {

    @WrapOperation(
            method = "shuffleTeams(I)V",
            at = @At(value = "INVOKE",
                    target = "Lme/jfenn/bingo/platform/IPlayerManager;getPlayers()Ljava/util/List;"),
            require = 0)
    private List<IPlayerHandle> gameplay$excludeRelayGrayFromShuffle(IPlayerManager playerManager,
            Operation<List<IPlayerHandle>> original) {
        List<IPlayerHandle> players = original.call(playerManager);
        return BingoTeamShuffleFilter.filterEligible(players, IPlayerHandle::getPlayer);
    }
}
