package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 0.9.30 生物头颅「从 D 随机池移出 + one_of_mob_head（6 选 1，任意 1 个即完成）」的生成结果回归测试。
 *
 * <p>直接读打包进 jar 的数据包资源（{@code src/main/resources} 在 test runtime classpath 上），
 * 不只是信任生成器的自检输出：<b>生成出的 JSON + 单测双重确认</b>。
 *
 * <ul>
 *   <li>{@code one_of_mob_head.json}：{@code type=one_of}、成员正好是 6 个头、且没有 min/max
 *       （Bingo 的 {@code ObjectiveData.OneOf} 默认 min=1 / max=Integer.MAX_VALUE，任意 1 个即完成）；</li>
 *   <li>{@code infinity_all_items.tierlist.json}：D 档 1304 项且不含任何头颅（卡面 D 随机池不再出单品头颅）；</li>
 *   <li>{@code infinity_extra_goals.tierlist.json}：B 档 13 项且含 {@code infinity_bingo:one_of_mob_head}；</li>
 *   <li>{@code infinity_all_blocks.tierlist.json}：历史快照，故意保持 719 项（含头颅），不被当前 filter 使用；</li>
 *   <li>{@code infinity/singleton_items.json}：头颅掉出「强制数量 1」列表（16 到 10 项）；</li>
 *   <li>{@code infinity/item_families.json}：运行期 {@link RandomGoalPool} 的池 1304 项且不含头颅，
 *       且 {@code one_of_mob_head} 不在 random_goals 里（{@link CompositeGoalRandomizer} 不会把它改成集齐 K 个）。</li>
 * </ul>
 */
class MobHeadOneOfTest {

    /** 0.9.30 移出随机池的 6 个生物头颅（与 tools/gen_item_pool.py 的 MOB_HEAD_IDS 一致）。 */
    private static final List<String> MOB_HEADS = List.of(
            "minecraft:creeper_head",
            "minecraft:dragon_head",
            "minecraft:piglin_head",
            "minecraft:skeleton_skull",
            "minecraft:wither_skeleton_skull",
            "minecraft:zombie_head");

    private static final String OBJECTIVE_DIR =
            "data/infinity_bingo/yet-another-minecraft-bingo/objectives/";
    private static final String TIERLIST_DIR =
            "data/infinity_bingo/yet-another-minecraft-bingo/tierlists/";

    private static JsonElement readJson(String resourcePath) throws IOException {
        try (InputStream in = MobHeadOneOfTest.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            assertNotNull(in, "缺少打包资源：" + resourcePath);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private static JsonObject readObject(String resourcePath) throws IOException {
        return readJson(resourcePath).getAsJsonObject();
    }

    private static List<String> strings(JsonArray array) {
        List<String> values = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            values.add(element.getAsString());
        }
        return values;
    }

    // ---------------------------------------------------------------------------------
    // 1) one_of_mob_head 目标本身：6 选 1、任意 1 个即完成
    // ---------------------------------------------------------------------------------

    @Test
    void oneOfMobHeadObjectiveIsSixWayAnyOne() throws IOException {
        JsonObject objective = readObject(OBJECTIVE_DIR + "one_of_mob_head.json");

        assertEquals("one_of", objective.get("type").getAsString(),
                "one_of_mob_head 必须是 one_of（任意 1 个），不能是 all_of/some_of");
        assertFalse(objective.has("min"),
                "one_of 不应写 min：Bingo 的 OneOf 默认 min=1（任意 1 个即完成）");
        assertFalse(objective.has("max"),
                "one_of 不应写 max：Bingo 的 OneOf 默认 max=Integer.MAX_VALUE");

        JsonArray objectives = objective.getAsJsonArray("objectives");
        List<String> members = strings(objectives);
        assertEquals(6, members.size(), "成员应正好是 6 个生物头颅");
        assertEquals(MOB_HEADS, members, "成员 id 与 0.9.30 约定的 6 个头颅一致");
        assertEquals(6, Set.copyOf(members).size(), "成员不能重复");

        // 卡面图标：爬行者头颅（与 ONE_OF_CATEGORIES 的 icon 一致）。
        JsonObject display = objective.getAsJsonObject("display");
        assertEquals("minecraft:creeper_head", display.get("item").getAsString());
        String name = display.getAsJsonObject("name").get("text").getAsString();
        assertTrue(name.contains("6 选 1"), "卡面标题应写明 6 选 1（实际：" + name + "）");
        String lore = display.getAsJsonArray("lore").toString();
        assertTrue(lore.contains("任意 1 种即判定完成"), "卡面说明应写明任意 1 个即完成");
    }

    // ---------------------------------------------------------------------------------
    // 2) 随机池 / tierlist：头颅全部移出 D 档
    // ---------------------------------------------------------------------------------

    @Test
    void randomPoolTierlistHasNoMobHeads() throws IOException {
        JsonObject allItems = readObject(TIERLIST_DIR + "infinity_all_items.tierlist.json");
        List<String> d = strings(allItems.getAsJsonArray("D"));

        assertEquals(1304, d.size(), "infinity_all_items D 档 = 1310 - 6 个生物头颅 = 1304");
        for (String head : MOB_HEADS) {
            assertFalse(d.contains(head), "D 随机池里不应再有头颅：" + head);
        }
        for (String tier : List.of("values", "S", "A", "B", "C", "groups")) {
            assertEquals(0, allItems.getAsJsonArray(tier).size(),
                    tier + " 必须为空（D 全平铺保证均匀抽样）");
        }

        // 历史快照 infinity_all_blocks：故意保持 719 项不动（当前 filter 不引用它，详见
        // tools/gen_infinity_bingo.py 的 BLOCK_TOTAL 注释与 docs/0.9.30-mob-heads-oneof.md）。
        JsonObject allBlocks = readObject(TIERLIST_DIR + "infinity_all_blocks.tierlist.json");
        List<String> blocks = strings(allBlocks.getAsJsonArray("D"));
        assertEquals(719, blocks.size(), "all_blocks 历史快照应保持 719 项");
        assertTrue(blocks.containsAll(MOB_HEADS),
                "all_blocks 历史快照里的头颅按约定保留（不被当前 filter 使用）");
    }

    @Test
    void extraGoalsTierlistPutsOneOfMobHeadInB() throws IOException {
        JsonObject extra = readObject(TIERLIST_DIR + "infinity_extra_goals.tierlist.json");
        List<String> b = strings(extra.getAsJsonArray("B"));

        assertEquals(11, b.size(), "自定义目标 B 档 = 13 删去 2 个全池 collect_any_block_* 后的 11 项");
        assertTrue(b.contains("infinity_bingo:one_of_mob_head"),
                "one_of_mob_head 应按现有 one_of 惯例自动进 B 档（固定复合）");
        assertEquals(15, extra.getAsJsonArray("S").size(), "S 档铜系列 15");
        assertEquals(9, extra.getAsJsonArray("A").size(), "A 档随机池目标 9");
        assertEquals(84, extra.getAsJsonArray("C").size(), "C 档击杀 84");
        assertEquals(0, extra.getAsJsonArray("D").size(), "D 档冗余 many_* 目标已移除");
    }

    @Test
    void singletonItemsDroppedMobHeads() throws IOException {
        JsonObject singleton = readObject("infinity/singleton_items.json");
        List<String> items = strings(singleton.getAsJsonArray("items"));

        assertEquals(10, items.size(), "强制数量 1 的稀缺物品 16 - 6 个头颅 = 10");
        for (String head : MOB_HEADS) {
            assertFalse(items.contains(head),
                    "头颅已不在随机池里，应自然掉出 singleton_items.json：" + head);
        }
    }

    // ---------------------------------------------------------------------------------
    // 3) 运行期随机目标池：1304 项、无头颅、one_of_mob_head 不被改写
    // ---------------------------------------------------------------------------------

    @Test
    void runtimeRandomGoalPoolHasNoMobHeadsAndFixedOneOfIsNotRewritten() throws IOException {
        // 运行时 RandomGoalPool 读的是 infinity/item_families.json 的 pool（= infinity_all_items items）。
        JsonObject families = readObject("infinity/item_families.json");
        List<String> familyPool = strings(families.getAsJsonArray("pool"));
        assertEquals(1304, familyPool.size(), "item_families.json 的池应与 infinity_all_items 一致（1304）");
        for (String head : MOB_HEADS) {
            assertFalse(familyPool.contains(head), "rand_* 随机池里不应再有头颅：" + head);
        }

        // one_of_mob_head 不在 random_goals.json（RandomGoalPool 只会改写 rand_* 系列），
        // 所以 CompositeGoalRandomizer 保持 JSON 原样，仍是「任意 1 个」。
        RandomGoalPool.resetForTest();
        RandomGoalPool pool = RandomGoalPool.get();
        assertNotNull(pool, "infinity/item_families.json + infinity/random_goals.json 应能加载");
        assertEquals(1304, pool.poolSize());
        assertEquals(9, pool.randomGoalCount(), "随机池目标仍只有 rand_* 9 个");
        assertFalse(pool.isRandomGoal("infinity_bingo:one_of_mob_head"),
                "one_of_mob_head 是固定 one_of，不能被 CompositeGoalRandomizer 改写（否则会变集齐 K 个）");
        for (String other : List.of(
                "infinity_bingo:one_of_goat_horn", "infinity_bingo:one_of_explorer_map",
                "infinity_bingo:one_of_music_disc")) {
            assertFalse(pool.isRandomGoal(other), other + " 固定 one_of 不应被改写");
        }
    }
}
