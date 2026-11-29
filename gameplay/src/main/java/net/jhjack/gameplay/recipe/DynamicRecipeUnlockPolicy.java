package net.jhjack.gameplay.recipe;

import java.util.ArrayList;
import java.util.List;

/**
 * 「原版配方书解锁动态配方」的<b>纯逻辑</b>策略（0.9.30）。
 *
 * <p>本类不引用任何 Minecraft 类，可在普通 JVM 单测里断言；真正的
 * {@code ServerPlayer#awardRecipesByKey(List<ResourceKey<Recipe<?>>>)} 调用在
 * {@link DynamicRecipes} 里。
 *
 * <h2>背景（为什么不用 REI 了）</h2>
 *
 * <p>0.9.18–0.9.29 每局把两个动态配方写成世界数据包并热重载，再靠 REI 的服务端 display
 * 注册表让玩家在 REI 里看到配方。0.9.30 起不再做任何 REI 显示/同步：热重载完成后用原版
 * API 把配方<b>解锁</b>给在线玩家的原版配方书，玩家在配方书里就能看到并一键摆放。
 *
 * <h2>决策要点（对应 26.3 原版行为）</h2>
 *
 * <ul>
 *   <li><b>数据包模式必须先生效</b>：运行期注入回退模式的配方是 {@code isSpecial()=true} 的
 *       自定义 {@code RecipeHolder}，既不在 {@code RecipeManager} 里（{@code byKey} 查不到），
 *       也会被 {@code ServerRecipeBook#addRecipes} 的 {@code isSpecial()} 判断跳过；
 *       回退模式无法解锁原版配方书，只能手动摆材料合成（跳过并记日志）。</li>
 *   <li><b>热重载完成要先等</b>：{@code reloadResources()} 是异步的，重载中 {@code RecipeManager}
 *       还是旧的（虽然配方 key 相同，内容可能是上一局的）；等 {@code whenComplete} 之后再 award。</li>
 *   <li><b>换卡后要重发</b>：旧局/新局配方 key 相同（{@code infinity_gameplay:dynamic_*}
 *       固定 id），内容变了；玩家原来的 {@code ServerRecipeBook.known} 已经含该 key，单纯 award
 *       是空操作。26.3 的原版 {@code PlayerList#reloadResources()} 会在每次资源重载后对全部在线
 *       玩家调用 {@code sendInitialRecipeBook}（全量 replace 重发当前 display），所以客户端配方书
 *       会自动刷新到新内容；服务端仍要在重载完成后再 award 一次（把还没解锁的玩家补上）。</li>
 *   <li><b>幂等</b>：JOIN / 每 40 tick 补发时，如果玩家已解锁且没有换局事件，就什么都不发（{@code NO_OP}）。</li>
 * </ul>
 */
public final class DynamicRecipeUnlockPolicy {

    /** 在线玩家补发解锁的间隔（tick）；与卡种子轮询一致（40 tick = 2 秒）。 */
    public static final int TOPUP_INTERVAL_TICKS = 40;

    private DynamicRecipeUnlockPolicy() {}

    /** 触发解锁检查的时机。 */
    public enum Trigger {
        /** 玩家进服（原版已发过全量配方书，这里只补解锁缺失的动态配方）。 */
        JOIN,
        /** 每 {@link #TOPUP_INTERVAL_TICKS} tick 的幂等补发（覆盖迟到玩家/漏发）。 */
        TICK_TOPUP,
        /** 动态配方数据包热重载完成（{@code whenComplete}）：把本局配方解锁给在线玩家。 */
        RELOAD_COMPLETE
    }

    /** 单次检查的决策（不含 Minecraft 状态）。 */
    public enum Action {
        /** 本局还没有动态配方（未初始化/已禁用）：什么都不做。 */
        SKIP_NO_CURRENT,
        /** 数据包模式未生效（运行期注入回退模式）：原版配方书无法解锁。 */
        SKIP_NOT_DATAPACK,
        /** 数据包热重载进行中：等 whenComplete 再解锁。 */
        SKIP_RELOAD_PENDING,
        /** 必需的配方 key 不全在 {@code RecipeManager} 里（尚未重载完/配方缺失）：WARN 后跳过，不崩。 */
        SKIP_RECIPES_MISSING,
        /** 已解锁且无换局事件：不发任何包（幂等）。 */
        NO_OP,
        /** 需要调用 {@code awardRecipesByKey}（缺 key 时补解锁；热重载完成后重发一次）。 */
        AWARD
    }

    /**
     * 一次检查的输入快照（全部是普通字符串/布尔，不依赖 MC）。
     *
     * @param hasCurrentSet      当前是否有一轮动态配方
     * @param datapackActive     数据包模式是否生效（false = 运行期注入回退）
     * @param reloadPending      是否正在等热重载完成
     * @param requiredKeys       本轮必须解锁的配方 key（如 {@code infinity_gameplay:dynamic_silk_touch_book}）
     * @param recipesInManager   {@code RecipeManager#byKey} 实际能找到的配方 key
     * @param playerKnownKeys    该玩家 {@code ServerRecipeBook} 里已解锁的配方 key
     */
    public record Snapshot(
            boolean hasCurrentSet,
            boolean datapackActive,
            boolean reloadPending,
            List<String> requiredKeys,
            List<String> recipesInManager,
            List<String> playerKnownKeys) {

        public Snapshot {
            requiredKeys = normalized(requiredKeys);
            recipesInManager = normalized(recipesInManager);
            playerKnownKeys = normalized(playerKnownKeys);
        }

        /** 无关玩家/未初始化时的安全快照（永远 {@code SKIP_NO_CURRENT}）。 */
        public static Snapshot empty() {
            return new Snapshot(false, false, false, List.of(), List.of(), List.of());
        }

        /** 本轮配方是否全部已在 {@code RecipeManager} 里（可以 award 的前提）。 */
        public boolean recipesReady() {
            return !requiredKeys.isEmpty() && recipesInManager.containsAll(requiredKeys);
        }

        /** 该玩家是否已解锁本轮全部动态配方。 */
        public boolean allKnown() {
            return recipesReady() && playerKnownKeys.containsAll(requiredKeys);
        }

        /** 还缺哪些配方 key（诊断日志用；空列表 = 都在）。 */
        public List<String> missingFromManager() {
            return missing(requiredKeys, recipesInManager);
        }

        /** 该玩家还差哪些配方 key 未解锁。 */
        public List<String> missingKnown() {
            return missing(requiredKeys, playerKnownKeys);
        }
    }

    /** 一次检查的决策结果。 */
    public record Plan(Action action) {
        public Plan {
            if (action == null) {
                action = Action.SKIP_NO_CURRENT;
            }
        }

        public boolean shouldAward() {
            return action == Action.AWARD;
        }

        /** 是否值得打 WARN（配方缺失/回退模式）。 */
        public boolean worthWarning() {
            return action == Action.SKIP_RECIPES_MISSING || action == Action.SKIP_NOT_DATAPACK;
        }
    }

    /** 运行一次策略：输入快照 → 决策。 */
    public static Plan plan(Trigger trigger, Snapshot snapshot) {
        Trigger effective = trigger == null ? Trigger.TICK_TOPUP : trigger;
        if (snapshot == null || !snapshot.hasCurrentSet()) {
            return new Plan(Action.SKIP_NO_CURRENT);
        }
        if (snapshot.requiredKeys().isEmpty()) {
            return new Plan(Action.SKIP_RECIPES_MISSING);
        }
        if (!snapshot.datapackActive()) {
            return new Plan(Action.SKIP_NOT_DATAPACK);
        }
        if (snapshot.reloadPending()) {
            return new Plan(Action.SKIP_RELOAD_PENDING);
        }
        if (!snapshot.recipesReady()) {
            return new Plan(Action.SKIP_RECIPES_MISSING);
        }
        if (effective != Trigger.RELOAD_COMPLETE && snapshot.allKnown()) {
            // JOIN / 补发：已解锁且没有换局事件 → 不发包（幂等）。
            return new Plan(Action.NO_OP);
        }
        // 缺 key（JOIN/补发/重载完成）或热重载完成后重发一次。
        return new Plan(Action.AWARD);
    }

    /** 一批玩家（在线列表）的决策汇总。 */
    public record Batch(Trigger trigger, List<Action> actions) {
        public Batch {
            trigger = trigger == null ? Trigger.TICK_TOPUP : trigger;
            // 注意：这里不能用 normalized(...)，那个辅助方法是给 String 列表用的（类型不兼容）。
            actions = actions == null ? List.of() : List.copyOf(actions);
        }

        public int awards() {
            return count(Action.AWARD);
        }

        public int noOps() {
            return count(Action.NO_OP);
        }

        public int skipped() {
            return actions.size() - awards() - noOps();
        }

        public int warnings() {
            int n = 0;
            for (Action action : actions) {
                if (action == Action.SKIP_RECIPES_MISSING || action == Action.SKIP_NOT_DATAPACK) {
                    n++;
                }
            }
            return n;
        }

        public boolean anyAward() {
            return awards() > 0;
        }

        private int count(Action action) {
            int n = 0;
            for (Action candidate : actions) {
                if (candidate == action) {
                    n++;
                }
            }
            return n;
        }
    }

    /**
     * 对一批玩家统一决策（空列表/null 安全，返回空 Batch —— 「空玩家不崩」）。
     */
    public static Batch planBatch(Trigger trigger, List<Snapshot> players) {
        Trigger effective = trigger == null ? Trigger.TICK_TOPUP : trigger;
        if (players == null || players.isEmpty()) {
            return new Batch(effective, List.of());
        }
        List<Action> actions = new ArrayList<>(players.size());
        for (Snapshot player : players) {
            actions.add(plan(effective, player).action());
        }
        return new Batch(effective, actions);
    }

    /** 每 {@code intervalTicks} tick 放行一次补发的纯逻辑闸门（供 tick 使用且可单测）。 */
    public static final class TopUpCadence {

        private final int intervalTicks;
        private int ticks;

        public TopUpCadence() {
            this(TOPUP_INTERVAL_TICKS);
        }

        public TopUpCadence(int intervalTicks) {
            // 非法间隔按 1 处理（每 tick 都放行），永不除零/死循环。
            this.intervalTicks = Math.max(1, intervalTicks);
        }

        /** 推进一 tick；返回本 tick 是否该执行补发。 */
        public boolean tick() {
            this.ticks++;
            if (this.ticks >= this.intervalTicks) {
                this.ticks = 0;
                return true;
            }
            return false;
        }

        /** 距离上次放行经过了多少 tick（0 = 恰好放行过）。 */
        public int ticksSinceLast() {
            return this.ticks;
        }

        public int intervalTicks() {
            return this.intervalTicks;
        }

        /** 重开一局/服务器重启时重置。 */
        public void reset() {
            this.ticks = 0;
        }
    }

    private static List<String> normalized(List<String> input) {
        return input == null ? List.of() : List.copyOf(input);
    }

    private static List<String> missing(List<String> required, List<String> present) {
        List<String> result = new ArrayList<>();
        for (String key : required) {
            if (!present.contains(key)) {
                result.add(key);
            }
        }
        return result;
    }
}
