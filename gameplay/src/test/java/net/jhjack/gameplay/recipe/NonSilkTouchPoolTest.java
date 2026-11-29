package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * {@code infinity/non_silk_touch_pool.json} 的资源单测（纯 JVM，不加载 Minecraft 注册表）。
 *
 * <p>池的派生公式（0.9.20 起，见资源 {@code note} 与 {@code docs/0.9.20-non-silk-pool.md}）：
 *
 * <pre>
 * 非精准采集池 = 主随机池 tools/item_pool.json 的 1310 项 − 必须精准采集 51 项 = 1259 项
 * </pre>
 *
 * <p>「必须精准采集」的判定：无精准采集时没有任何挖矿掉落 / 合成 / 生物掉落 / 结构箱战利品 / 交易 /
 * 钓鱼来源；剪刀（{@code can_shear}）视为非精准（剪刀 = 2 铁锭）。51 项清单来自
 * {@code tools/audit_batches/silk_required.json} 的 {@code silkRequired}（独立复核
 * {@code silk_required_independent.json} 结论一致，diff = 0）。单测是纯 JVM、读不到 {@code tools/}，
 * 所以把 51 个 id 硬编码在 {@link #SILK_TOUCH_ONLY_IDS}：<b>改池时必须与本类同步</b>。
 *
 * <p>覆盖：
 *
 * <ul>
 *   <li>结构：{@code version=2}、{@code note} 写明派生公式、{@code names} 只引用池内 id；</li>
 *   <li>数量：1200~1310（0.9.20 实际 1259；上限就是主随机池 1310 项），并 >=
 *       {@link DynamicRecipeSampler#MIN_POOL_SIZE}；</li>
 *   <li>id 语法：{@code namespace:path}，字符集符合 Minecraft 的 {@code Identifier} 规则；</li>
 *   <li>不重复；</li>
 *   <li>必须精准采集的 51 项不在池里；</li>
 *   <li>剪刀（{@code can_shear}）专属类别（14 种树叶 + 发光地衣/下界苗/灌木/矮枯草）在池里；</li>
 *   <li>常见锚点（石头/玻璃/圆石/沙子/海晶灯/雪块/黏土块/萤石等）在池里——
 *       它们只是「方块挖掘需要精准采集」，但烧炼/合成/交易可得，所以算非精准。</li>
 * </ul>
 *
 * <p>物品是否在 26.3 注册表里存在，由 {@link DynamicRecipePool} 在服务端加载时校验（不存在会跳过并
 * WARN 一次）；主随机池 {@code tools/item_pool.json} 生成时也用 {@code javap} 的 {@code Items} 字段表
 * 核对过；e2e 的 {@code /gameplay recipe test} 会进一步证明材料真的能参与合成。
 */
class NonSilkTouchPoolTest {

    private static final String RESOURCE = "infinity/non_silk_touch_pool.json";

    /** Minecraft Identifier 的命名空间/路径字符集（26.3 仍是同一套规则）。 */
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_./-]+");
    private static final Pattern FULL_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /**
     * 必须精准采集（无精准采集时没有任何来源）的 51 项：池里绝不能出现。
     *
     * <p>派生自 {@code tools/audit_batches/silk_required.json} 的 {@code silkRequired}（主审 51 项；
     * {@code silk_required_independent.json} 独立复核同样 51 项、diff = 0）。分组：矿石 16、珊瑚 20、
     * 紫水晶 4、蘑菇 3、草方块/菌丝/冰 3、幽匿 2、其它 3。
     */
    private static final List<String> SILK_TOUCH_ONLY_IDS = List.of(
            "minecraft:amethyst_cluster",
            "minecraft:bee_nest",
            "minecraft:brain_coral",
            "minecraft:brain_coral_fan",
            "minecraft:brown_mushroom_block",
            "minecraft:bubble_coral",
            "minecraft:bubble_coral_fan",
            "minecraft:coal_ore",
            "minecraft:dead_brain_coral",
            "minecraft:dead_brain_coral_fan",
            "minecraft:dead_bubble_coral",
            "minecraft:dead_bubble_coral_fan",
            "minecraft:dead_fire_coral",
            "minecraft:dead_fire_coral_fan",
            "minecraft:dead_horn_coral",
            "minecraft:dead_horn_coral_fan",
            "minecraft:dead_tube_coral",
            "minecraft:dead_tube_coral_fan",
            "minecraft:deepslate_coal_ore",
            "minecraft:deepslate_diamond_ore",
            "minecraft:deepslate_emerald_ore",
            "minecraft:deepslate_gold_ore",
            "minecraft:deepslate_iron_ore",
            "minecraft:deepslate_lapis_ore",
            "minecraft:deepslate_redstone_ore",
            "minecraft:diamond_ore",
            "minecraft:emerald_ore",
            "minecraft:fire_coral",
            "minecraft:fire_coral_fan",
            "minecraft:gold_ore",
            "minecraft:grass_block",
            "minecraft:horn_coral",
            "minecraft:horn_coral_fan",
            "minecraft:ice",
            "minecraft:iron_ore",
            "minecraft:lapis_ore",
            "minecraft:large_amethyst_bud",
            "minecraft:medium_amethyst_bud",
            "minecraft:mushroom_stem",
            "minecraft:mycelium",
            "minecraft:nether_gold_ore",
            "minecraft:nether_quartz_ore",
            "minecraft:red_mushroom_block",
            "minecraft:redstone_ore",
            "minecraft:sculk_shrieker",
            "minecraft:sculk_vein",
            "minecraft:small_amethyst_bud",
            "minecraft:tube_coral",
            "minecraft:tube_coral_fan",
            "minecraft:turtle_egg",
            "minecraft:warped_nylium");

    /**
     * 剪刀（{@code can_shear}）专属、但<b>不算</b>精准采集的物品：必须在池里。
     *
     * <p>14 种树叶的掉落表是 {@code any_of(tool/can_shear, tool/can_silk_touch)}，剪刀 = 2 铁锭即得；
     * 发光地衣 / 下界苗 / 灌木 / 矮枯草同理（剪刀分支掉自身）。
     */
    private static final List<String> SHEAR_OBTAINABLE_IDS = List.of(
            "minecraft:acacia_leaves",
            "minecraft:azalea_leaves",
            "minecraft:birch_leaves",
            "minecraft:cherry_leaves",
            "minecraft:dark_oak_leaves",
            "minecraft:flowering_azalea_leaves",
            "minecraft:jungle_leaves",
            "minecraft:mangrove_leaves",
            "minecraft:oak_leaves",
            "minecraft:orange_poplar_leaves",
            "minecraft:pale_oak_leaves",
            "minecraft:red_poplar_leaves",
            "minecraft:spruce_leaves",
            "minecraft:yellow_poplar_leaves",
            "minecraft:glow_lichen",
            "minecraft:nether_sprouts",
            "minecraft:bush",
            "minecraft:short_dry_grass");

    private static JsonObject loadRoot() throws Exception {
        try (InputStream in = NonSilkTouchPoolTest.class.getClassLoader()
                .getResourceAsStream(RESOURCE)) {
            assertNotNull(in, "打包资源里应该有 " + RESOURCE);
            JsonElement root = JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            assertTrue(root.isJsonObject(), "池文件应该是 JSON 对象");
            return root.getAsJsonObject();
        }
    }

    private static List<String> loadItems(JsonObject root) {
        assertTrue(root.has("items"), "应该有 items 数组");
        JsonArray array = root.getAsJsonArray("items");
        List<String> items = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            items.add(element.getAsString());
        }
        return items;
    }

    private static Map<String, String> loadNames(JsonObject root) {
        assertTrue(root.has("names"), "应该有 names 中文名表");
        Map<String, String> names = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("names").entrySet()) {
            names.put(entry.getKey(), entry.getValue().getAsString());
        }
        return names;
    }

    @Test
    void structureAndVersion() throws Exception {
        JsonObject root = loadRoot();
        assertEquals(2, root.get("version").getAsInt(),
                "池结构版本应为 2（v2 = 从主随机池差分派生，见资源 note）");
        String note = root.get("note").getAsString();
        assertFalse(note.isBlank(), "note 应说明筛选依据与派生公式");
        assertTrue(note.contains("1259"), "note 应写明派生结果 1259 项");
        assertTrue(note.contains("51"), "note 应写明排除的 51 项必须精准采集物品");
        assertTrue(note.contains("silkRequired"), "note 应点名生成来源 silkRequired");
    }

    @Test
    void poolSizeIsInRequestedRange() throws Exception {
        int size = loadItems(loadRoot()).size();
        // 派生公式：主随机池 1310 − 必须精准采集 51 = 1259；用区间断言，给版本演进留余量。
        assertTrue(size >= 1200, "池至少 1200 项（派生值 1259，实得 " + size + "）");
        assertTrue(size <= 1310, "池不能超过主随机池 1310 项（实得 " + size + "）");
        // 动态配方需要同时抽书 3~5 + 瓶 1~3 且互不重复，池必须 >= 8。
        assertTrue(size >= DynamicRecipeSampler.MIN_POOL_SIZE,
                "池必须 >= DynamicRecipeSampler.MIN_POOL_SIZE（实得 " + size + "）");
    }

    @Test
    void allIdsAreSyntacticallyValid() throws Exception {
        for (String id : loadItems(loadRoot())) {
            assertTrue(FULL_ID.matcher(id).matches(), "非法 id 语法：" + id);
            int colon = id.indexOf(':');
            String namespace = id.substring(0, colon);
            String path = id.substring(colon + 1);
            assertTrue(NAMESPACE.matcher(namespace).matches(), "非法命名空间：" + id);
            assertTrue(PATH.matcher(path).matches(), "非法 path：" + id);
            assertTrue(id.length() > 1 + 1 + 1, "id 太短：" + id);
        }
    }

    @Test
    void idsAreUnique() throws Exception {
        List<String> items = loadItems(loadRoot());
        Set<String> unique = new HashSet<>(items);
        assertEquals(items.size(), unique.size(), "池里 id 不应重复");
    }

    @Test
    void namesOnlyReferencePoolItems() throws Exception {
        List<String> items = loadItems(loadRoot());
        Set<String> itemSet = new HashSet<>(items);
        Map<String, String> names = loadNames(loadRoot());
        assertFalse(names.isEmpty(), "names 不应为空（旧池的中文名应尽量保留）");
        assertTrue(names.size() >= 90,
                "旧池 96 项里的中文名应基本保留（只去掉已不在池里的 id；实得 " + names.size() + "）");
        for (Map.Entry<String, String> entry : names.entrySet()) {
            assertTrue(itemSet.contains(entry.getKey()),
                    "names 里有不在池里的 id（陈旧条目）：" + entry.getKey());
            String name = entry.getValue();
            assertFalse(name.isBlank(), "中文名为空：" + entry.getKey());
            // 中文名里混进英文 id 说明 names 没填对（允许「红砖」「线」这种纯中文）。
            assertFalse(name.contains(":"), "中文名不应带 id：" + entry.getKey() + " -> " + name);
        }
        // 没填中文名的物品由 DynamicRecipePool.displayName 回退短 id（不读客户端语言包），
        // 所以这里不强制 100% 覆盖，只要求保留下来的名字没写错。
        assertEquals("石头", names.get("minecraft:stone"));
        assertEquals("玻璃", names.get("minecraft:glass"));
        assertEquals("圆石", names.get("minecraft:cobblestone"));
    }

    @Test
    void silkTouchOnlyItemsAreExcluded() throws Exception {
        assertEquals(51, SILK_TOUCH_ONLY_IDS.size(),
                "必须精准采集清单应为 51 项（docs/0.9.20-silk-required-audit.md / verify）");
        Set<String> items = new HashSet<>(loadItems(loadRoot()));
        for (String forbidden : SILK_TOUCH_ONLY_IDS) {
            assertFalse(items.contains(forbidden), "池里不应包含只能精准采集的物品：" + forbidden);
        }
        // 剪刀(can_shear) 专属类别不算精准采集（剪刀 = 2 铁锭），必须保留在池里。
        for (String shearOnly : SHEAR_OBTAINABLE_IDS) {
            assertTrue(items.contains(shearOnly), "剪刀可得的物品应保留在池里：" + shearOnly);
        }
    }

    @Test
    void commonAnchorsArePresent() throws Exception {
        List<String> items = new ArrayList<>(loadItems(loadRoot()));
        items.sort(Comparator.naturalOrder());
        for (String anchor : List.of(
                "minecraft:cobblestone",
                "minecraft:stone",
                "minecraft:dirt",
                "minecraft:sand",
                "minecraft:gravel",
                "minecraft:oak_log",
                "minecraft:coal",
                "minecraft:iron_ingot",
                "minecraft:clay_ball",
                "minecraft:brick",
                "minecraft:glass",
                "minecraft:glass_pane",
                // 下面这些方块「挖掘需要精准采集」，但烧炼/合成/交易/结构箱可得 → 非精准：
                "minecraft:sea_lantern",
                "minecraft:snow_block",
                "minecraft:clay",
                "minecraft:glowstone",
                "minecraft:melon",
                "minecraft:pumpkin",
                "minecraft:bookshelf")) {
            assertTrue(items.contains(anchor), "常见锚点缺失：" + anchor);
        }
    }
}
