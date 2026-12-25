package net.jhjack.gameplay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.slf4j.Logger;

/**
 * {@code config/infinity-gameplay.json} 的运行期配置。
 *
 * <p>0.4.0 起本模组只剩三件事：
 *
 * <ol>
 *   <li><b>接力轮换时切随机 infinity 维度</b>：监听 relay-survival 的每队 {@code currentRunnerId}，
 *       交接后把该队送进一个新的随机 infinity 维度（含单人队按回合长度定时换维）；</li>
 *   <li><b>Bingo 卡池守卫</b>：在 Bingo 处于 {@code pregame} 时执行
 *       {@code /bingo filter +infinity_all_blocks +infinity_extra_goals -unobtainable}，
 *       再执行 {@code /bingo difficulty 0 0 0 0 25}（让 719 方块 + 自定义目标从 D 档均匀抽 25 格）；</li>
 *   <li><b>客户端去品牌 / 进服提示</b>：{@code preLaunch} 阶段改写 Bingo 的
 *       {@code config.json}（隐藏标题界面「BINGO!」快捷开始按钮、默认隐藏进服大厅提示），
 *       并在玩家进服时把其 Bingo 偏好 {@code hideLobbyPrompt} 置 true。</li>
 * </ol>
 *
 * <p>字段即 JSON 键名，Gson 直接反序列化；缺失键保留默认值，未知键忽略。旧版配置里的
 * {@code intervalMinutes} / {@code startDimension} / {@code skygridId} / {@code bingo.items} /
 * {@code relay.bingoItems} / {@code relay.bingoSyncTeams} 等字段会被自动忽略，不影响本版启动。
 */
public final class GameplayConfig {

    /**
     * 新默认 Bingo 卡池 filter（0.5.0 起）：<b>全部生存可获得物品</b>（方块 + 非方块）+ 自定义复合目标。
     *
     * <p>0.4.0 的池子只有 719 个方块（{@code infinity_all_blocks}）；0.5.0 换成
     * {@code infinity_all_items}（1304 个物品，含方块），每个 {@code item} 格子的 count 由
     * {@code ItemCountRandomizer} 运行期随机 1~min(64, 物品堆叠上限)。
     */
    public static final String DEFAULT_BINGO_FILTER =
            "+infinity_all_items +infinity_relay_goals -unobtainable";

    /** 0.3.x 的旧默认 filter；迁移时若检测到它会被换成 {@link #DEFAULT_BINGO_FILTER}。 */
    public static final String LEGACY_BINGO_FILTER = "+infinity_all_blocks -unobtainable";

    /** 0.4.0 的旧默认 filter（只有方块）；迁移时同样会被换成 {@link #DEFAULT_BINGO_FILTER}。 */
    public static final String LEGACY_BINGO_FILTER_V2 =
            "+infinity_all_blocks +infinity_extra_goals -unobtainable";

    /** S 铜系列、A 随机复合、B 固定复合、C1 普通击杀、C2 寻找结构、C3 其他进度、D 物品。 */
    public static final int[] DEFAULT_ITEM_DISTRIBUTION = {1, 5, 0, 1, 1, 2, 15};
    public static final String LEGACY_RELAY_FILTER = "+infinity_all_items +infinity_extra_goals -unobtainable";
    public static final int[] LEGACY_ITEM_DISTRIBUTION_V4 = {1, 4, 3, 2, 15};

    /**
     * 默认卡面目标（怎样算完成一张卡）：{@code lines:1} = 完成 1 条连线即算赢
     * （配合 {@code winCondition = cards:1}，即「完成 1 条线就获胜」）。
     */
    public static final String DEFAULT_CARD_GOAL = "lines:1";

    /** 0.7.0 及更早的默认分布（全部 25 格都从 D 档抽）；迁移时会被换成新默认。 */
    public static final int[] LEGACY_ITEM_DISTRIBUTION = {0, 0, 0, 0, 25};

    /** 0.8.0 的默认分布（B=8 复合 / C=2 击杀 / D=15 物品）；迁移时会被换成 0.9.0 的默认。 */
    public static final int[] LEGACY_ITEM_DISTRIBUTION_V2 = {0, 0, 8, 2, 15};

    /** 0.9.0 早版的默认分布（A=4 随机池 / B=4 固定复合）；铜系列独立成 S=1 后迁移为新默认。 */
    public static final int[] LEGACY_ITEM_DISTRIBUTION_V3 = {0, 4, 4, 2, 15};

    /** Gameplay 拆分 C 档，传给 YAMB 时再合并为五档。 */
    public static final int TIER_COUNT = 7;

    /**
     * Bingo 目标判定（{@code ScoredItemCheck#tickCard}）的默认节流间隔（服务器 tick）。
     *
     * <p>见 {@link net.jhjack.gameplay.bingo.BingoObjectiveThrottle}：Bingo 每 tick 都会把每个在线
     * 玩家的整个背包展开成 List 再与全部卡面目标逐一比对，线上 45 秒 JFR 里占 Server thread 采样的
     * <b>67%</b>。默认 3 tick 把这项固定成本压到约 1/3，判定延迟最多 0.15 s，肉眼无感。
     */
    public static final int DEFAULT_OBJECTIVE_TICK_INTERVAL_TICKS = 3;

    /** 节流间隔允许的上限（tick），再大判定延迟就肉眼可见了。 */
    public static final int MAX_OBJECTIVE_TICK_INTERVAL_TICKS = 20;

    /**
     * 配置结构版本：0/缺省 = 0.2.x；1 = 0.3.x；2 = 0.4.0；3 = 0.5.0；4 = 0.7.0；5 = 0.8.0；6 = 0.9.0；7 = 0.9.1；8 = 0.9.7，9 = 任务配置，10 = C 档拆分。
     * 用于把旧配置里的 {@code relay.enabled=false} 迁移为「默认接管」，并把旧默认 filter 换新。
     */
    public int configVersion = 10;

    /**
     * 主模组（infinity）联动配置。
     *
     * <p>主模组 0.1.1-M33 新增 {@code bedAndAnchorRespawn}（随机维度里床/重生锚能否设置重生点，
     * 主模组默认 {@code false}）。gameplay 装载时默认把它打开，让玩家可以用床/重生锚设置自己的重生点
     * （与 0.4.0 以来「进入维度时 spawnpoint 一次」的策略互补：玩家主动设床后以床为准）。
     */
    public MainMod mainmod = new MainMod();

    /** 主模组联动配置。 */
    public static final class MainMod {
        /** 是否在 preLaunch 把主模组的 {@code bedAndAnchorRespawn} 设为 true（默认 true）。 */
        public boolean enableBedAndAnchorRespawn = true;

        public String describe() {
            return "enableBedAndAnchorRespawn=" + enableBedAndAnchorRespawn;
        }
    }

    /** Bingo 卡池守卫配置。 */
    public Bingo bingo = new Bingo();

    /** 非生物伤害免死配置。 */
    public DeathProtection deathProtection = new DeathProtection();

    /** 虚空救援配置。 */
    public VoidRescue voidRescue = new VoidRescue();

    /** 接力换维配置。 */
    public Relay relay = new Relay();

    /** 远古守卫者（Elder Guardian）联动配置（0.9.26）。 */
    public ElderGuardian elderGuardian = new ElderGuardian();

    /**
     * 原版配方书配置（0.9.33）：游戏开始时把全部可学习配方解锁给玩家。
     *
     * <p>缺失该段时 Gson 保留默认值（两项都开），下一次 {@link #save} 会把它们写进配置文件；
     * 旧配置无需迁移（新段没有旧语义，{@code configVersion} 保持 8）。
     */
    public RecipeBook recipeBook = new RecipeBook();

    /** Global opt-in. Only the current Bingo runner receives local information. */
    public boolean speedrun = false;
    public SpeedrunOptions speedrunOptions = new SpeedrunOptions(false, false, false, false);

    public record SpeedrunOptions(boolean soloOnly, boolean restricted, boolean sounds, boolean upgrades) {}


    /** 原版配方书（全配方解锁）配置。 */
    public static final class RecipeBook {

        /**
         * 是否在每局游戏开始时对<b>所有在线玩家</b>解锁全部可学习配方（默认开）。
         *
         * <p>等价原版 {@code /recipe give @a *}：{@code RecipeManager#getLearnableRecipes()}
         * 的全部配方（原版 + 本模组静态 11 + 每局动态 2 + 其它 mod；特殊配方由原版跳过）。
         * 关闭后开局不批量发放（迟到补发可独立开启）。
         */
        public boolean unlockAllOnGameStart = true;

        /**
         * 游戏进行中才进服的迟到玩家是否也补发全部可学习配方（默认开）。
         *
         * <p>JOIN 时立即发一次（幂等）；已解锁的配方不会重复发包。
         */
        public boolean unlockAllForLateJoiners = true;

        public String describe() {
            return "recipeBook.unlockAllOnGameStart=" + unlockAllOnGameStart
                    + ", recipeBook.unlockAllForLateJoiners=" + unlockAllForLateJoiners;
        }
    }

    /** 远古守卫者联动配置。 */
    public static final class ElderGuardian {
        /** 是否禁用远古守卫者的挖掘疲劳效果（默认开）。 */
        public boolean disableMiningFatigue = true;

        /** 是否只在 relay/Bingo 对局进行中生效（false = 任何时间都生效，默认 false）。 */
        public boolean onlyDuringGame = false;

        public String describe() {
            return "elderGuardian.disableMiningFatigue=" + disableMiningFatigue
                    + ", elderGuardian.onlyDuringGame=" + onlyDuringGame;
        }
    }

    /** Bingo 卡池 / 卡面 / 客户端提示配置。 */
    public static final class Bingo {

        /** 是否在 Bingo 每次回到 {@code pregame} 时自动套用 {@link #filter}。 */
        public boolean applyFilter = true;

        /**
         * 卡池 filter（Bingo 官方 {@code /bingo filter} 语法，空格分隔）。
         * 空字符串 = 不执行 filter（回退到 Bingo 自带 Everything，不建议）。
         */
        public String filter = DEFAULT_BINGO_FILTER;

        /** 进服时是否替玩家把 Bingo 偏好 {@code hideLobbyPrompt} 置 true（不再弹「大厅模式」提示）。 */
        public boolean hideLobbyPrompt = true;

        /** preLaunch 时是否改写 Bingo 客户端配置 {@code showQuickStartButton=false}（隐藏标题界面「BINGO!」按钮）。 */
        public boolean hideQuickStartButton = true;

        /** 是否在每次 {@code pregame} 执行 {@code /bingo difficulty}（{@link #itemDistribution}）。 */
        public boolean applyCardDifficulty = true;

        /**
         * Bingo 目标判定的最小间隔（服务器 tick）；{@code 0} = 不节流（回到 Bingo 原行为）。
         *
         * <p>Bingo 的 {@code ScoredItemCheck#tickCard} 每 tick 会把每个在线玩家的整个背包
         * （含潜影盒/收纳袋里的嵌套容器）展开成 List，再与整张卡面（25 格）的目标逐一比对。
         * 线上 45 秒 JFR 里这一项占 {@code Server thread} 采样的 <b>67%</b>（热点
         * {@code kotlin.sequences.TransformingSequence$iterator$1.hasNext()} 21.9%、
         * {@code ItemStackImpl.getContainerInventory()} 5.5%、
         * {@code Inventory.getItem(int)} 4.7%），是「MSPT 一直 50–145 不降、视距调到 2 也没用」的
         * 固定成本来源：它随在线人数与背包物品数增长，与世界生成/掉落物/客户端无关。
         *
         * <p>{@code ScoredItemCheckMixin} 在 {@code tickCard} 的 HEAD 处按卡独立节流。
         * 每张卡的判定间隔默认 3 tick（20 TPS 时约 0.15 秒），同卡内共用一次背包快照。
         *
         * <p>第一版用毫秒（50 ms）在线上实测完全无效：20 TPS 下每 tick 正好 50 ms，总是跨过阈值。
         * 因此这里改用服务器 tick 计数，语义不受 TPS 影响。
         */
        public int objectiveTickIntervalTicks = DEFAULT_OBJECTIVE_TICK_INTERVAL_TICKS;

        /**
         * 是否把卡面 {@code item} 格子的数量随机化（0.5.0，默认开）。
         *
         * <p>由 {@code ItemCountRandomizer} + {@code BingoObjectiveManagerMixin} 在 Bingo
         * 生成卡面显示前把顶层 {@code item} 格子的 {@code itemCount} 改成本次抽到的随机值；
         * Bingo 未安装 / mixin 未应用时该项无效果（卡面数量保持 JSON 里的值）。
         */
        public boolean randomizeItemCount = true;

        /** 随机数量的下限（含）。 */
        public int itemCountMin = 1;

        /** 随机数量的上限（含）；实际还会被物品堆叠上限与 64 收口。 */
        public int itemCountMax = 64;

        /**
         * 每步“跳过家族、直接从 1340 池随机抽”的概率（0..1；默认 0.15）。
         *
         * <p>随机化复合目标抽第一个物品是均匀的；后续物品有 {@code 1 - 该值} 的概率从
         * “与第一个物品同 tag 家族”的子池里抽，否则全池随机（保证长序列也有变化）。
         */
        public double randomGoalEscapeProbability = 0.15;

        /**
         * 是否把复合目标（{@code all_of} / {@code one_of} / {@code some_of}）的<b>种类集合</b>
         * 随机化（0.6.0，默认开）。
         *
         * <p>由 {@code CompositeGoalRandomizer} 在 {@code BingoObjectiveManager#init(BingoCard)}
         * 的 HEAD（与物品数量随机化同一趟遍历）里，把顶层复合目标的成员集合从 JSON 的静态集合
         * 换成「按卡种子抽出的 K 个成员」，并同步调整 {@code min}/{@code max} 保证可完成。
         * 卡面 {@code objectives} 里只换对象、不删条目，所以未抽中的成员仍可正常解析。
         *
         * <p>Bingo 未安装 / mixin 未应用 / 结构变化时该项无效果（卡面保持 JSON 静态集合）。
         */
        public boolean randomizeCompositeGoals = true;

        /** 复合目标最少抽几种（≥1，且 ≤ {@link #compositeGoalMaxKinds}）。 */
        public int compositeGoalMinKinds = 2;

        /** 复合目标最多抽几种（≤12；实际还会被成员数收口）。 */
        public int compositeGoalMaxKinds = 6;

        /**
         * 卡面难度分布 {@code [S, A, B, C, D]}（默认 {@code [0,0,0,0,25]}）。
         *
         * <p>每项 0..25，总和 ≤25；sanitize 时越界会夹取并记 WARN。Bingo 的
         * {@code /bingo difficulty} 会让卡面立刻重生成，因此必须排在 {@code /bingo filter} 之后。
         */
        /**
     * 卡面目标（怎样算完成一张卡）：{@code lines:N}（完成 N 条线）/ {@code items:N}（收集 N 格）
     * / {@code full_card}（全卡）。
     *
     * <p>默认 {@code lines:1}：配合 {@code winCondition = cards:1} 即「完成 1 条连线就算获胜」。
     *
     * <p>注意 Bingo 2.15.1 的 {@code /bingo goal lines N} 命令是坏的（{@code Expected integer}，
     * 见 docs/bingo-win-condition.md），所以本项由 gameplay 在 preLaunch 写进
     * {@code config/yet-another-minecraft-bingo/game-options.json}，并在每次 PREGAME 用反射校验。
     */
    public String cardGoal = DEFAULT_CARD_GOAL;

    /** preLaunch 是否把 {@link #cardGoal} 写进 {@code game-options.json}（关闭则只做 PREGAME 校验）。 */
    public boolean applyCardGoal = true;

    /**
     * 胜利条件「打几张卡」（Bingo 的 {@code winCondition.cards}，UI 名「Play until...」）。
     *
     * <p>默认 {@code 1}：打完 1 张卡即结束整局（配合 {@link #cardGoal} 的 {@code lines:1}
     * 就是「完成 1 条连线就算获胜」）。{@code 0} = 不接管（保留 Bingo 内存里的值）。
     */
    public int winConditionCards = 1;

    /** preLaunch / PREGAME 是否套用 {@link #winConditionCards}（关闭则不动 Bingo 的 winCondition）。 */
    public boolean applyWinCondition = true;

        public int[] itemDistribution = DEFAULT_ITEM_DISTRIBUTION.clone();
        public boolean probabilityMode = false;
        public int[] slotWeights = {4, 20, 0, 4, 4, 8, 60};
        public int allOfMinKinds = 3;
        public int allOfMaxKinds = 5;

        /** 检查 Bingo 状态的周期（tick，默认 100 = 5 秒）。 */
        public int checkIntervalTicks = 100;

        public String describe() {
            return "bingo.applyFilter=" + applyFilter + ", filter='" + filter + "'"
                    + ", hideLobbyPrompt=" + hideLobbyPrompt
                    + ", hideQuickStartButton=" + hideQuickStartButton
                    + ", applyCardDifficulty=" + applyCardDifficulty
                    + ", cardGoal=" + cardGoal
                + ", applyCardGoal=" + applyCardGoal
                + ", winConditionCards=" + winConditionCards
                + ", applyWinCondition=" + applyWinCondition
                + ", itemDistribution=" + formatDistribution(itemDistribution)
                    + ", probabilityMode=" + probabilityMode + ", slotWeights=" + formatDistribution(slotWeights)
                    + ", allOfKinds=" + allOfMinKinds + ".." + allOfMaxKinds
                    + ", randomizeItemCount=" + randomizeItemCount
                    + ", itemCount=" + itemCountMin + ".." + itemCountMax
                    + ", randomizeCompositeGoals=" + randomizeCompositeGoals
                    + ", compositeGoalKinds=" + compositeGoalMinKinds + ".." + compositeGoalMaxKinds
                    + ", randomGoalEscape=" + randomGoalEscapeProbability
                    + ", checkIntervalTicks=" + checkIntervalTicks + ", objectiveTickIntervalTicks=" + objectiveTickIntervalTicks;
        }
    }

    /** 非生物伤害免死配置（0.9.5）：虚空/摔落/窒息/火焰等伤害最多把生命压到半颗心。 */
    public static final class DeathProtection {

        /** 总开关（默认开启）。 */
        public boolean enabled = true;

        /** 触发保底后的生命值下限（{@code 1.0} = 半颗心）。 */
        public double healthFloor = 1.0;

        /** 火焰伤害把玩家压到下限时，熄灭一次身上的火（熔岩会立刻重新点燃）。 */
        public boolean extinguishFire = true;

        /**
         * 是否只在**游戏内**生效（默认 {@code true}）。
         *
         * <p>未开局（大厅/等待，relay 阶段 {@code IDLE}/{@code FINISHED} 且 Bingo 状态
         * {@code pregame}/{@code postgame}）时不做半颗心保底；{@code /kill} 命中时也永远不保底。
         */
        public boolean onlyDuringGame = true;

        public String describe() {
            return "enabled=" + enabled + ", healthFloor=" + healthFloor
                    + ", extinguishFire=" + extinguishFire + ", onlyDuringGame=" + onlyDuringGame;
        }
    }

    /** 虚空救援配置（0.9.1）：掉进虚空只受一次伤害，然后拉回陆地。 */
    public static final class VoidRescue {

        /** 总开关。 */
        public boolean enabled = true;

        /** 一次虚空伤害的量（4.0 = 2 颗心；原版虚空每 tick 4.0）。 */
        public double damage = 4.0;

        /** 低于 {@code minY - voidDepth} 才判定为掉进虚空。 */
        public int voidDepth = 8;

        /** 站得比 {@code minY + safeMargin} 高、且 onGround 时才记录安全点。 */
        public int safeMargin = 8;

        /** 多久检查一次（tick）。默认每 tick：必须比原版「掉出世界每 tick 4 点伤害」更快，
         * 否则 20 点血的玩家会在两次检查之间被原版打死。 */
        public int checkIntervalTicks = 1;

        /** 同一玩家两次救援的最小间隔（tick）。 */
        public int cooldownTicks = 40;

        public String describe() {
            return "enabled=" + enabled + ", damage=" + damage + ", voidDepth=" + voidDepth
                    + ", safeMargin=" + safeMargin + ", checkIntervalTicks=" + checkIntervalTicks
                    + ", cooldownTicks=" + cooldownTicks;
        }
    }

    /** 接力换维配置。 */
    public static final class Relay {

        /** 总开关：true = 自动接管 relay 对局的换维（默认开）。 */
        public boolean enabled = true;

        /**
         * 是否只接管 Bingo 模式（默认 true）。
         *
         * <p>relay 的普通/挑战赛/感染模式有自己的队伍维度与传送门映射，本模组不应插手；
         * 只有 relay 内置的 Bingo 模式是「所有队共用一个世界」，需要本模组提供随机 infinity 维度。
         * 设为 false 时所有 relay 模式都会在交接时换维（不推荐）。
         */
        public boolean bingoOnly = true;

        /** 首个接力者出现时是否立刻分配随机维度（false = 等第一次交接后才开始换维）。 */
        public boolean hopOnStart = true;    /**
     * 换维时是否把同队的**旁观者**一起带走（默认 {@code true}）。
     *
     * <p>旁观者是否被"拉回"由 relay 的 Bingo 旁观牵引决定（0.9.8 起等待 relay 侧改成
     * 「最近的生存玩家（不分队伍）」规则，详见 docs/relay-leash-handoff-prompt.md）；
     * 本项只控制**换维那一跳**要不要带走本队旁观者。
     */
    public boolean moveSpectators = true;

        /** 是否强制接力者留在本队分配的维度（走传送门/回世界会被拉回）。 */
        public boolean keepInAssignedDimension = true;

        /** 选维度时是否避开 43 个硬编码 G 维度（skygrid 等）。 */
        public boolean avoidSpecialDimensions = true;

        /** 每支队伍最近用过的维度不重复（按队伍记录，0 = 不去重）。 */
        public int avoidRecentPerTeam = 3;

        /** 未提前预热的交接需要等多少 tick 再尝试换维。已预热的交接直接检查落点。 */
        public int hopDelayTicks = 10;

        /**
         * 最小换维间隔（秒）：<b>只对非 Bingo 模式生效</b>（{@code relay.bingoOnly=false} 且当前不是
         * Bingo 时）。0.9.18 起语义从「丢弃交接」改为「延后执行」：同一队伍相邻两次交接间隔小于该值时，
         * 本次交接<b>仍然会排队</b>，但要等到 {@code 上次跳维 tick + 该值 * 20} 才真正换新维度；
         * Bingo 模式下本项被忽略。手动 skip/back/remove 不触发自然交接换维。
         *
         * <p>设为 {@code 0} 可关闭节流。到达区块仍需预热完成，服务器才会传送队伍。
         */
        public int hopMinIntervalSeconds = 30;

        /**
         * 主模组 watchdog（{@code PerformanceGuard}）隔离某个随机维度时，是否立即把该队伍送到
         * <b>下一个维度</b>（不等待接力轮换，见 0.9.4）。
         */
        public boolean watchdogHop = true;

        /**
         * 是否整体关闭 relay 的 Bingo 旁观牵引（默认 {@code false} = 保留 relay 规则 A）。
         *
         * <p>relay 1.45.0 起 Bingo 牵引规则是 A：旁观者周围 {@code spectatorLeashRadius}（默认 32）格内
         * 有<b>任何</b>存活玩家（不分队伍）就不动，否则被拉到他最近的存活玩家身边——所以旁观者可以
         * 待在其他队伍接力者所在维度观战。
         *
         * <p>设成 {@code true} 时 gameplay 在 preLaunch 把 {@code config/relay-survival.json} 的
         * {@code bingoLeashSpectators} 写成 {@code false}，完全关闭 Bingo 旁观牵引。
         */
        public boolean freeBingoSpectators = false;

        /** 是否在动作栏向本队显示刚抵达的维度编号。 */
        public boolean announce = true;

        /** 单人队（{@code order.size()<=1}）是否由本模组接管回合计时（relay 自己不计时）。 */
        public boolean soloTurnTimer = true;

        /** 兼容回退秒数。单人队正常沿用 Relay 的每棒时长，只有无法读取队伍及接力配置时才使用此值。 */
        public int soloTurnSeconds = 600;

        /** 是否启用 {@code /relay vote} 投票跳过当前维度（默认开）。 */
        public boolean voteSkipEnabled = true;

        /** 每支队伍至少需要多少人投票才算该队同意（默认 1）。 */
        public int voteSkipVotesPerTeam = 1;

        /** 投票通过跳维后的冷却秒数，避免连续瞬间连跳（默认 10）。 */
        public int voteSkipCooldownSeconds = 10;

        public String describe() {
            return "relay.enabled=" + enabled + ", bingoOnly=" + bingoOnly
                    + ", hopOnStart=" + hopOnStart + ", moveSpectators=" + moveSpectators
                    + ", keepInAssigned=" + keepInAssignedDimension
                    + ", avoidSpecial=" + avoidSpecialDimensions
                    + ", avoidRecentPerTeam=" + avoidRecentPerTeam
                    + ", hopDelayTicks=" + hopDelayTicks
                    + ", hopMinIntervalSeconds=" + hopMinIntervalSeconds
                    + "（仅非 Bingo 生效）"
                    + ", watchdogHop=" + watchdogHop
                    + ", soloTurnTimer=" + soloTurnTimer + ", soloTurnSeconds=" + soloTurnSeconds
                    + ", freeBingoSpectators=" + freeBingoSpectators
                    + ", voteSkipEnabled=" + voteSkipEnabled
                    + ", voteSkipVotesPerTeam=" + voteSkipVotesPerTeam
                    + ", voteSkipCooldownSeconds=" + voteSkipCooldownSeconds
                    + ", announce=" + announce;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 读取配置；文件不存在时写入默认配置。任何解析失败都退化成默认值并记日志。 */
    public static GameplayConfig load(Path path, Logger log) {
        GameplayConfig config = new GameplayConfig();
        if (!Files.exists(path)) {
            log.info("[gameplay] 配置文件不存在，写入默认配置: {}", path);
            config.save(path, log);
            return config;
        }
        // Gson 会先执行字段初始化器（configVersion 默认 2），所以必须看原始 JSON 里有没有这个键、
        // 以及它的数值，才能判断是不是 0.2.x / 0.3.x 的旧配置。
        int rawVersion = -1;
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            rawVersion = readConfigVersion(json);
            GameplayConfig loaded = GSON.fromJson(json, GameplayConfig.class);
            if (loaded != null) {
                config = loaded;
            } else {
                log.warn("[gameplay] 配置文件为空，使用默认配置: {}", path);
            }
        } catch (IOException | JsonSyntaxException e) {
            log.error("[gameplay] 读取配置失败，使用默认配置: {}", e.toString());
            return new GameplayConfig();
        }
        // 0.3.1 迁移：0.2.x / 0.3.0 早期生成的配置没有 configVersion，且往往带着
        // relay.enabled=false（旧版只在 /gameplay relay start 时临时打开）。0.3.x 起默认接管。
        // 0.4.0 迁移（configVersion<2）：同一批旧配置继续升级到 2，并把旧默认 filter 换新。
        // 0.5.0 迁移（configVersion<3）：卡池从「只有方块」换成「全部物品」，旧默认 filter 同样换新。
        if (rawVersion < 8) {
            config.configVersion = 8;
            if (config.bingo != null && config.bingo.filter != null) {
                String filter = config.bingo.filter.strip();
                if (LEGACY_BINGO_FILTER.equals(filter) || LEGACY_BINGO_FILTER_V2.equals(filter)) {
                    log.info("[gameplay] 旧配置迁移：bingo.filter '{}' -> '{}'（0.5.0 卡池含全部物品）",
                            filter, DEFAULT_BINGO_FILTER);
                    config.bingo.filter = DEFAULT_BINGO_FILTER;
                }
            }
            if (rawVersion < 2 && config.relay != null && !config.relay.enabled) {
                log.info("[gameplay] 旧配置迁移：relay.enabled=false -> true（0.3.x 起默认接管 relay）");
                config.relay.enabled = true;
            }
            // 0.8.0 / 0.9.0 迁移：旧默认分布换成当前默认（0.9.0：A=4 随机池 / B=4 固定复合 /
            // C=2 击杀 / D=15 物品）。
            if (config.bingo != null
                    && (java.util.Arrays.equals(config.bingo.itemDistribution,
                            LEGACY_ITEM_DISTRIBUTION)
                        || java.util.Arrays.equals(config.bingo.itemDistribution,
                            LEGACY_ITEM_DISTRIBUTION_V2)
                        || java.util.Arrays.equals(config.bingo.itemDistribution,
                            LEGACY_ITEM_DISTRIBUTION_V3))) {
                log.info("[gameplay] 旧配置迁移：bingo.itemDistribution {} -> {}（0.9.0 随机池/固定复合拆档）",
                        formatDistribution(config.bingo.itemDistribution),
                        formatDistribution(DEFAULT_ITEM_DISTRIBUTION));
                config.bingo.itemDistribution = DEFAULT_ITEM_DISTRIBUTION.clone();
            }
        }
        if (rawVersion < 9 && config.bingo != null) {
            if (LEGACY_RELAY_FILTER.equals(config.bingo.filter)) config.bingo.filter = DEFAULT_BINGO_FILTER;
            if (java.util.Arrays.equals(config.bingo.itemDistribution, LEGACY_ITEM_DISTRIBUTION_V4)) {
                config.bingo.itemDistribution = DEFAULT_ITEM_DISTRIBUTION.clone();
            }
        }
        config.sanitize(log);
        // 写回：把缺失的键补进去，并把 0.2.x 的旧键自然清掉（Gson 只序列化本类字段）。
        config.save(path, log);
        return config;
    }

    /** 读原始 JSON 里的 {@code configVersion}；缺键/非数字返回 -1（视为最旧的 0.x 配置）。 */
    static int readConfigVersion(String json) {
        if (json == null || json.isBlank()) return -1;
        try {
            JsonElement element = JsonParser.parseString(json);
            if (element != null && element.isJsonObject()) {
                JsonObject object = element.getAsJsonObject();
                JsonElement version = object.get("configVersion");
                if (version != null && version.isJsonPrimitive()
                        && version.getAsJsonPrimitive().isNumber()) {
                    return version.getAsInt();
                }
            }
        } catch (RuntimeException ignored) {
            // 解析失败交给后面的 GSON.fromJson，走「解析失败用默认配置」路径。
        }
        return -1;
    }

    /** 把越界值夹回合法区间。 */
    public void sanitize(Logger log) {
        if (configVersion < 10) {
            configVersion = 10;
        }
        if (speedrunOptions == null) speedrunOptions = new SpeedrunOptions(false, false, false, false);
        if (bingo == null) {
            log.warn("[gameplay] 配置里的 bingo 段为 null，已使用默认值");
            bingo = new Bingo();
        }
        if (bingo.cardGoal == null || !isValidCardGoal(bingo.cardGoal)) {
            log.warn("[gameplay] bingo.cardGoal={} 不合法（应为 lines:N / items:N / full_card），回退默认 {}",
                    bingo.cardGoal, DEFAULT_CARD_GOAL);
            bingo.cardGoal = DEFAULT_CARD_GOAL;
        }
        if (bingo.winConditionCards < 0 || bingo.winConditionCards > 99) {
            int clamped = Math.max(0, Math.min(99, bingo.winConditionCards));
            log.warn("[gameplay] bingo.winConditionCards={} 越界（0..99），已修正为 {}",
                    bingo.winConditionCards, clamped);
            bingo.winConditionCards = clamped;
        }
        if (bingo.filter == null) {
            // 空字符串是合法值（表示不执行 filter），只有 null 才回退默认。
            bingo.filter = DEFAULT_BINGO_FILTER;
        }
        if (bingo.checkIntervalTicks < 20 || bingo.checkIntervalTicks > 1200) {
            int clamped = Math.max(20, Math.min(1200, bingo.checkIntervalTicks));
            log.warn("[gameplay] bingo.checkIntervalTicks={} 越界（20..1200），已修正为 {}",
                    bingo.checkIntervalTicks, clamped);
            bingo.checkIntervalTicks = clamped;
        }
        bingo.itemDistribution = sanitizeDistribution(bingo.itemDistribution, log);
        bingo.slotWeights = expandLegacyDistribution(bingo.slotWeights);
        if (!net.jhjack.gameplay.bingo.BingoDistribution.valid(bingo.slotWeights, 100)) {
            log.warn("[gameplay] Bingo 概率必须为七个非负整数并合计 100，已恢复默认值");
            bingo.slotWeights = new Bingo().slotWeights;
        }
        bingo.allOfMinKinds = Math.clamp(bingo.allOfMinKinds, 1, 16);
        bingo.allOfMaxKinds = Math.clamp(bingo.allOfMaxKinds, bingo.allOfMinKinds, 16);
        // 物品数量随机区间：下限至少 1，上限至少等于下限且不超过 64（Bingo 的判定按原始值，
        // 更大的数字没有意义；实际还会被物品堆叠上限收口）。
        if (bingo.itemCountMin < 1) {
            log.warn("[gameplay] bingo.itemCountMin={} < 1，已修正为 1", bingo.itemCountMin);
            bingo.itemCountMin = 1;
        }
        if (bingo.randomGoalEscapeProbability < 0.0 || bingo.randomGoalEscapeProbability > 1.0) {
            double clamped = Math.max(0.0, Math.min(1.0, bingo.randomGoalEscapeProbability));
            log.warn("[gameplay] bingo.randomGoalEscapeProbability={} 越界（0..1），已修正为 {}",
                    bingo.randomGoalEscapeProbability, clamped);
            bingo.randomGoalEscapeProbability = clamped;
        }
        if (bingo.compositeGoalMinKinds < 1 || bingo.compositeGoalMaxKinds > 12
                || bingo.compositeGoalMaxKinds < bingo.compositeGoalMinKinds) {
            int low = Math.max(1, Math.min(12, bingo.compositeGoalMinKinds));
            int high = Math.max(low, Math.min(12, bingo.compositeGoalMaxKinds));
            log.warn("[gameplay] bingo.compositeGoalMinKinds/MaxKinds={}/{} 越界（1..12），已修正为 {}/{}",
                    bingo.compositeGoalMinKinds, bingo.compositeGoalMaxKinds, low, high);
            bingo.compositeGoalMinKinds = low;
            bingo.compositeGoalMaxKinds = high;
        }
        if (bingo.itemCountMax < bingo.itemCountMin || bingo.itemCountMax > 64) {
            int clamped = Math.max(bingo.itemCountMin, Math.min(64, bingo.itemCountMax));
            log.warn("[gameplay] bingo.itemCountMax={} 越界（{}..64），已修正为 {}",
                    bingo.itemCountMax, bingo.itemCountMin, clamped);
            bingo.itemCountMax = clamped;
        }

        if (bingo.objectiveTickIntervalTicks < 0
                || bingo.objectiveTickIntervalTicks > MAX_OBJECTIVE_TICK_INTERVAL_TICKS) {
            int clamped = Math.max(0,
                    Math.min(MAX_OBJECTIVE_TICK_INTERVAL_TICKS, bingo.objectiveTickIntervalTicks));
            log.warn("[gameplay] bingo.objectiveTickIntervalTicks={} 越界（0..{}），已修正为 {}",
                    bingo.objectiveTickIntervalTicks, MAX_OBJECTIVE_TICK_INTERVAL_TICKS, clamped);
            bingo.objectiveTickIntervalTicks = clamped;
        }
        // 复合目标抽几种：min ≥1、max ≥min、两者都 ≤12（成员再多也只需要一小撮）。
        int[] kinds = sanitizeKindRange(bingo.compositeGoalMinKinds, bingo.compositeGoalMaxKinds);
        if (kinds[0] != bingo.compositeGoalMinKinds || kinds[1] != bingo.compositeGoalMaxKinds) {
            log.warn("[gameplay] bingo.compositeGoalMinKinds/MaxKinds={}/{} 越界"
                            + "（1..12 且 max ≥ min），已修正为 {}/{}",
                    bingo.compositeGoalMinKinds, bingo.compositeGoalMaxKinds, kinds[0], kinds[1]);
            bingo.compositeGoalMinKinds = kinds[0];
            bingo.compositeGoalMaxKinds = kinds[1];
        }
        if (mainmod == null) {
            log.warn("[gameplay] mainmod 段缺失，补默认值");
            mainmod = new MainMod();
        }
        if (deathProtection == null) {
            log.warn("[gameplay] deathProtection 段缺失，补默认值");
            deathProtection = new DeathProtection();
        }
        if (deathProtection.healthFloor < 0.5 || deathProtection.healthFloor > 20.0) {
            double clamped = Math.max(0.5, Math.min(20.0, deathProtection.healthFloor));
            log.warn("[gameplay] deathProtection.healthFloor={} 越界（0.5..20），已修正为 {}",
                    deathProtection.healthFloor, clamped);
            deathProtection.healthFloor = clamped;
        }
        if (voidRescue == null) {
            log.warn("[gameplay] voidRescue 段缺失，补默认值");
            voidRescue = new VoidRescue();
        }
        if (voidRescue.damage < 0.0 || voidRescue.damage > 40.0) {
            double clamped = Math.max(0.0, Math.min(40.0, voidRescue.damage));
            log.warn("[gameplay] voidRescue.damage={} 越界（0..40），已修正为 {}", voidRescue.damage, clamped);
            voidRescue.damage = clamped;
        }
        if (voidRescue.voidDepth < 1 || voidRescue.voidDepth > 256) {
            int clamped = Math.max(1, Math.min(256, voidRescue.voidDepth));
            log.warn("[gameplay] voidRescue.voidDepth={} 越界（1..256），已修正为 {}", voidRescue.voidDepth, clamped);
            voidRescue.voidDepth = clamped;
        }
        if (voidRescue.safeMargin < 1 || voidRescue.safeMargin > 256) {
            voidRescue.safeMargin = Math.max(1, Math.min(256, voidRescue.safeMargin));
        }
        if (voidRescue.checkIntervalTicks < 1 || voidRescue.checkIntervalTicks > 100) {
            voidRescue.checkIntervalTicks = Math.max(1, Math.min(100, voidRescue.checkIntervalTicks));
        }
        if (voidRescue.cooldownTicks < 0 || voidRescue.cooldownTicks > 600) {
            voidRescue.cooldownTicks = Math.max(0, Math.min(600, voidRescue.cooldownTicks));
        }
        if (relay == null) {
            log.warn("[gameplay] 配置里的 relay 段为 null，已使用默认值");
            relay = new Relay();
        }
        if (relay.avoidRecentPerTeam < 0 || relay.avoidRecentPerTeam > 20) {
            int clamped = Math.max(0, Math.min(20, relay.avoidRecentPerTeam));
            log.warn("[gameplay] relay.avoidRecentPerTeam={} 越界（0..20），已修正为 {}",
                    relay.avoidRecentPerTeam, clamped);
            relay.avoidRecentPerTeam = clamped;
        }
        if (relay.hopMinIntervalSeconds < 0 || relay.hopMinIntervalSeconds > 3600) {
            int clamped = Math.max(0, Math.min(3600, relay.hopMinIntervalSeconds));
            log.warn("[gameplay] relay.hopMinIntervalSeconds={} 越界（0..3600），已修正为 {}",
                    relay.hopMinIntervalSeconds, clamped);
            relay.hopMinIntervalSeconds = clamped;
        }
        if (relay.hopDelayTicks < 1 || relay.hopDelayTicks > 200) {
            int clamped = Math.max(1, Math.min(200, relay.hopDelayTicks));
            log.warn("[gameplay] relay.hopDelayTicks={} 越界（1..200），已修正为 {}",
                    relay.hopDelayTicks, clamped);
            relay.hopDelayTicks = clamped;
        }
        if (relay.soloTurnSeconds < 10 || relay.soloTurnSeconds > 7200) {
            int clamped = Math.max(10, Math.min(7200, relay.soloTurnSeconds));
            log.warn("[gameplay] relay.soloTurnSeconds={} 越界（10..7200），已修正为 {}",
                    relay.soloTurnSeconds, clamped);
            relay.soloTurnSeconds = clamped;
        }
        if (recipeBook == null) {
            log.warn("[gameplay] recipeBook 段缺失，补默认值（开局解锁全部配方=开、迟到补发=开）");
            recipeBook = new RecipeBook();
        }
    }

    /**
     * 复合目标「抽几种」区间的修正：{@code min} 夹到 {@code 1..12}，{@code max} 夹到
     * {@code min..12}（{@code max < min} 时直接抬到 {@code min}）。
     *
     * @return {@code {min, max}}，恒满足 {@code 1 <= min <= max <= 12}
     */
    static int[] sanitizeKindRange(int minKinds, int maxKinds) {
        int fixedMin = Math.max(1, Math.min(12, minKinds));
        int fixedMax = Math.max(fixedMin, Math.min(12, maxKinds));
        return new int[] {fixedMin, fixedMax};
    }

    /** Pure conversion for preLaunch, before Minecraft and YAMB can be loaded. */
    public static int[] yambDistribution(int[] values) {
        if (values != null && values.length == 5) return values.clone();
        int[] v = values != null && values.length == TIER_COUNT ? values : DEFAULT_ITEM_DISTRIBUTION;
        return new int[]{v[0], v[1], v[2], v[3] + v[4] + v[5], v[6]};
    }

    // Migrate each old C total independently. Remainders go to other, kill, then structure.
    // This preserves totals in both modes, including intentional zero-C boards.
    static int[] expandLegacyDistribution(int[] values) {
        if (values == null || values.length != 5) return values;
        int c = values[3];
        int kill = c / 4 + (c % 4 >= 2 ? 1 : 0);
        int structure = c / 4 + (c % 4 >= 3 ? 1 : 0);
        return new int[]{values[0], values[1], values[2], kill, structure, c - kill - structure, values[4]};
    }

    /**
     * 卡面难度分布修正：旧版五档先拆分，七档每项夹到 0..25，总和超过 25 时从前往后削减。
     *
     * @return 修正后的数组（未变化时返回原数组）
     */
    static int[] sanitizeDistribution(int[] raw, Logger log) {
        raw = expandLegacyDistribution(raw);
        if (raw == null || raw.length != TIER_COUNT) {
            log.warn("[gameplay] bingo.itemDistribution={} 不是长度 {} 的数组，已修正为默认 {}",
                    formatDistribution(raw), TIER_COUNT, formatDistribution(DEFAULT_ITEM_DISTRIBUTION));
            return DEFAULT_ITEM_DISTRIBUTION.clone();
        }
        int[] fixed = raw.clone();
        boolean changed = false;
        int remaining = 25;
        for (int i = 0; i < TIER_COUNT; i++) {
            int clamped = Math.max(0, Math.min(25, fixed[i]));
            if (clamped > remaining) {
                clamped = remaining;
            }
            remaining -= clamped;
            if (clamped != fixed[i]) {
                changed = true;
                fixed[i] = clamped;
            }
        }
        if (remaining > 0) {
            log.warn("[gameplay] bingo.itemDistribution={} 不足 25 格，恢复默认配额", formatDistribution(raw));
            return DEFAULT_ITEM_DISTRIBUTION.clone();
        }
        if (changed) {
            log.warn("[gameplay] bingo.itemDistribution={} 越界（每项 0..25、总和 ≤25），已修正为 {}",
                    formatDistribution(raw), formatDistribution(fixed));
            return fixed;
        }
        return raw;
    }

    /** {@code [0, 0, 0, 0, 25]} 形式的分布字符串；null 显示 {@code <null>}。 */
    /**
     * 卡面目标是否合法：{@code full_card} / {@code lines:1..11} / {@code items:1..25}。
     *
     * <p>上限取自 Bingo 的 {@code BingoGoal.MAX_LINES = 11} / {@code MAX_ITEMS = 25}。
     */
    public static boolean isValidCardGoal(String goal) {
        if (goal == null) {
            return false;
        }
        String text = goal.trim().toLowerCase(java.util.Locale.ROOT);
        if ("full_card".equals(text)) {
            return true;
        }
        int colon = text.indexOf(':');
        if (colon <= 0) {
            return false;
        }
        String type = text.substring(0, colon).trim();
        int count;
        try {
            count = Integer.parseInt(text.substring(colon + 1).trim());
        } catch (NumberFormatException e) {
            return false;
        }
        if ("lines".equals(type)) {
            return count >= 1 && count <= 11;
        }
        if ("items".equals(type)) {
            return count >= 1 && count <= 25;
        }
        return false;
    }

    /** 规范化卡面目标：小写去空格；非法返回 {@link #DEFAULT_CARD_GOAL}。 */
    public static String normalizeCardGoal(String goal) {
        return isValidCardGoal(goal) ? goal.trim().toLowerCase(java.util.Locale.ROOT) : DEFAULT_CARD_GOAL;
    }

    /** 卡面目标对应的 JSON 片段（写进 Bingo 的 {@code game-options.json}）。 */
    public static String cardGoalJson(String goal) {
        String normalized = normalizeCardGoal(goal);
        if ("full_card".equals(normalized)) {
            return "{\"type\": \"items\", \"items\": 25}";
        }
        int colon = normalized.indexOf(':');
        String type = normalized.substring(0, colon);
        String count = normalized.substring(colon + 1);
        return "{\"type\": \"" + type + "\", \"" + type + "\": " + count + "}";
    }

    public static String formatDistribution(int[] distribution) {
        if (distribution == null) {
            return "<null>";
        }
        return Arrays.toString(distribution);
    }

    /** 原子写：先写临时文件再替换，避免服务器被强杀时留下半个 JSON。 */
    public boolean save(Path path, Logger log) {
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(this) + System.lineSeparator(), StandardCharsets.UTF_8);
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            log.error("[gameplay] 写入配置失败: {}", e.toString());
            return false;
        }
    }

    /** 供日志/命令反馈的一行摘要（中文）。 */
    public String describe() {
        return (bingo == null ? "bingo=<null>" : bingo.describe())
                + ", " + (relay == null ? "relay=<null>" : relay.describe())
                + "\n  voidRescue=" + (voidRescue == null ? "<null>" : voidRescue.describe())
                + "\n  deathProtection="
                + (deathProtection == null ? "<null>" : deathProtection.describe())
                + "\n  speedrun=" + speedrun + ", " + speedrunOptions
                + "\n  recipeBook=" + (recipeBook == null ? "<null>" : recipeBook.describe())
                + "\n  mainmod=" + (mainmod == null ? "<null>" : mainmod.describe());
    }
}
