package net.jhjack.gameplay.mixin.bingo;

import java.util.UUID;
import me.jfenn.bingo.common.card.BingoCard;
import net.jhjack.gameplay.bingo.BingoProgressPreserver;
import net.jhjack.gameplay.bingo.BingoStateProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 拦截 {@link BingoCard#removePlayer(UUID)}：对局进行中把离队成员的已有目标捕获记录
 * 迁至原队伍的占位 UUID 下，避免 {@code /relay remove} 导致队伍 Bingo 进度丢失。
 */
@Mixin(value = BingoCard.class, remap = false)
public class BingoCardRemovePlayerMixin {

    @Inject(method = "removePlayer", at = @At("HEAD"))
    private void gameplay$preserveTeamProgressBeforeRemove(UUID playerId, CallbackInfo ci) {
        String state = BingoStateProbe.state();
        if ("pregame".equals(state)) {
            return;
        }
        BingoProgressPreserver.preserveTeamProgress((BingoCard) (Object) this, playerId);
    }
}
