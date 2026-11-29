package net.jhjack.gameplay.game;

import net.jhjack.gameplay.bingo.BingoStateProbe;
import net.jhjack.gameplay.relay.RelayBridge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/**
 * 「当前是否在游戏内」的判定（0.9.11）。
 *
 * <p>用途：非生物伤害免死只在<b>游戏进行中</b>生效；未开局（大厅/等待）时不做半颗心保底。
 *
 * <p>判定取「relay 对局阶段」与「Bingo 状态」的并集：
 *
 * <ul>
 *   <li>relay 装了且阶段不是 {@code IDLE}/{@code FINISHED} → 在游戏内
 *       （{@code COUNTDOWN}/{@code RUNNING}/{@code PAUSED}/{@code WAITING} 都算）；</li>
 *   <li>或者 Bingo 状态是 {@code starting}/{@code preloading}/{@code loading}/{@code countdown}/{@code playing}
 *       → 在游戏内（覆盖不装 relay、单跑 Bingo 的场景）；</li>
 *   <li>两者的状态都读不到（未安装/反射失败）→ 视为<b>不在</b>游戏内（保守：不保底）。</li>
 * </ul>
 *
 * <p>只读探针状态，不做任何写操作；每次判定只调用一次 {@link RelayBridge#phase()} 与
 * {@link BingoStateProbe#state()}，两者内部都已做异常吞掉处理。
 */
public final class GameActivity {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** relay 里「对局已开始但未结束」的阶段。 */
    private static final Set<String> ACTIVE_RELAY_PHASES =
            Set.of("COUNTDOWN", "RUNNING", "PAUSED", "WAITING");

    /** Bingo 里「对局已开始但未结束」的状态。 */
    private static final Set<String> ACTIVE_BINGO_STATES =
            Set.of("starting", "preloading", "loading", "countdown", "playing");

    private GameActivity() {}

    /** 当前是否在游戏内（relay 对局阶段 ∪ Bingo 状态）。 */
    public static boolean inGame() {
        String relayPhase = relayPhase();
        if (isActiveRelayPhase(relayPhase)) {
            return true;
        }
        return isActiveBingoState(bingoState());
    }

    /** 给 {@code /gameplay status} 的一句话。 */
    public static String describe() {
        String relayPhase = relayPhase();
        String bingoState = bingoState();
        if (inGame()) {
            return "进行中（relay=" + (relayPhase == null ? "?" : relayPhase)
                    + "，bingo=" + (bingoState == null ? "?" : bingoState) + "）";
        }
        return "未开始（relay=" + (relayPhase == null ? "?" : relayPhase)
                + "，bingo=" + (bingoState == null ? "?" : bingoState) + "）";
    }

    /** relay 对局阶段；未安装/读不到返回 {@code null}。 */
    static String relayPhase() {
        if (!RelayBridge.isAvailable()) {
            return null;
        }
        try {
            return RelayBridge.phase();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Bingo 状态名；未安装/读不到返回 {@code null}。 */
    static String bingoState() {
        try {
            return BingoStateProbe.state();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 纯函数（可单测）：relay 阶段是否算「游戏内」。 */
    public static boolean isActiveRelayPhase(String phase) {
        return phase != null && ACTIVE_RELAY_PHASES.contains(phase);
    }

    /** 纯函数（可单测）：Bingo 状态是否算「游戏内」。 */
    public static boolean isActiveBingoState(String state) {
        return state != null && ACTIVE_BINGO_STATES.contains(state);
    }
}
