package net.jhjack.gameplay.recipe;

/**
 * 「游戏开始时把全部可学习配方解锁给在线玩家」的<b>纯逻辑</b>状态机（0.9.33）。
 *
 * <p>本类不引用任何 Minecraft 类，可在普通 JVM 单测里断言；真正的
 * {@code ServerPlayer#awardRecipes(Collection<RecipeHolder<?>>)} 调用在
 * {@link GameStartRecipeUnlock} 里。
 *
 * <h2>需求</h2>
 *
 * <p>用户要求：<b>游戏开始时，直接用 recipe 给予玩家所有配方</b>（等价原版
 * {@code /recipe give @a *}）。每局第一次进入「游戏进行中」（{@code GameActivity.inGame()}）时，
 * 对当时所有在线玩家解锁 {@code RecipeManager#getLearnableRecipes()} 的全部配方：
 *
 * <ul>
 *   <li>开局时在线玩家 → 一批全部解锁（只做一次，同一局不重复）；</li>
 *   <li>开局时<b>没有</b>在线玩家 → 保持「待发放」状态，等第一个玩家 JOIN 时补发（这一批仍算开局批次）；</li>
 *   <li>开局之后才进服的迟到玩家 → 单独补发全部配方（{@code unlockAllForLateJoiners}）；</li>
 *   <li>对局结束（离开「游戏内」）→ 复位，下一局开局重新发；</li>
 *   <li>配置 {@code unlockAllOnGameStart=false} → 开局不发（迟到补发仍可独立开启）。</li>
 * </ul>
 *
 * <h2>状态机</h2>
 *
 * <pre>
 *   IDLE --(inGame 首次观测到 true)--> NEED_START_AWARD --(在线玩家 &gt; 0，发放成功)--> STARTED
 *     ^                                        |                                         |
 *     |                                        +--(在线 0 人)--> 保持，等 JOIN/下一 tick --+
 *     |                                                                                    |
 *     +----------------(连续 END_DEBOUNCE_CHECKS 次观测到 inGame=false)----------------------+
 * </pre>
 *
 * <p>本类只做决策，不做任何 IO / 发包 / 日志；发放结果由调用方用
 * {@link Session#markStartAwarded()} 回写。
 */
public final class GameStartRecipeUnlockPolicy {

    /** 轮询「是否进入游戏」的间隔（tick）。20 tick = 1 秒；开局发放最多延迟 1 秒。 */
    public static final int CHECK_INTERVAL_TICKS = 20;

    /**
     * 判定「对局结束」需要连续观测到多少次 {@code inGame=false}。
     *
     * <p>2 次（= {@value #CHECK_INTERVAL_TICKS} × 2 = 40 tick ≈ 2 秒）的抖动容忍：relay/Bingo
     * 状态在换阶段/换维时偶发单次读不到（反射失败返回 null），单次 false 不清状态，避免同局误重发。
     */
    public static final int END_DEBOUNCE_CHECKS = 2;

    private GameStartRecipeUnlockPolicy() {}

    /** 一局的状态。 */
    public enum Phase {
        /** 不在游戏内（等待下一局）。 */
        IDLE,
        /** 已进入游戏，但开局批次还没发放（在线 0 人等待 JOIN，或发放失败待重试）。 */
        NEED_START_AWARD,
        /** 本局开局批次已发放（或配置关闭了开局发放）：之后只处理迟到玩家。 */
        STARTED
    }

    /** 本次检查应该执行的动作。 */
    public enum Action {
        /** 什么都不做。 */
        NONE,
        /** 游戏已开始但当前没有在线玩家：保持待发放，等玩家 JOIN 补发（调用方只记一次日志）。 */
        WAIT_FOR_PLAYERS,
        /** 对<b>当前所有在线玩家</b>发放全部可学习配方（本局开局批次；发放成功后调 markStartAwarded）。 */
        AWARD_START_BATCH,
        /** 对<b>刚进服的这一名玩家</b>补发全部可学习配方（迟到补发）。 */
        AWARD_LATE_JOIN
    }

    /**
     * 一次 tick 检查的决策。
     *
     * <p>用 enum 而不是 record，避免调用方多一次装箱；语义足够。
     */
    public static Action tick(Session session, boolean inGame, int onlinePlayers, boolean unlockOnGameStart) {
        Session state = session == null ? new Session() : session;
        return state.tick(inGame, onlinePlayers, unlockOnGameStart);
    }

    /**
     * 单局状态机（一个服务器实例一个）。方法只在服务器线程调用，不需要同步。
     */
    public static final class Session {

        private Phase phase = Phase.IDLE;
        private int outOfGameChecks;
        private int gameStartsObserved;
        private int waitsForPlayersLogs;

        /** 轮询 tick：观测「是否在游戏内」并给出本 tick 决策。 */
        public Action tick(boolean inGame, int onlinePlayers, boolean unlockOnGameStart) {
            if (!inGame) {
                observeOutOfGame();
                return Action.NONE;
            }
            outOfGameChecks = 0;
            if (phase == Phase.IDLE) {
                phase = Phase.NEED_START_AWARD;
                gameStartsObserved++;
            }
            if (phase == Phase.NEED_START_AWARD) {
                if (!unlockOnGameStart) {
                    // 配置关闭开局发放：本局直接进入 STARTED（迟到补发仍按配置独立处理）。
                    phase = Phase.STARTED;
                    return Action.NONE;
                }
                if (onlinePlayers <= 0) {
                    return Action.WAIT_FOR_PLAYERS;
                }
                return Action.AWARD_START_BATCH;
            }
            return Action.NONE;
        }

        /**
         * 玩家 JOIN：只有「当前在游戏内」才可能发放。
         *
         * <p>若开局批次还欠着（开局时 0 名在线玩家 / tick 还没来得及观测到开局），
         * 这次 JOIN 就当作开局批次（对当前所有在线玩家发放）；否则按迟到补发配置决定。
         */
        public Action join(boolean inGame, boolean unlockOnGameStart, boolean unlockForLateJoiners) {
            if (!inGame) {
                return Action.NONE;
            }
            outOfGameChecks = 0;
            if (phase == Phase.IDLE) {
                phase = Phase.NEED_START_AWARD;
                gameStartsObserved++;
            }
            if (phase == Phase.NEED_START_AWARD) {
                if (unlockOnGameStart) {
                    return Action.AWARD_START_BATCH;
                }
                phase = Phase.STARTED;
                return unlockForLateJoiners ? Action.AWARD_LATE_JOIN : Action.NONE;
            }
            return unlockForLateJoiners ? Action.AWARD_LATE_JOIN : Action.NONE;
        }

        /**
         * 开局批次发放成功（或确认不需要发放）后回写：本局不再重发。
         *
         * <p>只有 {@link Phase#NEED_START_AWARD} 会被推进；重复调用是安全的空操作。
         */
        public void markStartAwarded() {
            if (phase == Phase.NEED_START_AWARD) {
                phase = Phase.STARTED;
            }
        }

        /** 服务器停止/重载状态时复位（下一局重新检测）。 */
        public void reset() {
            phase = Phase.IDLE;
            outOfGameChecks = 0;
            gameStartsObserved = 0;
            waitsForPlayersLogs = 0;
        }

        /** 当前阶段（诊断用）。 */
        public Phase phase() {
            return phase;
        }

        /** 是否「在游戏内但等待开场批次发放」。 */
        public boolean startAwardPending() {
            return phase == Phase.NEED_START_AWARD;
        }

        /** 连续观测到 {@code inGame=false} 的次数（诊断/单测用）。 */
        public int outOfGameChecks() {
            return outOfGameChecks;
        }

        /** 本次服务器启动以来观测到几次「进入游戏」（诊断/单测用）。 */
        public int gameStartsObserved() {
            return gameStartsObserved;
        }

        /** 已经为「等待玩家」打过几次日志（限制 WAIT_FOR_PLAYERS 的日志频率）。 */
        public int waitsForPlayersLogs() {
            return waitsForPlayersLogs;
        }

        /** 记一次「等待玩家进服」日志（调用方在真正打日志后调用）。 */
        public void countWaitLog() {
            waitsForPlayersLogs++;
        }

        private void observeOutOfGame() {
            if (phase == Phase.IDLE) {
                outOfGameChecks = 0;
                return;
            }
            outOfGameChecks++;
            if (outOfGameChecks >= END_DEBOUNCE_CHECKS) {
                phase = Phase.IDLE;
                outOfGameChecks = 0;
            }
        }
    }
}
