package net.jhjack.gameplay.bingo;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 卡面随机化的<b>唯一一趟遍历</b>（0.5.0 起是「物品数量」，0.6.0 起同一趟里也做「复合目标种类集合」）。
 *
 * <h2>0.5.0：{@code item} 格子的数量随机</h2>
 *
 * <p>卡面 5×5 里凡是「收集某物品」的格子，数量都要随机（默认 1~64，实际以
 * {@code min(64, 物品堆叠上限)} 收口）。Bingo 2.15.1 的 {@code item} 目标数量来自
 * JSON 的 {@code count}（{@code NumberProvider}），静态数据包只能给每个物品写死一个
 * 范围，而且<b>不会</b>按堆叠上限收口（{@code ItemObjectiveManager} 只在显示时
 * {@code coerceIn(1, maxStack)}，判定用原始值）——给镐子写 64 会真的要求 64 把镐子。
 *
 * <h2>0.6.0：{@code all_of} / {@code one_of} / {@code some_of} 的种类集合随机</h2>
 *
 * <p>复合目标（Bingo 里统一是 {@code BingoObjective$SomeOfEntry}）的成员集合是 JSON 里写死的，
 * 例如「任意 2~6 种羊毛」永远是那 16 种羊毛、「集齐 4 件铁护甲」永远是那 4 件。本类在
 * <b>同一趟</b>顶层条目遍历里，把这类目标的成员集合交给
 * {@link CompositeGoalRandomizer}：按卡种子抽 K 个成员 → {@code copy(...)} 重建对象 →
 * 替换进 {@code card.getObjectives()}。
 *
 * <h2>为什么挂在 {@code BingoObjectiveManager#init(BingoCard)} 的 HEAD</h2>
 *
 * <p>见 {@code mixin/bingo/BingoObjectiveManagerMixin}：
 *
 * <ul>
 *   <li>{@code init} 是「卡交给队伍/开始计分」时唯一会重算 display 的地方，而且它内部
 *       {@code initInternal(card)} 连续跑 3 遍（{@code SomeOfEntry} 的显示要读成员的 display，
 *       需要迭代收敛）→ 在 HEAD 改完，显示与判定用的就是新对象/新数量；</li>
 *   <li>它只处理<b>顶层条目</b>（{@code card.getEntries()} 的 25 格），
 *       不会像挂 {@code find} 那样把 {@code all_of} 的子项数量也改掉
 *       （「集齐 4 件护甲」不能变成「12 个头盔」）；</li>
 *   <li>卡面的 {@code objectives} map 里<b>只换对象、不删条目</b>：没被抽中的成员仍然留在 map 里，
 *       所以 {@code initInternal} 不会报 {@code "Objective data for '...' is missing"}。</li>
 * </ul>
 *
 * <h2>幂等</h2>
 *
 * <p>{@code init} 会被反复调用（{@code GameService.start}、{@code ScoredItemCheck.onCardAssigned}、
 * {@code CardService.shuffleCard}…，内部才有 {@code if (!card.isInitialized())} 守卫），而 HEAD
 * 在守卫<b>之前</b>。物品数量在 0.9.26 起是 {@link #stableCount} 的<b>单格确定性函数</b>
 * （只由卡种子/目标 id/条目序号/堆叠上限决定，不依赖遍历顺序与其它目标集合），任意多趟重入
 * 都写回同一个数，天然幂等；「抽子集」不幂等（从已经缩小的集合里再抽会越抽越少），
 * 所以复合目标这一路加了两道闸：
 *
 * <ol>
 *   <li>{@code card.isInitialized()} 为 true → 卡已经显示过，跳过；</li>
 *   <li>进程内按<b>对象身份</b>记住处理过的卡（{@code WeakReference}，最多 64 张）→
 *       即使将来 Bingo 重置了 {@code isInitialized} 也不会重复抽。</li>
 * </ol>
 *
 * <h2>确定性 / 降级</h2>
 *
 * <p>随机数由卡种子（{@code BingoCard#getSeed()}）派生，两条随机序列用不同盐值，互不干扰；
 * 同一张卡每次重算都得到同一结果，relay 每轮换卡种子 → 每轮不同。
 *
 * <p>Bingo 未安装 / mixin 未应用时本类根本不会被调用；配置关闭时直接返回；任何反射失败只
 * WARN 一次并退回「不改动」，绝不崩服。
 *
 * <h2>0.9.26：物品数量改成「单格确定性」，修「卡面显示 n、实际要 2~4 倍」</h2>
 *
 * <p><b>根因（远程 2026-11-23 第二轮，证据见 {@code docs/0.9.26-bingo-count-mismatch.md}）</b>：
 * {@code BingoObjectiveManager#init(card)} 会被 Bingo 每 tick 调用多次（{@code ScoredItemCheck}
 * 的 every-tick lambda：先按队伍逐张卡 init、再遍历 {@code state.getCards()} init），而
 * {@code card.isInitialized()} 要到<b>第一次 {@code init}</b> 末尾才置 true。我们的 mixin 挂在
 * {@code init} 的 HEAD，因此同一张卡在「显示已经生成」之后还会再跑<b>第二趟</b>
 * {@link #apply}：</p>
 *
 * <ul>
 *   <li>第一趟：按 JSON 的 {@code count}（默认 1）随机化 → Bingo 的 {@code initInternal}
 *       立刻用这些值生成 25 格显示文本/图标数量（卡面显示 X）；</li>
 *   <li>第二趟：因为 {@code isInitialized()} 已为 true，Bingo <b>不再</b>重跑 {@code initInternal}
 *       （显示文本不会刷新），但本类又随机化了一遍——若两趟结果不同，<b>判定阈值</b>就变成
 *       第二趟的值，而卡面仍显示第一趟的值。</li>
 * </ul>
 *
 * <p>两趟为什么会不同？旧实现用<b>一条共享的 {@code java.util.Random} 顺序</b>给顶层 item 格子
 * 出数量，并且在遍历时跳过「其它目标依赖的对象 id」（{@code childIds}）。第一趟的 {@code childIds}
 * 是复合目标 JSON 里的<b>占位成员</b>；第一趟还会把随机复合目标（{@code rand_*}）的成员集合换成
 * 从 1304 池里抽的新成员并塞回 {@code card.getObjectives()}。第二趟的 {@code childIds} 因此变大了：
 * 只要新抽到的成员 id 恰好和某张卡上某个顶层 item 格子同名（例如远程那局的
 * {@code minecraft:cherry_slab} 既是顶层 D 档格子、又成了 {@code rand_some_8_16} 的成员），
 * 第二趟就会多跳过一个格子 → 整条 RNG 序列错位 → 后面所有格子的数量全部换了值。
 * 远程数据复算：第二趟 14/14 个 item 格的 {@code itemCount} 与「Bingo 持久化状态」完全吻合，
 * 卡面（第一趟）却出现 {@code lantern ×1 → 实际 2}、{@code brown_egg ×4 → 14}、
 * {@code pitcher_pod ×16 → 58}、{@code resin_clump ×13 → 60}、{@code chiseled_tuff ×2 → 57} 等偏差。</p>
 *
 * <p><b>修复</b>：数量不再取自共享顺序 RNG，而是 {@link #stableCount} 的<b>单格确定性函数</b>：
 * {@code count = f(卡种子, 目标 id, 顶层条目序号, 堆叠上限)}。它不依赖「之前哪些格子被跳过」、
 * 不依赖 {@code objectives} map 的成员变化、不依赖遍历先后——所以 {@code init} 跑多少趟、
 * 复合目标成员怎么变，同一格永远是同一个值：<b>第一趟生成的显示文本 == 之后任何一趟写回的判定阈值</b>。
 * 同时保留一道自愈兜底：万一未来 Bingo 结构变化又出现「已初始化卡面被改写数量」，
 * 就 WARN 一次并用反射把 {@code BingoCard#isInitialized} 置回 false，让 Bingo 自己重建显示。</p>
 */
public final class ItemCountRandomizer {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 物品数量单格哈希的域盐值（与复合目标、其它随机序列隔离）。 */
    private static final long SALT = 0x4954454D_434E5431L; // "ITEMCNT1"

    /** 单格哈希再混入的第二个盐值（避免不同 (id,序号) 组合的键过于规则的碰撞）。 */
    private static final long CELL_SALT = 0x4345_4C4C_5F4B_4559L; // "CELL_KEY"

    /** 复合目标抽子集用的独立盐值（两条序列互不影响）。 */
    private static final long COMPOSITE_SALT = 0x434D5047_4F414C31L; // "CMPGOAL1"

    /** 单格哈希里用来打散「目标 id 字符串哈希」的乘数（SplitMix64 常用常数）。 */
    private static final long ID_MULTIPLIER = 0xC2B2AE3D_27D4EB4FL;

    /** 单格哈希里用来打散「条目序号」的乘数（黄金比例奇数）。 */
    private static final long INDEX_MULTIPLIER = 0x9E3779B9_7F4A7C15L;

    /** 0.9.26 自愈：检测到「已初始化卡面又被改写数量」并成功触发重初始化的次数。 */
    private static volatile int displayRebuilds;

    /** 0.9.26 自愈：最后一次触发原因（给状态自检用）。 */
    private static volatile String lastDivergence;

    /** 处理过的卡（按对象身份，弱引用；只用于「复合目标只抽一次」）。 */
    private static final Deque<WeakReference<Object>> PROCESSED = new ArrayDeque<>();

    /** 记忆上限：正常一局只有 1~2 张卡，64 足够，且能自动淘汰已回收的卡。 */
    private static final int PROCESSED_LIMIT = 64;

    /** 只 WARN 一次的反射失败标记。 */
    private static boolean warned;

    /** 最近一次失败摘要（给 /gameplay bingo status 自检用）。 */
    private static volatile String lastFailure;

    /** 运行期资源：卡面数量强制为 1 的物品（由 gen_item_pool.py 写出）。 */
    private static final String SINGLETON_RESOURCE = "infinity/singleton_items.json";

    /** 懒加载的「强制 count=1」物品集合；{@code null} = 还没加载。 */
    private static volatile java.util.Set<String> singletonItems;

    /**
     * 已完成随机化的卡实例（身份比较 + 弱引用，0.9.16）。
     *
     * <p>Bingo 在 {@code ScoredItemCheck} 的每 tick 回调里会反复调用
     * {@code BingoObjectiveManager#init(card)}，我们的 mixin 注入在它的 HEAD，所以
     * {@link #randomize(Object)} 每 tick 都会被调用一次。如果没有这个「整卡已完成」缓存，
     * 每次都要反射 {@code getEntries/getObjectives/getSeed}、遍历全部目标收集子目标 id
     * （Kotlin {@code SetsKt.plus} + {@code HashSet.addAll}），线上 JFR 里这部分占
     * {@code Server thread} 采样的约 60%。
     */
    private static final java.util.Deque<java.lang.ref.WeakReference<Object>> DONE =
            new java.util.ArrayDeque<>();

    /** {@link #DONE} 的容量上限（只记住最近这么多张卡）。 */
    private static final int DONE_LIMIT = 64;

    private ItemCountRandomizer() {}

    /**
     * 随机化一张卡的顶层条目：{@code item} 格子的数量 + 复合目标的成员集合。
     *
     * @param card Bingo 的 {@code BingoCard} 实例（由 mixin 传入，签名见调用方）
     * @return 实际改动的格子数；Bingo 内部结构变化/配置关闭时为 0
     */
    public static int randomize(Object card) {
        if (card == null) {
            return 0;
        }
        // 0.9.16 热路径：这张卡已经完成随机化就不再往下走（Bingo 每 tick 都会调一次 init）。
        if (done(card)) {
            return 0;
        }
        GameplayConfig config = GameplayManager.get().config();
        if (config == null || config.bingo == null) {
            return 0;
        }
        GameplayConfig.Bingo bingo = config.bingo;
        boolean randomizeItems = bingo.randomizeItemCount;
        boolean randomizeComposite = bingo.randomizeCompositeGoals;
        if (!randomizeItems && !randomizeComposite) {
            return 0;
        }
        try {
            boolean wasInitialized = isInitialized(card);
            int changed = apply(card, bingo, randomizeItems, randomizeComposite);
            // 0.9.26 自愈兜底：正常情况（单格确定性）下第二趟不可能再改数量；如果仍然检测到
            // 「显示已经生成（isInitialized=true）之后数量又被改写」，说明 Bingo 内部结构变化
            // 打破了单格确定性假设。此时 Bingo 不会再跑 initInternal，卡面会停在旧的数量上，
            // 所以把 isInitialized 置回 false，让 Bingo 自己的 init 重建一次显示（显示/判定重新对齐）。
            if (wasInitialized && changed > 0) {
                boolean rebuilt = requestDisplayRebuild(card, changed);
                lastDivergence = "changed=" + changed + " rebuilt=" + rebuilt;
                if (rebuilt) {
                    displayRebuilds++;
                }
                markDone(card);
                return changed;
            }
            // Bingo 自己已经初始化完这张卡（initInternal 跑过）之后，本卡不会再出现新的待随机成员，
            // 因此可以安全地记成「已完成」，后续每 tick 的重复调用直接短路。
            if (isInitialized(card)) {
                markDone(card);
            }
            return changed;
        } catch (Throwable t) {
            // 带堆栈，便于定位 Bingo 内部结构变化（只打一次）。
            LOG.warn("[gameplay] 随机化卡面失败（本局保持 Bingo 默认卡面）", t);
            lastFailure = t.getClass().getSimpleName() + ": " + t.getMessage();
            return 0;
        }
    }

    /**
     * 0.9.26 自愈：把 {@code BingoCard#isInitialized} 置回 {@code false}，让 Bingo 在本次
     * {@code init} 里重新执行 {@code initInternal}（重建 25 格显示文本/图标数量），
     * 使卡面数量与判定阈值重新一致。
     *
     * <p>只在「已初始化卡面被再次改写数量」时调用；成功返回 {@code true}。反射失败只 WARN
     * 一次并返回 {@code false}（保持原行为，不崩服）。
     */
    static boolean requestDisplayRebuild(Object card, int changed) {
        try {
            card.getClass().getMethod("setInitialized", boolean.class).invoke(card, false);
            warnOnce("检测到已初始化卡面被再次改写数量（" + changed + " 格），已重置初始化标志让 Bingo 重建显示",
                    null);
            return true;
        } catch (Throwable t) {
            warnOnce("检测到已初始化卡面被再次改写数量，但反射重置 BingoCard#isInitialized 失败"
                    + "（卡面可能仍显示旧数量）", t);
            return false;
        }
    }

    /** 0.9.26 自愈是否真的发生过（调试自检用）。 */
    static int displayRebuildCount() {
        return displayRebuilds;
    }

    /** 最后一次「已初始化卡面被改写」的摘要（调试自检用）；没发生过返回 {@code null}。 */
    static String lastDivergence() {
        return lastDivergence;
    }

    private static int apply(Object card, GameplayConfig.Bingo bingo,
            boolean randomizeItems, boolean randomizeComposite) throws Exception {
        Class<?> cardClass = card.getClass();
        List<?> entries = (List<?>) cardClass.getMethod("getEntries").invoke(card);
        Map<?, ?> objectives = (Map<?, ?>) cardClass.getMethod("getObjectives").invoke(card);
        if (entries == null || objectives == null || entries.isEmpty()) {
            return 0;
        }
        long seed = ((Number) cardClass.getMethod("getSeed").invoke(card)).longValue();

        // 复合目标只随机化一次（见类注释的「幂等」）。
        boolean compositePass = randomizeComposite && !isInitialized(card) && !alreadyProcessed(card);

        int low = Math.max(1, bingo.itemCountMin);
        int high = Math.max(low, Math.min(64, bingo.itemCountMax));
        int minKinds = Math.max(1, bingo.compositeGoalMinKinds);
        int maxKinds = Math.max(minKinds, Math.min(12, bingo.compositeGoalMaxKinds));

        // 注意：直接用 seed^salt 作种子时，**相邻卡种子**（只差低位）经过 Java Random 的
        // LCG 初始化后高 31 位相同 → nextInt(4) 恒为同一值（实测 /bingo card seed 7001..7040
        // 的 K 全是 4）。先用 SplitMix64 打散种子，保证相邻种子也能抽出不同的 K/成员。
        long mixedSeed = mixSeed(seed);
        Random compositeRandom = new Random(mixedSeed ^ COMPOSITE_SALT);
        List<String> replacedIds = new ArrayList<>();
        List<Object> replacements = new ArrayList<>();
        int changedItems = 0;
        int changedSingletons = 0;

        // ---- 阶段 1（0.9.26 审查 P1 修复）：先做复合目标 rewrite / 成员安装 ----------------
        // 复合目标（rand_*）会抽新成员，而成员与「顶层 item 格」可能共用同一个
        // BingoObjective.ItemEntry 对象（同 id）。必须先完成成员安装，再基于最终 objectives
        // map 计算 childIds，之后阶段 2 对「与成员同 id 的顶层 item 格」保持 count=1：
        // 否则该共享对象被阶段 2 写成 1..64，复合目标（其成员数量不在卡面显示）也会要求同样多，
        // 造成「显示≠实际」的同类问题（重构前的 childIds 跳过集合正是为此，但它随成员变化而漂移，
        // 导致两趟随机化序列错位 → 0.9.25 的原始 bug。现在 childIds 在成员安装之后只算一次，
        // 任意多趟 init 都稳定）。
        int entryIndex = -1;
        for (Object entry : entries) {
            entryIndex++;
            String objectiveId = (String) entry.getClass().getMethod("getObjectiveId").invoke(entry);
            if (objectiveId == null) {
                continue;
            }
            Object objective = objectives.get(objectiveId);
            if (objective == null || !compositePass) {
                continue;
            }
            if (!CompositeGoalRandomizer.isSomeOfEntry(objective.getClass())) {
                continue;
            }
            CompositeGoalRandomizer.Replacement replacement = CompositeGoalRandomizer.rewrite(
                    objectiveId, objective, compositeRandom,
                    bingo.randomGoalEscapeProbability, minKinds, maxKinds, bingo.allOfMinKinds, bingo.allOfMaxKinds);
            if (replacement != null) {
                CompositeGoalRandomizer.installMemberObjectives(card, objectives,
                        replacement.memberItemIds());
                replacedIds.add(objectiveId);
                replacements.add(replacement.objective());
            }
        }

        int changedComposite = 0;
        if (!replacements.isEmpty()) {
            changedComposite = replaceObjectives(card, objectives, replacedIds, replacements);
        }

        // 成员安装 + rewrites 之后计算 childIds（对所有依赖目标 id 都会包含，包括 JSON 固定复合目标）。
        java.util.Set<String> childIds = collectChildIds(objectives);

        // ---- 阶段 2：顶层 item 格子 → 随机数量（单格确定性，见 stableCount） ----
        entryIndex = -1;
        for (Object entry : entries) {
            entryIndex++;
            String objectiveId = (String) entry.getClass().getMethod("getObjectiveId").invoke(entry);
            if (objectiveId == null) {
                continue;
            }
            Object objective = objectives.get(objectiveId);
            if (objective == null) {
                continue;
            }
            boolean isComposite = CompositeGoalRandomizer.isSomeOfEntry(objective.getClass());
            if (isComposite) {
                // 复合目标本身的数量不在卡面显示，交给阶段 1；这里不再改动（避免把子项当顶层格）。
                continue;
            }
            if (!randomizeItems || !isItemEntry(objective.getClass())) {
                continue;
            }
            // 只随机「纯物品格子」（JSON 里没写 count，默认 Constant(1)）。
            // infinity_extra_goals 里显式写了范围的目标（many_diamond_1_4 等）保留自己的范围。
            if (!hasDefaultCount(objective)) {
                continue;
            }
            String itemId = (String) objective.getClass().getMethod("getItemId").invoke(objective);
            int before = itemCountOf(objective);
            // 该 id 也被某个复合目标当成员（与顶层格共享同一 ItemEntry 对象）→ 强制 1，
            // 保证复合成员的判定数量与卡面显示一致（成员数量不在卡面逐项显示）。
            if (childIds.contains(objectiveId)) {
                if (before != 1) {
                    objective.getClass().getMethod("setItemCount", int.class).invoke(objective, 1);
                    changedSingletons++;
                }
                continue;
            }
            // 0.9.5：审计列出的「稀缺物品」强制 count=1，不做 1~64 随机。
            if (singletonItems().contains(itemId)) {
                if (before != 1) {
                    objective.getClass().getMethod("setItemCount", int.class).invoke(objective, 1);
                    changedSingletons++;
                }
                continue;
            }
            // M41（2026-11-25 评级表）：该物品「获得 1 组」评级为 hard/impossible 时，
            // 卡面数量上限强制 1（D 档原本随机 1..min(64,堆叠上限)，对这类物品 64 个实际上
            // 5 分钟内不可完成）。评级缺失按 easy/easy，不影响旧行为。
            int countCap = tierCountCap(itemId);
            if (countCap == 1) {
                if (before != 1) {
                    objective.getClass().getMethod("setItemCount", int.class).invoke(objective, 1);
                    changedSingletons++;
                }
                continue;
            }
            int maxStack = maxStack(itemId);
            // 0.9.26 关键：数量只由 (卡种子, 目标 id, 顶层条目序号, 堆叠上限) 决定，不依赖
            // 共享顺序 RNG / childIds 跳过集合 / objectives map 的成员变化 → 同一次 init 的
            // 任意多趟重入都得到同一个数，显示（第一趟）与判定（后续趟）永远一致。
            int count = stableCount(mixedSeed, objectiveId, entryIndex, low, high, maxStack);
            objective.getClass().getMethod("setItemCount", int.class).invoke(objective, count);
            if (before != count) {
                changedItems++;
            }
        }

        if (compositePass) {
            markProcessed(card);
        }
        return changedItems + changedComposite + changedSingletons;
    }

    /** {@code BingoObjective.ItemEntry#getItemCount()}；读不到返回 -1。 */
    private static int itemCountOf(Object objective) {
        try {
            Object value = objective.getClass().getMethod("getItemCount").invoke(objective);
            return value instanceof Number number ? number.intValue() : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** {@code BingoObjective#getDependsOnObjectives()} 的反射缓存；找不到返回 null。 */
    private static volatile java.lang.reflect.Method dependsOnMethod;
    /** 是否已经查过 {@link #dependsOnMethod}（避免每 tick 都 Class.forName）。 */
    private static volatile boolean dependsOnResolved;

    /**
     * 收集「其它目标依赖的对象 id」（{@code BingoObjective#getDependsOnObjectives()}）。
     *
     * <p>0.9.26 审查 P1 修复用：先完成复合目标成员安装，再在最终 {@code objectives} map 上算一次；
     * 成员与顶层 item 格可能共享同一 {@code ItemEntry} 对象，这些 id 的顶层 item 格必须保持
     * count=1（成员数量不在卡面逐项显示，写大数会导致「显示≠实际」）。
     */
    private static java.util.Set<String> collectChildIds(Map<?, ?> objectives) {
        java.util.Set<String> childIds = new java.util.LinkedHashSet<>();
        java.lang.reflect.Method dependsOn = dependsOnMethod();
        if (dependsOn == null) {
            return childIds;
        }
        for (Object objective : objectives.values()) {
            if (objective == null) {
                continue;
            }
            try {
                Object value = dependsOn.invoke(objective);
                if (value instanceof java.util.Set<?> set) {
                    for (Object id : set) {
                        if (id instanceof String text) {
                            childIds.add(text);
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 个别子类反射失败不影响其它目标
            }
        }
        return childIds;
    }

    /** {@code BingoObjective#getDependsOnObjectives()}（基类方法，对所有子类对象适用）。 */
    private static java.lang.reflect.Method dependsOnMethod() {
        if (dependsOnResolved) {
            return dependsOnMethod;
        }
        try {
            Class<?> base = Class.forName("me.jfenn.bingo.common.card.objective.BingoObjective");
            dependsOnMethod = base.getMethod("getDependsOnObjectives");
        } catch (Throwable t) {
            dependsOnMethod = null;
            LOG.debug("[gameplay] 找不到 BingoObjective#getDependsOnObjectives: {}", t.toString());
        }
        dependsOnResolved = true;
        return dependsOnMethod;
    }

    /**
     * 把重建后的复合目标写回 {@code card.getObjectives()}。
     *
     * <p>实测 Bingo 2.15.1 的这张 map 是 {@code ToMapKt.toMap(...)} 产出的 {@code LinkedHashMap}
     * （{@code CardService.generate} 字节码 1057 → {@code ToMapKt.kt}），可以直接 {@code put}。
     * 仍然先探测一次可变性：万一将来换成不可变 Map，就反射替换 {@code BingoCard.objectives}
     * 字段（非 static final 实例字段，{@code setAccessible(true)} 后可写）；两条路都不行就 WARN
     * 一次并放弃（本格保持 JSON 静态集合）。
     */
    private static int replaceObjectives(Object card, Map<?, ?> objectives,
            List<String> ids, List<Object> values) {
        @SuppressWarnings("unchecked")
        Map<Object, Object> map = (Map<Object, Object>) objectives;
        if (isMutableMap(map)) {
            for (int i = 0; i < ids.size(); i++) {
                map.put(ids.get(i), values.get(i));
            }
            return ids.size();
        }
        try {
            Map<Object, Object> copy = new LinkedHashMap<>(map);
            for (int i = 0; i < ids.size(); i++) {
                copy.put(ids.get(i), values.get(i));
            }
            Field field = card.getClass().getDeclaredField("objectives");
            field.setAccessible(true);
            field.set(card, copy);
            return ids.size();
        } catch (Throwable t) {
            warnOnce("card.getObjectives() 不可变且无法替换字段，复合目标保持 JSON 静态集合", t);
            return 0;
        }
    }

    /**
     * 探测 Map 是否可写：用「已有 key → 同值」写一次，语义上是 no-op。
     *
     * <p>不可变 Map（{@code Collections.unmodifiableMap} / {@code Map.of} / Kotlin
     * {@code mapOf} 的单元素 {@code singletonMap}）在这里会抛 {@code UnsupportedOperationException}，
     * 且不会产生任何副作用。
     */
    private static boolean isMutableMap(Map<Object, Object> map) {
        if (map == null || map.isEmpty()) {
            return false;
        }
        try {
            Map.Entry<Object, Object> first = map.entrySet().iterator().next();
            map.put(first.getKey(), first.getValue());
            return true;
        } catch (UnsupportedOperationException | ClassCastException | NullPointerException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code BingoCard#isInitialized()}：读不到就当「未初始化」（还有身份记忆兜底）。 */
    private static boolean isInitialized(Object card) {
        try {
            Object value = card.getClass().getMethod("isInitialized").invoke(card);
            return value instanceof Boolean initialized && initialized;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 这张卡是否已经做过复合目标随机化（按对象身份比较，弱引用，不阻止 GC）。 */
    /** 测试用：当前「已完成」缓存里的条目数。 */
    static int doneCacheSize() {
        synchronized (DONE) {
            DONE.removeIf(ref -> ref.get() == null);
            return DONE.size();
        }
    }

    /** 测试用：清空「已完成」缓存（每个 JVM 里也只在测试里用）。 */
    static void resetDoneCacheForTests() {
        synchronized (DONE) {
            DONE.clear();
        }
    }

    /** 这张卡是否已经完成整套随机化（弱引用身份比较，不用 equals）。 */
    private static boolean done(Object card) {
        synchronized (DONE) {
            DONE.removeIf(ref -> ref.get() == null);
            for (java.lang.ref.WeakReference<Object> ref : DONE) {
                if (ref.get() == card) {
                    return true;
                }
            }
            return false;
        }
    }

    /** 记下「这张卡已随机化完成」；超出 {@link #DONE_LIMIT} 时丢最早的。 */
    private static void markDone(Object card) {
        synchronized (DONE) {
            DONE.addLast(new java.lang.ref.WeakReference<>(card));
            while (DONE.size() > DONE_LIMIT) {
                DONE.removeFirst();
            }
        }
    }

    private static boolean alreadyProcessed(Object card) {
        synchronized (PROCESSED) {
            PROCESSED.removeIf(ref -> ref.get() == null);
            for (WeakReference<Object> ref : PROCESSED) {
                if (ref.get() == card) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void markProcessed(Object card) {
        synchronized (PROCESSED) {
            PROCESSED.addLast(new WeakReference<>(card));
            while (PROCESSED.size() > PROCESSED_LIMIT) {
                PROCESSED.removeFirst();
            }
        }
    }

    /**
     * 该 item 目标的 JSON {@code count} 是否是默认的 {@code Constant(1)}。
     *
     * <p>是 → 说明这一格只是「收集某个物品」，数量交给本类随机；
     * 否 → 目标自己写了 {@code random}/{@code options} 范围（{@code infinity_extra_goals} 的
     * {@code many_*} 系列），保留它自己的范围，避免把「4~16 个沙砾」改成「1~64 个」。
     */
    private static boolean hasDefaultCount(Object objective) throws Exception {
        Object data = objective.getClass().getMethod("getData").invoke(objective);
        if (data == null) {
            return true;
        }
        Object provider = data.getClass().getMethod("getCount").invoke(data);
        if (provider == null) {
            return true;
        }
        String type = provider.getClass().getName();
        if (!type.endsWith("NumberProvider$Constant")) {
            return false;
        }
        Object value = provider.getClass().getMethod("getValue").invoke(provider);
        return value instanceof Number number && number.intValue() == 1;
    }

    /** 是否是 Bingo 的 {@code BingoObjective.ItemEntry}（按类名判断，避免编译期依赖内部类）。 */
    private static boolean isItemEntry(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if ("me.jfenn.bingo.common.card.objective.BingoObjective$ItemEntry".equals(current.getName())) {
                return true;
            }
        }
        return false;
    }

    /** 读取 `infinity/singleton_items.json`（缓存）；资源缺失/解析失败返回空集（只 WARN 一次）。 */
    private static java.util.Set<String> singletonItems() {
        java.util.Set<String> cached = singletonItems;
        if (cached != null) {
            return cached;
        }
        java.util.Set<String> loaded = new java.util.LinkedHashSet<>();
        try (java.io.InputStream stream = ItemCountRandomizer.class.getClassLoader()
                .getResourceAsStream(SINGLETON_RESOURCE)) {
            if (stream != null) {
                com.google.gson.JsonObject root = com.google.gson.JsonParser
                        .parseReader(new java.io.InputStreamReader(stream,
                                java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
                for (com.google.gson.JsonElement element : root.getAsJsonArray("items")) {
                    loaded.add(element.getAsString());
                }
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 读取 {} 失败（不做强制 count=1）: {}", SINGLETON_RESOURCE, t.toString());
        }
        singletonItems = loaded;
        return loaded;
    }

    /** 物品的堆叠上限（找不到物品时按 64）。 */
    static int maxStack(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return 64;
        }
        try {
            Identifier identifier = Identifier.tryParse(itemId);
            if (identifier == null) {
                return 64;
            }
            Item item = BuiltInRegistries.ITEM.getOptional(identifier).orElse(null);
            if (item == null) {
                return 64;
            }
            return Math.max(1, new ItemStack(item).getMaxStackSize());
        } catch (Throwable t) {
            return 64;
        }
    }

    /**
     * M41 评级表 → 单物品目标的卡面数量上限（纯函数，可单测）。
     *
     * <p>「获得 1 组」评级 hard(3)/impossible(4)，或「获得 1 个」评级 impossible(4) 的物品，
     * 一张卡最多只要 1 个；其余物品返回 0（= 保持原有 1..min(64, 堆叠上限) 随机）。
     */
    static int tierCountCap(String itemId) {
        ItemDifficulty difficulty = ItemDifficulty.get();
        if (difficulty == null) {
            return 0;
        }
        return difficultyCountCap(difficulty.one(itemId), difficulty.stack(itemId));
    }

    /** 纯函数：由「1 个」「1 组」评级得到数量上限；0 = 不限制。 */
    static int difficultyCountCap(int oneTier, int stackTier) {
        return (stackTier >= ItemDifficulty.HARD || oneTier >= ItemDifficulty.IMPOSSIBLE) ? 1 : 0;
    }

    private static void warnOnce(String message, Throwable t) {
        if (warned) {
            return;
        }
        warned = true;
        if (t == null) {
            LOG.warn("[gameplay] {}", message);
        } else {
            LOG.warn("[gameplay] {}: {}", message, t.toString());
        }
    }

    /**
     * SplitMix64 种子打散（纯函数，可单测）：Java {@code Random} 对相邻种子的第一个
     * {@code nextInt(小上界)} 会给出同一个值，卡种子又是逐局 +1/-1 递增的，必须先打散。
     */
    static long mixSeed(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 测试用：复位「只警告一次」与「已处理的卡」。 */
    static void resetWarning() {
        warned = false;
        synchronized (PROCESSED) {
            PROCESSED.clear();
        }
    }

    /** 测试用：复位 0.9.26 自愈计数（每个 JVM 里也只在测试里用）。 */
    static void resetDivergenceStatsForTests() {
        displayRebuilds = 0;
        lastDivergence = null;
    }

    /**
     * 单格数量的<b>确定性函数</b>（0.9.26，可单测）：只取决于
     * {@code (卡种子, 目标 id, 顶层条目序号, low, high, 堆叠上限)}。
     *
     * <p>为什么不能再用「一条共享的 {@code Random} 顺序」：Bingo 的
     * {@code BingoObjectiveManager#init(card)} 会对同一张卡跑多趟（显示生成在前、后续每 tick
     * 还会再调），而 {@code initInternal} 只在第一趟生成显示。共享顺序 RNG 只要跳过集合/成员
     * 集合在两趟之间变了（例如随机复合目标第一趟换了成员、新成员 id 与某个顶层 item 格子同名），
     * 第二趟的序列就整体错位 → 判定阈值与卡面显示不一致。单格确定性函数完全不看遍历上下文，
     * 所以任意多趟都返回同一个数。
     *
     * <p>实现：SplitMix64 把 {@code (卡种子派生值, 目标 id 哈希, 条目序号)} 混成一个 64 位
     * 哈希，再对 {@code [floor, cap]} 的跨度取无符号余数。跨度 ≤ 64，取模偏差可以忽略。
     *
     * @param mixedCardSeed {@link #mixSeed(long)} 打散后的卡种子
     * @param objectiveId   顶层条目的 objective id（可为 {@code null}）
     * @param entryIndex    该条目在 {@code BingoCard#getEntries()} 里的下标（0..24）
     * @param low           数量下限（配置 {@code itemCountMin}）
     * @param high          数量上限（配置 {@code itemCountMax}，已夹到 ≤64）
     * @param maxStack      物品堆叠上限（≤0 时按 1 处理）
     * @return {@code [max(1,low), cap]} 内的整数；{@code cap = min(low..high 的上界, 64, maxStack)}
     */
    public static int stableCount(long mixedCardSeed, String objectiveId, int entryIndex,
            int low, int high, int maxStack) {
        int floor = Math.max(1, low);
        int cap = Math.max(1, Math.min(Math.min(64, high), Math.max(1, maxStack)));
        if (floor >= cap) {
            return cap;
        }
        int span = cap - floor + 1;
        long cellKey = cellKey(objectiveId, entryIndex);
        long hash = mixSeed(mixedCardSeed ^ SALT ^ cellKey);
        return floor + (int) Long.remainderUnsigned(hash, span);
    }

    /**
     * 单格哈希键（纯函数，可单测）：由目标 id 的 {@link String#hashCode()}（字符串哈希在
     * Java 规范里是固定的）与条目序号组合，保证同一张卡上两个同 id 的格子也能取到不同数量。
     */
    static long cellKey(String objectiveId, int entryIndex) {
        long key = ((long) entryIndex) * INDEX_MULTIPLIER;
        if (objectiveId != null && !objectiveId.isEmpty()) {
            key ^= ((long) objectiveId.hashCode()) * ID_MULTIPLIER;
            key = mixSeed(key) ^ CELL_SALT;
        }
        return key;
    }
}
