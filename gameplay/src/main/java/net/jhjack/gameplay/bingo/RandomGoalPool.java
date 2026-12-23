package net.jhjack.gameplay.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 「真正随机化」复合目标的<b>物品池</b>（0.7.0）。
 *
 * <h2>需求</h2>
 *
 * <p>卡面里有些复合目标（{@code all_of}/{@code some_of}/{@code one_of}）的成员是**写死在 JSON** 的
 * （整套钻石护甲、整套下界合金工具、染色玻璃……），它们<b>保持不变</b>；另一类“真正随机化”的
 * 复合目标则不该有固定成员，而是：
 *
 * <ol>
 *   <li>从 {@code infinity_all_items} 的 <b>1304 个生存可获得物品</b>里随机抽<b>第一个</b>物品；</li>
 *   <li>后续物品<b>优先</b>从“与第一个物品 tag 类似”的<b>家族</b>里抽（例如第一个抽到缠根泥土，
 *       接下来更可能是泥土/砂土/草方块/菌丝/灰化土这一族）。</li>
 * </ol>
 *
 * <p>“相似”由预计算的家族表给出：{@code tools/gen_item_families.py} 用 26.3 原版 block/item 标签
 * （成员数 2..12 的小标签，另加物品 id 分词得到的 token 家族兜底）为每个物品算出 ≤16 个“同类”物品，
 * 写进 {@code src/main/resources/infinity/item_families.json}。运行期不查标签（26.3 没有便宜的反查），
 * 只做一次查表。
 *
 * <h2>随机与确定性</h2>
 *
 * <p>随机数由卡种子派生（由调用方传入 {@link Random}），同一张卡的结果固定；relay 换卡种子 → 每轮不同。
 * 每次“抽下一个”都有 {@code escapeProbability} 的概率跳过家族、直接从全池抽，保证长序列也有变化。
 *
 * <p><b>降级</b>：资源缺失/解析失败时 {@link #get()} 返回 {@code null}，调用方保持 JSON 静态成员集合，
 * 只 WARN 一次。
 */
public final class RandomGoalPool {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 资源：物品家族表（generator 生成）。 */
    static final String FAMILIES_RESOURCE = "infinity/item_families.json";

    /** 资源：随机目标元数据（id + 类型 + K 区间）。 */
    static final String GOALS_RESOURCE = "infinity/random_goals.json";

    /** 单次最多抽几个成员（与家族表上限对齐，避免无意义的大 K）。 */
    public static final int MAX_K = 16;

    private static volatile RandomGoalPool instance;
    private static volatile boolean attempted;
    private static boolean warned;

    private final List<String> pool;
    private final int[][] familyPools;
    private final int[] itemFamily;
    private final Map<String, Spec> specs;

    /** M41：按评级过滤的成员池视图（懒建，不可变）。 */
    private volatile KindView allOfView;
    private volatile KindView oneOfView;
    private volatile KindView someOfView;
    private boolean oneOfFallbackWarned;

    /** 一个“真正随机化”复合目标的元数据。 */
    public record Spec(String id, String kind, int kMin, int kMax) {}

    private RandomGoalPool(List<String> pool, int[][] familyPools, int[] itemFamily,
            Map<String, Spec> specs) {
        this.pool = pool;
        this.familyPools = familyPools;
        this.itemFamily = itemFamily;
        this.specs = specs;
    }

    /** 懒加载；资源缺失/解析失败返回 {@code null}（只 WARN 一次）。 */
    public static RandomGoalPool get() {
        if (attempted) {
            return instance;
        }
        attempted = true;
        try {
            instance = load();
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.warn("[gameplay] 读取随机目标池失败（随机复合目标保持 JSON 静态成员）: {}", t.toString());
            }
            instance = null;
        }
        return instance;
    }

    /** 当前池里的物品数（0 = 不可用）。 */
    public int poolSize() {
        return pool.size();
    }

    /** 该 objective id 是否是“真正随机化”的目标。 */
    public boolean isRandomGoal(String objectiveId) {
        return spec(objectiveId) != null;
    }

    /** 该 target 的元数据；不是随机目标返回 {@code null}。 */
    public Spec spec(String objectiveId) {
        if (objectiveId == null) return null;
        if (objectiveId.endsWith("_extra0") || objectiveId.endsWith("_extra1")) {
            objectiveId = objectiveId.substring(0, objectiveId.length() - 7);
        }
        return specs.get(objectiveId);
    }

    /** 随机目标总数（给 /gameplay status 展示）。 */
    public int randomGoalCount() {
        return specs.size();
    }

    /**
     * 按家族亲和性抽 {@code k} 个物品（第一个均匀抽，后续优先同家族）。
     *
     * @param k     要抽的个数（会被夹到 1..min(pool, {@link #MAX_K})）
     * @param random 卡种子派生的随机数
     * @param escapeProbability 每一步“跳家族、直接全池抽”的概率（0..1）
     */
    public List<String> select(int k, Random random, double escapeProbability) {
        return select(pool, familyPools, itemFamily, itemFamily, k, random, escapeProbability);
    }

    /**
     * M41：按复合目标种类选择<b>评级过滤后的成员池</b>再抽（仍保持家族亲和性）。
     *
     * <ul>
     *   <li>{@code all_of}：只从「获得 1 个」≤ medium(2) 的物品里抽；</li>
     *   <li>{@code one_of}：只从「获得 1 个」= hard(3) 的物品里抽；hard 池为空时回退到
     *       ≤ medium 并 WARN 一次（保证目标仍可生成）；</li>
     *   <li>{@code some_of} / 其它：不按评级过滤（some_of 的新语义由
     *       {@link CompositeGoalRandomizer} 单独处理）。</li>
     * </ul>
     */
    public List<String> selectForKind(String kind, int k, Random random, double escapeProbability) {
        if (CompositeGoalRandomizer.KIND_ALL_OF.equals(kind)) {
            KindView view = allOfView();
            if (!view.pool().isEmpty()) {
                return select(view.pool(), view.families(), view.itemFamily(), view.itemFamily(),
                        k, random, escapeProbability);
            }
        } else if (CompositeGoalRandomizer.KIND_ONE_OF.equals(kind)) {
            KindView view = oneOfView();
            if (view.pool().isEmpty()) {
                if (!oneOfFallbackWarned) {
                    oneOfFallbackWarned = true;
                    LOG.warn("[gameplay] M41：one_of 的 hard 物品池为空，回退到 ≤medium 池");
                }
                view = allOfView();
            }
            if (!view.pool().isEmpty()) {
                int wanted = Math.min(k, view.pool().size());
                return select(view.pool(), view.families(), view.itemFamily(), view.itemFamily(),
                        wanted, random, escapeProbability);
            }
        } else if (CompositeGoalRandomizer.KIND_SOME_OF.equals(kind)) {
            // M41：some_of 先抽 p 种候选，再要求获得其中 n~m 种；候选池排除 impossible(4)。
            KindView view = someOfView();
            if (!view.pool().isEmpty()) {
                int wanted = Math.min(k, view.pool().size());
                return select(view.pool(), view.families(), view.itemFamily(), view.itemFamily(),
                        wanted, random, escapeProbability);
            }
        }
        return select(k, random, escapeProbability);
    }

    /** M41：按谓词过滤出的成员池视图（纯函数可单测）。 */
    public record KindView(List<String> pool, int[][] families, int[] itemFamily) {}

    /**
     * 纯函数：把「物品池 + 家族索引 + 物品→家族」按 {@code allowed} 过滤成一个新视图。
     *
     * <p>过滤后家族池里的下标全部重映射到新池；没有可用成员的家族保留为空数组，
     * 与 {@link #select} 的空家族行为一致。
     */
    public static KindView filterView(List<String> pool, int[][] families, int[] itemFamily,
            java.util.function.Predicate<String> allowed) {
        List<String> newPool = new ArrayList<>();
        Map<Integer, Integer> remap = new HashMap<>();
        for (int i = 0; i < pool.size(); i++) {
            if (allowed.test(pool.get(i))) {
                remap.put(i, newPool.size());
                newPool.add(pool.get(i));
            }
        }
        int[][] newFamilies = new int[families.length][];
        for (int f = 0; f < families.length; f++) {
            List<Integer> members = new ArrayList<>();
            for (int oldIndex : families[f]) {
                Integer newIndex = remap.get(oldIndex);
                if (newIndex != null) {
                    members.add(newIndex);
                }
            }
            newFamilies[f] = new int[members.size()];
            for (int j = 0; j < members.size(); j++) {
                newFamilies[f][j] = members.get(j);
            }
        }
        int[] newItemFamily = new int[newPool.size()];
        java.util.Arrays.fill(newItemFamily, -1);
        for (Map.Entry<Integer, Integer> entry : remap.entrySet()) {
            int oldIndex = entry.getKey();
            int newIndex = entry.getValue();
            newItemFamily[newIndex] = oldIndex < itemFamily.length ? itemFamily[oldIndex] : -1;
        }
        return new KindView(List.copyOf(newPool), newFamilies, newItemFamily);
    }

    /** {@code all_of} 成员池：1 个评级 ≤ medium。 */
    private KindView allOfView() {
        KindView view = allOfView;
        if (view == null) {
            ItemDifficulty difficulty = ItemDifficulty.get();
            if (difficulty == null) {
                view = filterView(pool, familyPools, itemFamily, id -> true);
            } else {
                view = filterView(pool, familyPools, itemFamily,
                        id -> difficulty.one(id) <= ItemDifficulty.MEDIUM);
            }
            allOfView = view;
        }
        return view;
    }

    /** {@code one_of} 成员池：1 个评级 == hard。 */
    private KindView oneOfView() {
        KindView view = oneOfView;
        if (view == null) {
            ItemDifficulty difficulty = ItemDifficulty.get();
            if (difficulty == null) {
                view = filterView(pool, familyPools, itemFamily, id -> true);
            } else {
                view = filterView(pool, familyPools, itemFamily,
                        id -> difficulty.one(id) == ItemDifficulty.HARD);
            }
            oneOfView = view;
        }
        return view;
    }

    /** {@code some_of} 成员池：排除「1 个=impossible(4)」（5 分钟不可完成）。 */
    private KindView someOfView() {
        KindView view = someOfView;
        if (view == null) {
            ItemDifficulty difficulty = ItemDifficulty.get();
            if (difficulty == null) {
                view = filterView(pool, familyPools, itemFamily, id -> true);
            } else {
                view = filterView(pool, familyPools, itemFamily,
                        id -> difficulty.one(id) <= ItemDifficulty.HARD);
            }
            someOfView = view;
        }
        return view;
    }

    /**
     * 纯函数版本（可单测）：给定池、家族表、物品→家族映射，按“第一件均匀 + 后续优先同家族”抽 k 件。
     *
     * @param pool     物品 id 表
     * @param families 家族池（下标指向 {@code pool}）
     * @param itemFamily 物品下标 → 家族下标
     * @param unused   兼容重载占位（与 {@code itemFamily} 相同，保留签名便于测试）
     */
    public static List<String> select(List<String> pool, int[][] families, int[] itemFamily,
            int[] unused, int k, Random random, double escapeProbability) {
        List<String> result = new ArrayList<>();
        if (pool == null || pool.isEmpty() || random == null) {
            return result;
        }
        int n = pool.size();
        int wanted = Math.max(1, Math.min(Math.min(MAX_K, n), k));
        boolean[] used = new boolean[n];

        int first = random.nextInt(n);
        used[first] = true;
        result.add(pool.get(first));
        if (result.size() >= wanted) {
            return result;
        }
        int familyIndex = itemFamily != null && first < itemFamily.length
                ? itemFamily[first] : -1;
        int[] family = familyIndex >= 0 && familyIndex < families.length
                ? families[familyIndex] : new int[0];

        // 家族里的可用成员（随机摇摆取，不重复）。
        List<Integer> available = new ArrayList<>();
        for (int idx : family) {
            if (idx >= 0 && idx < n && !used[idx]) {
                available.add(idx);
            }
        }
        double escape = Math.max(0.0, Math.min(1.0, escapeProbability));

        while (result.size() < wanted) {
            boolean takeFromFamily = !available.isEmpty()
                    && random.nextDouble() >= escape;
            if (takeFromFamily) {
                int pos = random.nextInt(available.size());
                int idx = available.remove(pos);
                used[idx] = true;
                result.add(pool.get(idx));
                continue;
            }
            // 全池抽（尽量避开已用；池很大，失败次数可忽略）。
            int attempt = 0;
            while (attempt++ < n * 8) {
                int idx = random.nextInt(n);
                if (!used[idx]) {
                    used[idx] = true;
                    result.add(pool.get(idx));
                    break;
                }
            }
            if (attempt >= n * 8) {
                break;
            }
        }
        return result;
    }

    // ---------------------------------------------------------------------------------
    // 资源加载
    // ---------------------------------------------------------------------------------

    static RandomGoalPool load() {
        JsonObject families = readJson(FAMILIES_RESOURCE);
        JsonObject goals = readJson(GOALS_RESOURCE);
        if (families == null || goals == null) {
            return null;
        }
        List<String> pool = new ArrayList<>();
        for (JsonElement element : families.getAsJsonArray("pool")) {
            pool.add(element.getAsString());
        }
        if (pool.isEmpty()) {
            return null;
        }
        JsonArray familyArray = families.getAsJsonArray("familyPools");
        int[][] familyPools = new int[familyArray.size()][];
        for (int i = 0; i < familyArray.size(); i++) {
            JsonArray members = familyArray.get(i).getAsJsonArray();
            int[] indices = new int[members.size()];
            boolean valid = true;
            for (int j = 0; j < members.size(); j++) {
                indices[j] = members.get(j).getAsInt();
                if (indices[j] < 0 || indices[j] >= pool.size()) {
                    valid = false;
                }
            }
            familyPools[i] = valid ? indices : new int[0];
        }
        JsonObject itemFamilyJson = families.getAsJsonObject("itemFamily");
        int[] itemFamily = new int[pool.size()];
        java.util.Arrays.fill(itemFamily, -1);
        Map<String, Integer> poolIndex = new HashMap<>();
        for (int i = 0; i < pool.size(); i++) {
            poolIndex.put(pool.get(i), i);
        }
        for (Map.Entry<String, JsonElement> entry : itemFamilyJson.entrySet()) {
            Integer index = poolIndex.get(entry.getKey());
            if (index != null) {
                itemFamily[index] = entry.getValue().getAsInt();
            }
        }
        Map<String, Spec> specs = new HashMap<>();
        for (JsonElement element : goals.getAsJsonArray("goals")) {
            JsonObject goal = element.getAsJsonObject();
            String id = goal.get("id").getAsString();
            String kind = goal.get("kind").getAsString();
            int kMin = goal.get("kMin").getAsInt();
            int kMax = goal.get("kMax").getAsInt();
            specs.put(id, new Spec(id, kind, kMin, kMax));
        }
        return new RandomGoalPool(pool, familyPools, itemFamily, specs);
    }

    private static JsonObject readJson(String resource) {
        try (InputStream stream = RandomGoalPool.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                LOG.debug("[gameplay] 找不到资源 {}", resource);
                return null;
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                JsonElement element = JsonParser.parseReader(reader);
                return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 解析资源 {} 失败: {}", resource, t.toString());
            return null;
        }
    }

    /** 测试用：直接构造一个池（跳过资源加载）。 */
    static RandomGoalPool forTest(List<String> pool, int[][] familyPools, int[] itemFamily,
            Map<String, Spec> specs) {
        return new RandomGoalPool(pool, familyPools, itemFamily, specs);
    }

    /** 测试用：把 ids 转成 Set（去重）。 */
    public static Set<String> asSet(List<String> ids) {
        return new LinkedHashSet<>(ids);
    }

    /** 测试用：复位懒加载状态。 */
    static void resetForTest() {
        attempted = false;
        instance = null;
        warned = false;
    }
}
