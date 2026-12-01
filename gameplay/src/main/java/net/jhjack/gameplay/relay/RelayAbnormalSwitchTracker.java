package net.jhjack.gameplay.relay;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 协调 {@code RelayRuntimeMixin} 与 {@link RelayDimensionManager} 之间的非正常切换状态（纯逻辑，无 MC/relay 依赖）。
 *
 * <p>覆盖两类动作：
 * <ol>
 *   <li>{@code /relay skip}、{@code /relay back}（{@code switchToPreviousRunner}）、
 *       {@code /relay remove <当前接力者>}：这些非正常换人不应触发队伍切换随机维度；</li>
 *   <li>{@code /relay remove} 使 2 人队降为 1 人队时，保留移除前剩余回合 tick，
 *       避免 {@code resetToSoloTurn} 或 {@code soloTicksLeft} 重置为满额（如 5 分钟）。</li>
 * </ol>
 */
public final class RelayAbnormalSwitchTracker {

    private final Set<Integer> abnormalSwitchTeams = ConcurrentHashMap.newKeySet();
    private final Map<Integer, ShrinkClock> shrinkClocks = new ConcurrentHashMap<>();

    public record ShrinkClock(int remainingTicks, int turnTotalTicks) {}

    /** 标记某队刚刚发生过非正常切换接力者（skip / back / remove runner）。 */
    public void markAbnormalSwitch(int teamIndex) {
        abnormalSwitchTeams.add(teamIndex);
    }

    /** 读取并清除某队的「跳过本次换维」标记。 */
    public boolean consumeAbnormalSwitch(int teamIndex) {
        return abnormalSwitchTeams.remove(teamIndex);
    }

    /** 记录某队在 {@code removeFromQueue} 从多人队缩减为 1 人队前保留的回合计时。 */
    public void recordOrderShrinkToSolo(int teamIndex, int remainingTicks, int turnTotalTicks) {
        if (remainingTicks > 0) {
            shrinkClocks.put(teamIndex, new ShrinkClock(remainingTicks, turnTotalTicks));
        }
    }

    /** 取出并清除因 {@code remove} 缩编为单人队时保存的计时。 */
    public ShrinkClock consumeOrderShrinkToSolo(int teamIndex) {
        return shrinkClocks.remove(teamIndex);
    }

    public void clear() {
        abnormalSwitchTeams.clear();
        shrinkClocks.clear();
    }
}
