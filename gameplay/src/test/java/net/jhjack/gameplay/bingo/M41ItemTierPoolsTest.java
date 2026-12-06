package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M41（2026-11-25）：评级分档随机池的纯逻辑单测（不启动服务器、不依赖 Bingo）。
 *
 * <p>覆盖：评级资源加载与缺省、数量上限、all_of/one_of 池过滤后的家族重映射、
 * some_of 的 p / n 边界。
 */
class M41ItemTierPoolsTest {

    @Test
    void difficultyCountCapForHardStackOrImpossibleSingle() {
        // stack 1/2 保持随机；stack 3/4 → 1；one=4（5 分钟单个都不可得）→ 1。
        assertEquals(0, ItemCountRandomizer.difficultyCountCap(1, 1));
        assertEquals(0, ItemCountRandomizer.difficultyCountCap(2, 2));
        assertEquals(1, ItemCountRandomizer.difficultyCountCap(2, 3));
        assertEquals(1, ItemCountRandomizer.difficultyCountCap(1, 4));
        assertEquals(1, ItemCountRandomizer.difficultyCountCap(4, 1));
    }

    @Test
    void ratingResourceLoadsAndDefaultsToEasy() {
        ItemDifficulty.resetForTest();
        ItemDifficulty difficulty = ItemDifficulty.get();
        assertNotNull(difficulty, "infinity/m41_item_ratings.json 应该在测试 classpath 上");
        assertTrue(difficulty.activePoolSize() > 1200,
                "评级资源应覆盖 active 池（实得 " + difficulty.activePoolSize() + "）");
        assertEquals(1, difficulty.one("minecraft:oak_log"));
        assertEquals(1, difficulty.stack("minecraft:dirt"));
        // 5 分钟口径下鸡蛋/下界之星这类不可完成项应被评级为 4。
        assertEquals(4, difficulty.one("minecraft:egg"));
        assertEquals(4, difficulty.stack("minecraft:nether_star"));
        // 缺数据的 id 不致命：按 easy/easy 处理。
        assertEquals(1, difficulty.one("minecraft:not_a_26_3_item"));
        assertEquals(1, difficulty.stack("minecraft:not_a_26_3_item"));
    }

    @Test
    void allOfViewKeepsOnlyUpToMediumAfterFiltering() {
        List<String> pool = List.of("minecraft:acacia_boat", "minecraft:allium",
                "minecraft:amethyst_cluster", "minecraft:armadillo_scute");
        int[][] families = new int[][] {{0}, {1, 2}, {3}};
        int[] itemFamily = new int[] {0, 1, 1, 2};
        ItemDifficulty difficulty = ItemDifficulty.get();
        assertNotNull(difficulty);
        RandomGoalPool.KindView view = RandomGoalPool.filterView(pool, families, itemFamily,
                id -> difficulty.one(id) <= ItemDifficulty.MEDIUM);
        assertEquals(List.of("minecraft:acacia_boat", "minecraft:allium"), view.pool());
        // 家族池被重映射到新 pool 下标；armadillo_scute 被过滤掉的家族保留空数组。
        assertEquals(1, view.families()[0].length);
        assertEquals(0, view.families()[2].length);
        assertEquals(1, view.families()[1].length);
        assertEquals(1, view.families()[1][0]);
        assertEquals(0, view.itemFamily()[0]);
    }

    @Test
    void oneOfViewKeepsOnlyHardItems() {
        List<String> pool = List.of("minecraft:acacia_boat", "minecraft:amethyst_cluster", "minecraft:armadillo_scute");
        int[][] families = new int[][] {{0}, {1}, {2}};
        int[] itemFamily = new int[] {0, 1, 2};
        ItemDifficulty difficulty = ItemDifficulty.get();
        assertNotNull(difficulty);
        RandomGoalPool.KindView view = RandomGoalPool.filterView(pool, families, itemFamily,
                id -> difficulty.one(id) == ItemDifficulty.HARD);
        assertEquals(List.of("minecraft:amethyst_cluster"), view.pool());
        assertEquals(1, view.families()[1].length);
    }

    @Test
    void someOfPoolSizeLeavesChoiceAboveRequired() {
        // rand_some_2_4：n ∈ 2..4 → p = max(n+2, 2n)：n=2→4、n=3→6、n=4→8。
        assertEquals(4, CompositeGoalRandomizer.someOfPoolSize(2, 1304));
        assertEquals(6, CompositeGoalRandomizer.someOfPoolSize(3, 1304));
        assertEquals(8, CompositeGoalRandomizer.someOfPoolSize(4, 1304));
        // n 大时夹到 MAX_K=16。
        assertEquals(RandomGoalPool.MAX_K, CompositeGoalRandomizer.someOfPoolSize(8, 1304));
        // 池比 p 小：p 夹到池大小。
        assertEquals(5, CompositeGoalRandomizer.someOfPoolSize(3, 5));
    }

    @Test
    void compositeBoundsStayCompletable() {
        int[] oneOf = CompositeGoalRandomizer.bounds(CompositeGoalRandomizer.KIND_ONE_OF, 4);
        assertEquals(1, oneOf[0]);
        assertEquals(4, oneOf[1]);
        int[] allOf = CompositeGoalRandomizer.bounds(CompositeGoalRandomizer.KIND_ALL_OF, 3);
        assertEquals(3, allOf[0]);
        assertEquals(3, allOf[1]);
    }

    @Test
    void extraGoalsExcludesFullPoolSomeOfAndRedundantManyGoals() throws Exception {
        try (var in = getClass().getClassLoader().getResourceAsStream(
                "data/infinity_bingo/yet-another-minecraft-bingo/tierlists/infinity_extra_goals.tierlist.json")) {
            assertNotNull(in);
            String json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(json.contains("infinity_bingo:rand_some_2_4"));
            org.junit.jupiter.api.Assertions.assertFalse(json.contains("collect_any_block_3_8"));
            org.junit.jupiter.api.Assertions.assertFalse(json.contains("collect_any_block_8_16"));
            org.junit.jupiter.api.Assertions.assertFalse(json.contains("infinity_bingo:many_"));
        }
    }
}
