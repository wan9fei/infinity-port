package net.jhjack.gameplay.bingo;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * M41 人工评级（Bingo Infinity 各物品收集难度）的<b>运行期只读视图</b>（0.9.32）。
 *
 * <h2>数据来源</h2>
 *
 * <p>资源 {@code infinity/m41_item_ratings.json}（143 KB）由
 * {@code gameplay/tools/gen_m41_item_ratings.py} 从
 * {@code ../docs/research/Bingo Infinity各物品收集难度评级-修订版.xlsx} 的「修订版」表生成
 * （1499 行 → 1304 个 active Bingo 池物品，activePool missing = 0）。评级口径是
 * <b>「每维 5 分钟」</b>的接力 Bingo：
 *
 * <ul>
 *   <li>{@code one}  = 获得 <b>1 个</b>该物品的难度（1 easy / 2 medium / 3 hard / 4 impossible）；</li>
 *   <li>{@code stack}= 获得 <b>1 组</b>（通常 64 个，或该物品的堆叠上限）的难度。</li>
 * </ul>
 *
 * <p>active 池统计（生成脚本自校验）：one 档 easy 1071 / medium 129 / hard 65 / impossible 39；
 * stack 档 986 / 142 / 103 / 73。
 *
 * <h2>使用方</h2>
 *
 * <p>0.9.32 起三个随机池按评级分档（见 {@code gameplay/docs/0.9.32-m41-item-tier-pools.md}）：
 * 动态配方材料池只取 one=easy；{@code all_of} 成员取 one≤medium；{@code one_of} 成员取 one=hard
 * （池不足时并入 medium 兜底）；{@code some_of} 成员排除 one=impossible（保证「p 选 n」可完成）；
 * D 类单物品目标若 stack 档=hard/impossible（或 one 档=impossible）则数量强制 1。
 *
 * <h2>降级</h2>
 *
 * <p>懒加载：资源缺失/解析失败时 {@link #get()} 返回 {@code null}（只 WARN 一次），所有使用方
 * <b>保持 0.9.31 原行为</b>（全池抽 / 数量照常随机），绝不崩服。资源里查不到的 id 返回安全默认
 * {@code one=1, stack=1}（只 WARN 一次），保证版本演进/新增物品不会让池过滤失败。
 *
 * <p>本类<b>不依赖任何 Minecraft 类型</b>，纯 JVM 可单测（见 {@code ItemDifficultyTest}）。
 */
public final class ItemDifficulty {

    /** 资源路径（相对 jar 根）。 */
    static final String RESOURCE = "infinity/m41_item_ratings.json";

    /** 1 = easy：5 分钟维度内轻松获得。 */
    public static final int EASY = 1;
    /** 2 = medium：5 分钟维度内需要一点准备/运气。 */
    public static final int MEDIUM = 2;
    /** 3 = hard：5 分钟维度内很紧，需要专门跑一趟。 */
    public static final int HARD = 3;
    /** 4 = impossible：单个 5 分钟维度内做不完（需要跨维度累积/特殊结构）。 */
    public static final int IMPOSSIBLE = 4;

    /** 缺失 id 的安全默认值（与「任意物品至少能拿 1 个」一致）。 */
    public static final int DEFAULT_TIER = EASY;

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private static volatile ItemDifficulty instance;
    private static volatile boolean attempted;
    private static volatile boolean warnedFailure;
    private static volatile boolean warnedMissing;

    /** 缺失评级查询的次数（只用于「只 WARN 一次」的统计）。 */
    private static volatile long missingQueries;

    private final Map<String, Integer> oneTiers;
    private final Map<String, Integer> stackTiers;
    private final Set<String> activePool;
    private final int declaredItems;

    private ItemDifficulty(Map<String, Integer> oneTiers, Map<String, Integer> stackTiers,
            Set<String> activePool, int declaredItems) {
        this.oneTiers = Map.copyOf(oneTiers);
        this.stackTiers = Map.copyOf(stackTiers);
        this.activePool = Set.copyOf(activePool);
        this.declaredItems = declaredItems;
    }

    /** 懒加载；资源缺失/解析失败返回 {@code null}（使用方保持 0.9.31 原行为，只 WARN 一次）。 */
    public static ItemDifficulty get() {
        if (attempted) {
            return instance;
        }
        attempted = true;
        try {
            instance = load();
        } catch (Throwable t) {
            if (!warnedFailure) {
                warnedFailure = true;
                LOG.warn("[gameplay] 读取 M41 物品评级失败（随机池保持 0.9.31 全池行为）: {}",
                        t.toString());
            }
            instance = null;
        }
        return instance;
    }

    /** 「获得 1 个」档（1..4）；未知 id 返回 {@link #DEFAULT_TIER} 并只 WARN 一次。 */
    public int one(String itemId) {
        return tierOf(oneTiers, itemId, "one");
    }

    /** 「获得 1 组」档（1..4）；未知 id 返回 {@link #DEFAULT_TIER} 并只 WARN 一次。 */
    public int stack(String itemId) {
        return tierOf(stackTiers, itemId, "stack");
    }

    /** 该 id 是否在 1304 个 active Bingo 池里（生成脚本校验 missing=0）。 */
    public boolean inActivePool(String itemId) {
        return itemId != null && activePool.contains(itemId);
    }

    /** 评级表里声明的物品数（1304）。 */
    public int size() {
        return oneTiers.size();
    }

    /** 声明物品数与 active 池大小是否一致。 */
    public int activePoolSize() {
        return activePool.size();
    }

    /** 原始 JSON 里的声明条目数（可能含非 active 池的行）。 */
    public int declaredItems() {
        return declaredItems;
    }

    // ----------------------------------------------------------------------------------
    // 三档池过滤（纯函数，可单测）
    // ----------------------------------------------------------------------------------

    /**
     * 给一个物品池生成「one 档在 {@code [minTier, maxTier]} 内」的允许掩码（纯函数）。
     *
     * <p>{@code null} 的 id 与评级缺失的 id按 {@link #DEFAULT_TIER}（easy）处理——与
     * {@link #get()} 为 {@code null}（资源缺失）时的老行为不同：后者由调用方保持全池。
     */
    public boolean[] maskOneTier(List<String> pool, int minTier, int maxTier) {
        boolean[] mask = new boolean[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            mask[i] = tierInRange(one(pool.get(i)), minTier, maxTier);
        }
        return mask;
    }

    /** 允许掩码里 true 的数量（纯函数）。 */
    public static int allowedCount(boolean[] mask) {
        if (mask == null) {
            return 0;
        }
        int count = 0;
        for (boolean allowed : mask) {
            if (allowed) {
                count++;
            }
        }
        return count;
    }

    /** {@code tier} 是否在 {@code [minTier, maxTier]} 内（纯函数）。 */
    public static boolean tierInRange(int tier, int minTier, int maxTier) {
        return tier >= Math.max(EASY, minTier) && tier <= Math.min(IMPOSSIBLE, maxTier);
    }

    /**
     * 按 one 档过滤一个 id 列表（纯函数）：只保留 {@code [minTier, maxTier]} 内的 id，顺序不变。
     *
     * <p>用于动态配方材料池（{@code minTier=maxTier=EASY}）。评级缺失 id 按默认 easy 保留。
     */
    public List<String> filterOneTier(List<String> ids, int minTier, int maxTier) {
        List<String> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            if (tierInRange(one(id), minTier, maxTier)) {
                result.add(id);
            }
        }
        return result;
    }

    /**
     * 按 one 档过滤并同时给出被剔除的 id（诊断/日志用）。
     *
     * @return {@code filterOneTier(ids, minTier, maxTier)}
     */
    public List<String> filterOneTier(List<String> ids, int minTier, int maxTier,
            List<String> rejected) {
        List<String> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            if (tierInRange(one(id), minTier, maxTier)) {
                result.add(id);
            } else if (rejected != null) {
                rejected.add(id);
            }
        }
        return result;
    }

    // ----------------------------------------------------------------------------------
    // 统计/状态
    // ----------------------------------------------------------------------------------

    /** 当前 one 档分布（1→n ... 4→n），按档位升序。 */
    public Map<Integer, Integer> oneTierCounts() {
        return tierCounts(oneTiers);
    }

    /** 当前 stack 档分布。 */
    public Map<Integer, Integer> stackTierCounts() {
        return tierCounts(stackTiers);
    }

    /** 一行中文统计（给 {@code /gameplay status} / {@code bingo status} / 启动日志）。 */
    public String statsLine() {
        return "one 档 easy " + count(oneTierCounts(), EASY) + "/medium " + count(oneTierCounts(), MEDIUM)
                + "/hard " + count(oneTierCounts(), HARD) + "/impossible " + count(oneTierCounts(), IMPOSSIBLE)
                + "；stack 档 " + count(stackTierCounts(), EASY) + "/" + count(stackTierCounts(), MEDIUM)
                + "/" + count(stackTierCounts(), HARD) + "/" + count(stackTierCounts(), IMPOSSIBLE)
                + "（" + size() + " 个 active 池物品）";
    }

    /** {@code /gameplay bingo status} 一行的简短摘要；资源不可用时返回降级说明。 */
    public static String statusSuffix() {
        ItemDifficulty difficulty = get();
        if (difficulty == null) {
            return "（M41 评级资源不可用：随机池保持 0.9.31 全池行为）";
        }
        return "（M41 评级已加载：" + difficulty.statsLine() + "）";
    }

    // ----------------------------------------------------------------------------------
    // 资源加载
    // ----------------------------------------------------------------------------------

    static ItemDifficulty load() {
        JsonObject root = readJson();
        if (root == null) {
            return null;
        }
        JsonObject items = root.getAsJsonObject("items");
        if (items == null || items.isEmpty()) {
            return null;
        }
        Map<String, Integer> one = new LinkedHashMap<>();
        Map<String, Integer> stack = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : items.entrySet()) {
            JsonElement value = entry.getValue();
            if (value == null || !value.isJsonObject()) {
                continue;
            }
            JsonObject rating = value.getAsJsonObject();
            int oneTier = clampTier(rating.has("one") ? rating.get("one").getAsInt() : DEFAULT_TIER);
            int stackTier = clampTier(
                    rating.has("stack") ? rating.get("stack").getAsInt() : DEFAULT_TIER);
            one.put(entry.getKey(), oneTier);
            stack.put(entry.getKey(), stackTier);
        }
        if (one.isEmpty()) {
            return null;
        }
        Set<String> activePool = new LinkedHashSet<>();
        JsonElement poolElement = root.get("activePool");
        if (poolElement != null && poolElement.isJsonArray()) {
            for (JsonElement element : poolElement.getAsJsonArray()) {
                if (element != null && element.isJsonPrimitive()) {
                    activePool.add(element.getAsString());
                }
            }
        }
        return new ItemDifficulty(one, stack, activePool, one.size());
    }

    private static JsonObject readJson() {
        try (InputStream stream = ItemDifficulty.class.getClassLoader()
                .getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                if (!warnedFailure) {
                    warnedFailure = true;
                    LOG.warn("[gameplay] 找不到 M41 评级资源 {}（随机池保持 0.9.31 全池行为）", RESOURCE);
                }
                return null;
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                JsonElement element = JsonParser.parseReader(reader);
                return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 解析 M41 评级资源 {} 失败: {}", RESOURCE, t.toString());
            return null;
        }
    }

    private int tierOf(Map<String, Integer> table, String itemId, String kind) {
        if (itemId != null) {
            Integer tier = table.get(itemId);
            if (tier != null) {
                return tier;
            }
        }
        if (!warnedMissing) {
            warnedMissing = true;
            LOG.warn("[gameplay] M41 评级里查不到物品（{} 档），按默认 one=1/stack=1 处理（只警告一次）：{}",
                    kind, itemId);
        }
        missingQueries++;
        return DEFAULT_TIER;
    }

    private static int clampTier(int tier) {
        return Math.max(EASY, Math.min(IMPOSSIBLE, tier));
    }

    private static Map<Integer, Integer> tierCounts(Map<String, Integer> table) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int tier = EASY; tier <= IMPOSSIBLE; tier++) {
            counts.put(tier, 0);
        }
        for (Integer tier : table.values()) {
            counts.merge(tier, 1, Integer::sum);
        }
        return counts;
    }

    private static int count(Map<Integer, Integer> counts, int tier) {
        return counts.getOrDefault(tier, 0);
    }

    /** 测试用：复位懒加载状态（每个 JVM 里也只在测试里用）。 */
    static void resetForTest() {
        attempted = false;
        instance = null;
        warnedFailure = false;
        warnedMissing = false;
        missingQueries = 0;
    }

    /** 测试用：直接构造一个评级表（跳过资源加载）。 */
    static ItemDifficulty forTest(Map<String, Integer> one, Map<String, Integer> stack,
            Set<String> activePool) {
        return new ItemDifficulty(one, stack, activePool == null ? Set.of() : activePool,
                one.size());
    }

    /** 测试用：缺失评级查询次数。 */
    static long missingQueriesForTest() {
        return missingQueries;
    }

    /** 测试用：一个空评级表（所有 id 都会走默认 easy）。 */
    static ItemDifficulty emptyForTest() {
        return forTest(new HashMap<>(), new HashMap<>(), new LinkedHashSet<>());
    }
}
