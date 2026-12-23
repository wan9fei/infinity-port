package net.jhjack.gameplay.bingo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 复合目标（{@code all_of} / {@code one_of} / {@code some_of}）的<b>运行期改写</b>（0.7.0）。
 *
 * <h2>两类复合目标</h2>
 *
 * <ul>
 *   <li><b>固定目标</b>（JSON 里写死成员：整套钻石护甲、整套下界合金工具、染色玻璃……）：
 *       <b>保持原样</b>，本类完全不碰；</li>
 *   <li><b>真正随机化的目标</b>（{@code infinity_bingo:rand_some_*} / {@code rand_all_*} /
 *       {@code rand_one_*}）：JSON 里只放一个占位标签，成员由 {@link RandomGoalPool} 在每张卡生成时
 *       从 1304 个物品里随机抽——第一个均匀抽，后续优先抽“与第一个物品同 tag 家族”的相似物品。</li>
 * </ul>
 *
 * <h2>改写的对象与时机</h2>
 *
 * <p>由 {@link ItemCountRandomizer} 在 {@code BingoObjectiveManager#init(BingoCard)} 的 HEAD 调用
 * （与 0.5.0 的物品数量随机化同一个钩子）。改写步骤：
 *
 * <ol>
 *   <li>用卡种子派生随机数抽 K 个成员（K 来自 {@code random_goals.json} 的 kMin..kMax）；</li>
 *   <li>把抽到的每个物品 id 变成 Bingo 的 {@code ObjectiveData.Item + ItemEntry}
 *       （count=1），补进 {@code card.getObjectives()} 与 {@code card.getItemObjectives()}——
 *       这两个 map 一个给显示/依赖解析、一个给计分 tick 的“持有物 → 目标”反查；
 *       不补的话新成员永远不算完成；</li>
 *   <li>用 {@code SomeOfEntry.copy(id, data, 新成员集合, min, max)} 重建顶层目标对象并替换；
 *       {@code all_of}/{@code some_of} 设为「集齐 K 个」（min=max=K），{@code one_of} 设为
 *       「K 个里任意 1 个」（min=1,max=K）。</li>
 * </ol>
 *
 * <p>成员集合替换后，未抽中的旧占位成员仍留在 map 里（不删条目），不会触发 Bingo 的
 * “Objective data ... is missing”。
 *
 * <p><b>降级</b>：没有 Bingo / 资源缺失 / 反射结构变化 → 只 WARN 一次并保持 JSON 原样，绝不崩服。
 */
public final class CompositeGoalRandomizer {

    /** {@code ObjectiveData$AllOf}：语义「全部」。 */
    public static final String KIND_ALL_OF = "all_of";

    /** {@code ObjectiveData$OneOf}：语义「任意一个」。 */
    public static final String KIND_ONE_OF = "one_of";

    /** {@code ObjectiveData$SomeOf}：语义「至少 min 个」。 */
    public static final String KIND_SOME_OF = "some_of";

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private static boolean warned;
    private static volatile String lastError;
    private static volatile int rewritten;

    // ---- 反射缓存（全部按类名查找，不 import Bingo 类型） -------------------------------
    private static volatile boolean reflectResolved;
    private static volatile Method copyMethod;
    private static volatile Constructor<?> itemDataCtor;
    private static volatile Constructor<?> itemEntryCtor;
    private static volatile Constructor<?> constantCtor;

    private CompositeGoalRandomizer() {}

    /**
     * 一次改写的结果：新的顶层目标对象 + 需要补进卡面 map 的物品目标。
     */
    public record Replacement(Object objective, List<String> memberItemIds, int kinds, String kind) {}

    /**
     * 把目标改写为“从 1304 物品池随机抽取”的复合目标。
     *
     * @param goalId            顶层条目的 objective id（决定它是否在随机目标清单里）
     * @param objective         Bingo 的 {@code SomeOfEntry}
     * @param random            卡种子派生的随机数
     * @param escapeProbability 每步“跳家族、直接全池抽”的概率
     * @param fallbackMinKinds  meta 缺失时的 K 下限（仅 all_of/one_of 用）
     * @param fallbackMaxKinds  meta 缺失时的 K 上限
     * @return 改写结果；不是随机目标 / 资源不可用 / 结构变化时返回 {@code null}（保持原样）
     */
    public static Replacement rewrite(String goalId, Object objective, Random random,
            double escapeProbability, int fallbackMinKinds, int fallbackMaxKinds, int allOfMin, int allOfMax) {
        if (objective == null || random == null || goalId == null) {
            return null;
        }
        if (!isSomeOfEntry(objective.getClass())) {
            return null;
        }
        RandomGoalPool pool = RandomGoalPool.get();
        if (pool == null) {
            return null;
        }
        RandomGoalPool.Spec spec = pool.spec(goalId);
        if (spec == null) {
            // 固定目标：JSON 里写死的成员，保持原样。
            return null;
        }
        // Each allowlisted rand_* template starts with exactly one placeholder objective. BingoCard.copy()
        // serializes the expanded set and its bounds, but not the Java identity/isInitialized guard.
        // Treat a materialized entry as authoritative even after a copy, reload or shuffle.
        if (!resolveReflection()) {
            return null;
        }
        try {
            Object data = objective.getClass().getMethod("getData").invoke(objective);
            if (memberCount(objective) > 1 && usesSingleItemPlaceholder(data)) return null;
            String kind = kindOf(data);
            if (kind == null) {
                return null;
            }
            int kMin = spec.kMin();
            int kMax = spec.kMax();
            if (kind.equals(KIND_ALL_OF)) {
                kMin = Math.clamp(allOfMin, 1, RandomGoalPool.MAX_K);
                kMax = Math.clamp(allOfMax, kMin, RandomGoalPool.MAX_K);
            } else if (kind.equals(KIND_ONE_OF)) {
                // all_of / one_of 的 JSON 没有 min/max，K 只用 meta；meta 异常时用配置兜底。
                if (kMin <= 0 || kMax < kMin) {
                    kMin = Math.max(1, fallbackMinKinds);
                    kMax = Math.max(kMin, fallbackMaxKinds);
                }
            }
            List<String> members;
            int boundMin;
            int boundMax;
            if (kind.equals(KIND_SOME_OF)) {
                // M41：some_of 原语义是「从全随机池抽 p 种，再获得其中 n 种」（JSON 只给 min 的
                // random 范围，max 实际是候选池大小）。n 由 meta 的 kMin..kMax 随机（rand_some_2_4
                // = 2..4），p 取约 2n（上限 MAX_K），成员池排除 1 个=impossible 的物品。
                int n = kMin >= kMax ? kMin : kMin + random.nextInt(kMax - kMin + 1);
                n = Math.max(1, n);
                int p = someOfPoolSize(n, pool.poolSize());
                members = pool.selectForKind(KIND_SOME_OF, p, random, escapeProbability);
                if (members.size() < Math.min(n, 1)) {
                    warnOnce("随机目标池抽取数量不足（some_of 要 " + p + " 实得 " + members.size() + "）", null);
                    return null;
                }
                boundMin = Math.min(n, members.size());
                boundMax = members.size();
            } else {
                int k = kMin >= kMax ? kMin : kMin + random.nextInt(kMax - kMin + 1);
                k = Math.max(1, Math.min(k, Math.min(RandomGoalPool.MAX_K, pool.poolSize())));
                members = pool.selectForKind(kind, k, random, escapeProbability);
                if (members.size() < k) {
                    // 池被抽空/异常：不硬改，保持 JSON 原样。
                    warnOnce("随机目标池抽取数量不足（要 " + k + " 实得 " + members.size() + "）", null);
                    return null;
                }
                int[] bounds = bounds(kind, members.size());
                boundMin = bounds[0];
                boundMax = bounds[1];
            }
            Set<String> memberSet = new LinkedHashSet<>(members);
            Object replacement = copyMethod.invoke(objective, goalId, data, memberSet,
                    boundMin, boundMax);
            rewritten++;
            return new Replacement(replacement, members, members.size(), kind);
        } catch (Throwable t) {
            warnOnce("改写随机复合目标失败（保持 JSON 静态成员）", t);
            return null;
        }
    }

    /**
     * 把 {@code replacement} 的成员物品目标补进卡面 map（{@code objectives} 与 {@code itemObjectives}）。
     *
     * @return 实际新增的成员数（已存在的跳过）
     */
    public static int installMemberObjectives(Object card, Map<?, ?> objectives,
            List<String> memberItemIds) {
        if (card == null || objectives == null || memberItemIds == null || memberItemIds.isEmpty()) {
            return 0;
        }
        if (!resolveReflection()) {
            return 0;
        }
        @SuppressWarnings("unchecked")
        Map<Object, Object> map = (Map<Object, Object>) objectives;
        Map<?, ?> itemObjectives = itemObjectives(card);
        int added = 0;
        for (String itemId : memberItemIds) {
            try {
                if (map.containsKey(itemId)) {
                    continue;
                }
                Object entry = itemEntryCtor.newInstance(itemId, itemDataCtor.newInstance(
                        itemId, constantCtor.newInstance(1), null, null, false), 1);
                if (!putObject(map, itemId, entry)) {
                    warnOnce("card.getObjectives() 不可写，无法补入随机成员目标", null);
                    return added;
                }
                appendItemObjective(card, itemObjectives, itemId, entry);
                added++;
            } catch (Throwable t) {
                warnOnce("补入随机成员目标失败 " + itemId, t);
                return added;
            }
        }
        return added;
    }

    // ---------------------------------------------------------------------------------
    // 纯函数（可单测）
    // ---------------------------------------------------------------------------------

    static boolean usesSingleItemPlaceholder(Object data) throws ReflectiveOperationException {
        Object refs = data.getClass().getMethod("getObjectives").invoke(data);
        if (!(refs instanceof Set<?> set) || set.size() != 1) return false;
        Object ref = set.iterator().next();
        if (!ref.getClass().getName().equals("me.jfenn.bingo.common.card.data.ObjectiveDataReference$Id")) return false;
        Object id = ref.getClass().getMethod("getId").invoke(ref);
        return id instanceof String s && s.startsWith("minecraft:") && s.indexOf('#') < 0;
    }

    /** 由 {@code data} 的类名判断复合目标的种类；不认识返回 {@code null}。 */
    static String kindOf(Object data) {
        if (data == null) {
            return null;
        }
        String name = data.getClass().getName();
        if (name.endsWith("ObjectiveData$AllOf")) {
            return KIND_ALL_OF;
        }
        if (name.endsWith("ObjectiveData$OneOf")) {
            return KIND_ONE_OF;
        }
        if (name.endsWith("ObjectiveData$SomeOf")) {
            return KIND_SOME_OF;
        }
        return null;
    }

    /**
     * 改写后的 min/max（纯函数）：{@code all_of}/{@code some_of} 都是「集齐 K 个」，
     * {@code one_of} 是「K 个里任意 1 个」。
     *
     * @return {@code [min, max]}
     */
    public static int[] bounds(String kind, int k) {
        int size = Math.max(1, k);
        if (KIND_ONE_OF.equals(kind)) {
            return new int[] {1, size};
        }
        return new int[] {size, size};
    }

    // ---------------------------------------------------------------------------------
    // M41：some_of「先抽 p 种、再获得其中 n~m 种」
    // ---------------------------------------------------------------------------------

    /**
     * 纯函数：some_of 的候选成员数 p（要抽几种候选，再获得其中 n 种）。
     *
     * <p>规则：p = clamp(max(n + 2, 2n), n, MAX_K)，再被全随机池大小夹住。
     * 这样「n/p」至少是一半、最多约 2/3，既能给玩家选择空间又不会让目标太难。
     *
     * @param n        JSON/meta 的 min 要求（rand_some_2_4 的 n ∈ 2..4）
     * @param poolSize 全随机池大小
     */
    public static int someOfPoolSize(int n, int poolSize) {
        int need = Math.max(1, n);
        int p = Math.min(RandomGoalPool.MAX_K, Math.max(need + 2, need * 2));
        return Math.max(1, Math.min(p, Math.max(1, poolSize)));
    }

    /**
     * 读 some_of 目标的 JSON min/max NumberProvider（{@code data.getMin()/getMax()}）：
     * {@code Random} 取 min/max 字段，{@code Constant} 取 value，{@code Options} 取列表极值。
     *
     * @return {@code [n, m]}；读不到返回 {@code null}（调用方退回 meta 的 kMin..kMax）
     */
    static int[] someOfRange(Object data) {
        if (data == null) {
            return null;
        }
        try {
            Object minProvider = data.getClass().getMethod("getMin").invoke(data);
            Object maxProvider = data.getClass().getMethod("getMax").invoke(data);
            int n = providerBound(minProvider, true);
            int m = providerBound(maxProvider, false);
            if (n > 0 && m >= n) {
                return new int[] {n, m};
            }
        } catch (Throwable ignored) {
            // 反射结构变化：退回 meta，不影响其它目标。
        }
        return null;
    }

    private static int providerBound(Object provider, boolean wantMin) {
        if (provider == null) {
            return -1;
        }
        try {
            String name = provider.getClass().getName();
            if (name.endsWith("NumberProvider$Random")) {
                return ((Number) provider.getClass().getMethod(wantMin ? "getMin" : "getMax")
                        .invoke(provider)).intValue();
            }
            if (name.endsWith("NumberProvider$Constant")) {
                return ((Number) provider.getClass().getMethod("getValue")
                        .invoke(provider)).intValue();
            }
            if (name.endsWith("NumberProvider$Options")) {
                Object raw = provider.getClass().getMethod("getOptions").invoke(provider);
                if (raw instanceof java.util.List<?> options && !options.isEmpty()) {
                    int best = Integer.MAX_VALUE;
                    for (Object option : options) {
                        if (option instanceof Number number) {
                            int value = number.intValue();
                            best = wantMin ? Math.min(best, value) : Math.max(best == Integer.MAX_VALUE
                                    ? value : best, value);
                        }
                    }
                    return best == Integer.MAX_VALUE ? -1 : best;
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return -1;
    }

    // ---------------------------------------------------------------------------------
    // 状态/诊断
    // ---------------------------------------------------------------------------------

    /** 是否是 Bingo 的 {@code SomeOfEntry}（按类名判断，避免编译期依赖内部类）。 */
    public static boolean isSomeOfEntry(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            String name = current.getName();
            if ("me.jfenn.bingo.common.card.objective.BingoObjective$SomeOfEntry".equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** 复合目标的成员数（{@code getSomeOfObjectives().size()}）；非复合/失败返回 0。 */
    public static int memberCount(Object objective) {
        if (objective == null || !isSomeOfEntry(objective.getClass())) {
            return 0;
        }
        try {
            Object value = objective.getClass().getMethod("getSomeOfObjectives").invoke(objective);
            return value instanceof Set<?> set ? set.size() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 复合目标的成员 id（按 {@code getSomeOfObjectives()} 顺序）；不是复合目标返回空列表。 */
    public static List<String> members(Object objective) {
        if (objective == null || !isSomeOfEntry(objective.getClass())) {
            return List.of();
        }
        try {
            Object value = objective.getClass().getMethod("getSomeOfObjectives").invoke(objective);
            if (value instanceof Set<?> set) {
                List<String> ids = new ArrayList<>(set.size());
                for (Object id : set) {
                    if (id instanceof String text) {
                        ids.add(text);
                    }
                }
                return ids;
            }
        } catch (Throwable t) {
            // 只读展示用，忽略。
        }
        return List.of();
    }

    /** 给 {@code /gameplay bingo status} 的一行自检。 */
    public static String statusSuffix() {
        String error = lastError;
        if (error != null) {
            return "（出错已降级：" + error + "）";
        }
        return rewritten > 0
                ? "（已生效：累计随机化 " + rewritten + " 个复合目标）"
                : "（未触发：还没生成过卡面，或 Bingo 未安装/mixin 未应用）";
    }

    /** 测试用：复位「只警告一次」与统计。 */
    static void resetState() {
        warned = false;
        rewritten = 0;
        lastError = null;
        reflectResolved = false;
        copyMethod = null;
        itemDataCtor = null;
        itemEntryCtor = null;
        constantCtor = null;
    }

    // ---------------------------------------------------------------------------------
    // 反射工具
    // ---------------------------------------------------------------------------------

    private static boolean resolveReflection() {
        if (reflectResolved) {
            return copyMethod != null && itemDataCtor != null && itemEntryCtor != null
                    && constantCtor != null;
        }
        reflectResolved = true;
        try {
            Class<?> someOfEntry = Class.forName(
                    "me.jfenn.bingo.common.card.objective.BingoObjective$SomeOfEntry");
            copyMethod = someOfEntry.getMethod("copy", String.class,
                    Class.forName("me.jfenn.bingo.common.card.data.ObjectiveData"),
                    Set.class, int.class, int.class);
            Class<?> itemData = Class.forName(
                    "me.jfenn.bingo.common.card.data.ObjectiveData$Item");
            for (Constructor<?> ctor : itemData.getConstructors()) {
                if (ctor.getParameterCount() == 5) {
                    itemDataCtor = ctor;
                    break;
                }
            }
            Class<?> itemEntry = Class.forName(
                    "me.jfenn.bingo.common.card.objective.BingoObjective$ItemEntry");
            for (Constructor<?> ctor : itemEntry.getConstructors()) {
                if (ctor.getParameterCount() == 3 && ctor.getParameterTypes()[0] == String.class
                        && ctor.getParameterTypes()[1] == itemData
                        && ctor.getParameterTypes()[2] == int.class) {
                    itemEntryCtor = ctor;
                    break;
                }
            }
            Class<?> constant = Class.forName(
                    "me.jfenn.bingo.common.card.data.NumberProvider$Constant");
            constantCtor = constant.getConstructor(int.class);
            return copyMethod != null && itemDataCtor != null && itemEntryCtor != null;
        } catch (Throwable t) {
            warnOnce("解析 Bingo 复合目标构造器失败（随机复合目标停用）", t);
            copyMethod = null;
            itemDataCtor = null;
            itemEntryCtor = null;
            constantCtor = null;
            return false;
        }
    }

    private static Map<?, ?> itemObjectives(Object card) {
        try {
            Object value = card.getClass().getMethod("getItemObjectives").invoke(card);
            return value instanceof Map<?, ?> map ? map : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 往 map 里放一个键值；不可写返回 false。 */
    private static boolean putObject(Map<Object, Object> map, Object key, Object value) {
        try {
            map.put(key, value);
            return true;
        } catch (UnsupportedOperationException | ClassCastException | NullPointerException e) {
            return false;
        }
    }

    /**
     * 把新成员补进 {@code BingoCard#getItemObjectives()}（“物品 id → 该物品的目标列表”缓存）。
     *
     * <p>计分 tick 用这张表把“玩家背包里的物品”映射到目标；不补的话新成员永远不算完成。
     * 先尝试直接改内层 List（Bingo 用 {@code groupByTo} 生成，通常是 ArrayList）；失败再反射替换
     * {@code itemObjectives} 字段。
     */
    private static void appendItemObjective(Object card, Map<?, ?> itemObjectives,
            String itemId, Object entry) {
        if (itemObjectives == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        Map<Object, Object> cache = (Map<Object, Object>) itemObjectives;
        try {
            Object existing = cache.get(itemId);
            if (existing instanceof List<?> list) {
                @SuppressWarnings("unchecked")
                List<Object> typed = (List<Object>) list;
                typed.add(entry);
                return;
            }
            List<Object> fresh = new ArrayList<>();
            fresh.add(entry);
            if (putObject(cache, itemId, fresh)) {
                return;
            }
        } catch (Throwable ignored) {
            // 落到下面的字段替换。
        }
        try {
            Map<Object, Object> copy = new LinkedHashMap<>(cache);
            Object existing = copy.get(itemId);
            if (existing instanceof List<?> list) {
                @SuppressWarnings("unchecked")
                List<Object> typed = (List<Object>) list;
                typed.add(entry);
            } else {
                List<Object> fresh = new ArrayList<>();
                fresh.add(entry);
                copy.put(itemId, fresh);
            }
            Field field = card.getClass().getDeclaredField("itemObjectives");
            field.setAccessible(true);
            field.set(card, copy);
        } catch (Throwable t) {
            warnOnce("card.getItemObjectives() 不可写，随机成员可能不计分", t);
        }
    }

    private static void warnOnce(String message, Throwable t) {
        lastError = t == null ? message : t.getClass().getSimpleName() + ": " + t.getMessage();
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
}
