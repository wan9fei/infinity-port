package net.jhjack.gameplay.recipe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.jhjack.gameplay.bingo.ItemDifficulty;
import org.slf4j.Logger;

/**
 * 非精准采集随机池：{@code src/main/resources/infinity/non_silk_touch_pool.json} 的运行期视图。
 *
 * <p>池是<b>主随机池差分派生</b>的（0.9.20 起，资源 {@code version=2}）：{@code tools/item_pool.json}
 * 的 1310 项剔除「必须精准采集」的 51 项 = 1259 项，顺序沿用主随机池。派生公式与 51 项分组见资源
 * {@code note} 和 {@code docs/0.9.20-non-silk-pool.md}。
 *
 * <p>JSON 结构（见资源文件里的 {@code note}）：
 *
 * <pre>{@code
 * { "version": 2, "note": "...", "items": ["minecraft:cobblestone", ...],
 *   "names": { "minecraft:cobblestone": "圆石", ... } }
 * }</pre>
 *
 * <p>加载时用 {@link BuiltInRegistries#ITEM} 解析每个 id：26.3 里不存在/被移除的 id 会被跳过并只 WARN
 * 一次（保证模组在版本演进时不崩），但<b>池顺序</b>保持 JSON 里的顺序，这样同种子抽到同一批材料。
 *
 * <p>中文名优先取 JSON 的 {@code names}；缺失时退回注册名短 id（不会用客户端语言包，
 * 保证服务端广播出去的中文名稳定、不受客户端语言影响）。
 */
public final class DynamicRecipePool {

    /** 资源路径（相对 jar 根）。 */
    public static final String RESOURCE_PATH = "/infinity/non_silk_touch_pool.json";

    private final List<Item> items;
    private final List<String> ids;
    private final Map<String, String> chineseNames;
    private final int declaredCount;

    private DynamicRecipePool(List<Item> items, List<String> ids, Map<String, String> chineseNames,
                              int declaredCount) {
        this.items = List.copyOf(items);
        this.ids = List.copyOf(ids);
        this.chineseNames = Map.copyOf(chineseNames);
        this.declaredCount = declaredCount;
    }

    /**
     * 读取并解析池。
     *
     * @return 池；资源缺失/解析失败返回 {@code null}（调用方应禁用动态配方并 WARN）
     */
    public static DynamicRecipePool load(Logger log) {
        try (InputStream in = DynamicRecipePool.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                log.warn("[gameplay] 找不到非精准采集池资源 {}，动态配方禁用", RESOURCE_PATH);
                return null;
            }
            JsonElement root = JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                log.warn("[gameplay] 非精准采集池格式不对（不是 JSON 对象），动态配方禁用");
                return null;
            }
            JsonObject object = root.getAsJsonObject();
            JsonArray itemArray = object.has("items") ? object.getAsJsonArray("items") : new JsonArray();
            Map<String, String> names = new LinkedHashMap<>();
            if (object.has("names") && object.get("names").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject("names").entrySet()) {
                    names.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
            List<Item> resolved = new ArrayList<>();
            List<String> resolvedIds = new ArrayList<>();
            int invalidSyntax = 0;
            int missing = 0;
            int duplicates = 0;
            int filteredOut = 0;
            for (JsonElement element : itemArray) {
                String rawId = element.getAsString();
                Identifier identifier = Identifier.tryParse(rawId);
                if (identifier == null) {
                    invalidSyntax++;
                    log.warn("[gameplay] 非精准采集池里有非法 id：{}（已跳过）", rawId);
                    continue;
                }
                String canonical = identifier.toString();
                if (resolvedIds.contains(canonical)) {
                    duplicates++;
                    log.warn("[gameplay] 非精准采集池里有重复 id：{}（已跳过）", canonical);
                    continue;
                }
                // 注意：BuiltInRegistries.ITEM 是 DefaultedRegistry，getValue(id) 对未知 id 返回 AIR，
                // 不能只用 getOptional 判存在；先 containsKey 再取。
                if (!BuiltInRegistries.ITEM.containsKey(identifier)) {
                    missing++;
                    log.warn("[gameplay] 非精准采集池里的物品在当前版本不存在：{}（已跳过）", canonical);
                    continue;
                }
                Optional<Item> item = BuiltInRegistries.ITEM.getOptional(identifier);
                if (item.isEmpty()) {
                    missing++;
                    log.warn("[gameplay] 非精准采集池里的物品在当前版本取不到：{}（已跳过）", canonical);
                    continue;
                }
                // M41（2026-11-25 评级表）：动态配方材料只从「获得 1 个」=easy(1) 的物品里抽。
                // 评级资源缺失（get()==null）时不过滤，保持旧行为。
                ItemDifficulty difficulty = ItemDifficulty.get();
                if (difficulty != null && difficulty.one(canonical) != ItemDifficulty.EASY) {
                    filteredOut++;
                    continue;
                }
                resolved.add(item.get());
                resolvedIds.add(canonical);
            }
            if (resolved.size() < DynamicRecipeSampler.MIN_POOL_SIZE) {
                log.warn("[gameplay] 非精准采集池只剩 {} 项（< {}），动态配方禁用",
                        resolved.size(), DynamicRecipeSampler.MIN_POOL_SIZE);
                return null;
            }
            log.info("[gameplay] 非精准采集池已加载：{} 项（声明 {} 项，非法 {}，不存在 {}，重复 {}，"
                            + "M41 评级过滤掉非 easy {}）",
                    resolved.size(), itemArray.size(), invalidSyntax, missing, duplicates, filteredOut);
            return new DynamicRecipePool(resolved, resolvedIds, names, itemArray.size());
        } catch (Throwable t) {
            log.warn("[gameplay] 读取非精准采集池失败，动态配方禁用：{}", t.toString());
            return null;
        }
    }

    /** 池里的物品（保持 JSON 顺序）。 */
    public List<Item> items() {
        return items;
    }

    /** 池里的物品 id（规范形式 {@code namespace:path}，与 {@link #items()} 一一对应）。 */
    public List<String> ids() {
        return ids;
    }

    /** 池大小（实际可用的物品数）。 */
    public int size() {
        return items.size();
    }

    /** JSON 里声明的条目数（含被跳过的非法/不存在条目）。 */
    public int declaredCount() {
        return declaredCount;
    }

    /** 物品的短 id（去掉 {@code minecraft:} 前缀；非 minecraft 命名空间保留全名）。 */
    public String shortId(Item item) {
        Identifier key = BuiltInRegistries.ITEM.getKey(item);
        String full = key.toString();
        return full.startsWith("minecraft:") ? full.substring("minecraft:".length()) : full;
    }

    /** 物品完整 id（{@code namespace:path}）。 */
    public String fullId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /**
     * 展示名：{@code 圆石(cobblestone)}。中文名取池文件里的 {@code names}，
     * 没有就退回短 id（保证服务端广播稳定，不依赖客户端语言）。
     */
    public String displayName(Item item) {
        String fullId = fullId(item);
        String name = chineseNames.get(fullId);
        if (name == null || name.isBlank()) {
            name = shortId(item);
        }
        return name + "(" + shortId(item) + ")";
    }
}
