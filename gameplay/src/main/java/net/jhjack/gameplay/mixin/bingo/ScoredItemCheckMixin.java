package net.jhjack.gameplay.mixin.bingo;

import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.scoring.ScoredItemCheck;
import net.jhjack.gameplay.bingo.BingoObjectiveThrottle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 给 Bingo 的「每 tick 全量背包判定」加时间节流（gameplay 0.9.12）。
 *
 * <p>目标：{@code ScoredItemCheck#tickCard(BingoCard)}（private final，每 tick 每张卡各调用一次）。
 * 它的下游是 {@code BingoObjectiveManager.tick → ItemObjectiveManager.tick →
 * InventoryVisitorKt.allHeldStacks}，会把每个在线玩家的整个背包（含嵌套容器）展开成 List 再与
 * 25 个目标比对——线上 45 秒 JFR 里它占 Server thread 采样的 <b>67%</b>（见
 * {@link BingoObjectiveThrottle} 的类注释）。
 *
 * <p>按 {@code bingo.objectiveTickIntervalTicks} 为每张卡独立节流，默认 3 tick。
 *
 * <p>运行期是否生效由 {@code BingoMixinPlugin} 决定（没装 Bingo 时整份配置失效，不会报错）。
 */
@Mixin(ScoredItemCheck.class)
public class ScoredItemCheckMixin {

    @Inject(method = "tickCard", at = @At("HEAD"), cancellable = true)
    private void gameplay$throttleObjectiveTick(BingoCard card, CallbackInfo ci) {
        if (BingoObjectiveThrottle.shouldSkip(card.getId())) {
            ci.cancel();
        }
    }
}
