package net.jhjack.gameplay.mixin.bingo;

import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.card.objective.BingoObjectiveManager;
import net.jhjack.gameplay.bingo.ItemCountRandomizer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在 Bingo 生成卡面显示之前，随机化<b>顶层格子</b>的两样东西（同一趟遍历，见
 * {@link ItemCountRandomizer}）：
 *
 * <ol>
 *   <li>0.5.0：{@code item} 格子的数量 → 随机 1~min(64, 堆叠上限)；</li>
 *   <li>0.6.0：复合目标（{@code all_of} / {@code one_of} / {@code some_of}，Bingo 内部都是
 *       {@code BingoObjective$SomeOfEntry}）的<b>种类集合</b> → 从展开后的成员里按卡种子抽 K 个，
 *       {@code copy(...)} 重建后替换进 {@code card.getObjectives()}。</li>
 * </ol>
 *
 * <p>注入点：{@link BingoObjectiveManager#init(BingoCard)} 的 {@code HEAD}。该方法在每张卡首次
 * 显示时被调用（{@code CardService#generate}、{@code GameService#start}、{@code ScoredItemCheck}
 * 都会调），内部先 {@code initInternal(card)} 生成 25 格的文字/图标（含 {@code " xN"}、
 * 复合目标的「集齐/任意 N 种」文案），所以在这个时机改<b>显示与判定一致</b>；同时它只处理
 * <b>顶层条目</b>，不会碰到 {@code all_of}/{@code some_of} 的子项。
 *
 * <p>复合目标的替换是「只换对象、不删条目」：没被抽中的成员仍留在 {@code card.getObjectives()}
 * 里，所以 {@code initInternal} 不会报 {@code "Objective data for '...' is missing"}。
 * {@code init} 会被反复调用（内部才有 {@code isInitialized} 守卫），重复抽子集会导致集合越抽越少，
 * 因此 {@link ItemCountRandomizer} 用「卡是否已初始化 + 进程内身份记忆」保证每张卡只抽一次。
 *
 * <p>编译期依赖 Bingo jar（{@code compileOnly}，见 {@code build.gradle}）：mixin 的方法描述符
 * 必须与目标完全一致，用精确类型最稳。运行期是否生效由 {@code BingoMixinPlugin} 决定。
 */
@Mixin(BingoObjectiveManager.class)
public class BingoObjectiveManagerMixin {

    @Inject(method = "init", at = @At("HEAD"))
    private void gameplay$randomizeCardGoals(BingoCard card, CallbackInfo ci) {
        ItemCountRandomizer.randomize(card);
    }
}
