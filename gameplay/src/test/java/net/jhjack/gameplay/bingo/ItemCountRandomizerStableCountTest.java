package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.jfenn.bingo.common.card.data.NumberProvider;
import me.jfenn.bingo.common.card.objective.BingoObjective;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 0.9.26 回归：{@code ItemCountRandomizer} 的<b>单格确定性</b>。
 *
 * <p>线上根因（远程 2026-11-23 第二轮，card seed 5991042741985495856，证据
 * {@code docs/0.9.26-bingo-count-mismatch.md}）：{@code BingoObjectiveManager#init} 会对同一张卡
 * 跑多趟，第一趟生成显示（卡面数字），后续趟只写判定阈值。旧实现用「一条共享顺序 RNG + childIds
 * 跳过集合」，只要第一趟换了随机复合目标的成员、新成员 id 恰好与某个顶层 item 格子同名，
 * 第二趟就多跳过一格 → 序列整体错位 → 卡面显示与判定阈值不一致（低数量格子实际要 2~4 倍）。
 *
 * <p>这里不加载 Bingo/Minecraft：用 {@code src/test/java/me/jfenn} 下的同名影子类复现类名
 * 判断，直接调 {@code randomize(Object)} 模拟 Bingo 的多趟 init。
 */
class ItemCountRandomizerStableCountTest {

    @BeforeEach
    void reset() {
        ItemCountRandomizer.resetDoneCacheForTests();
        ItemCountRandomizer.resetWarning();
        ItemCountRandomizer.resetDivergenceStatsForTests();
    }

    // ------------------------------------------------------------------
    // 纯函数：stableCount
    // ------------------------------------------------------------------

    @Test
    void stableCountIsDeterministicAndInRange() {
        long mixedSeed = ItemCountRandomizer.mixSeed(5991042741985495856L);
        for (int i = 0; i < 100; i++) {
            int first = ItemCountRandomizer.stableCount(mixedSeed, "minecraft:cinnabar_bricks", 24,
                    1, 64, 64);
            int again = ItemCountRandomizer.stableCount(mixedSeed, "minecraft:cinnabar_bricks", 24,
                    1, 64, 64);
            assertEquals(first, again, "同一格每次都必须得到同一个数量");
            assertTrue(first >= 1 && first <= 64, "数量必须在 1..64: " + first);
        }
    }

    @Test
    void stableCountRespectsCapAndExplicitRange() {
        long seed = ItemCountRandomizer.mixSeed(42L);
        // 堆叠上限 1（工具/护甲）→ 恒 1
        assertEquals(1, ItemCountRandomizer.stableCount(seed, "minecraft:diamond_leggings", 8, 1, 64, 1));
        // 堆叠上限 16（鸡蛋/末影珍珠等）→ 1..16
        for (int i = 0; i < 50; i++) {
            int value = ItemCountRandomizer.stableCount(seed, "minecraft:brown_egg", i, 1, 64, 16);
            assertTrue(value >= 1 && value <= 16, "上限 16 的物品不能超过 16: " + value);
        }
        // maxStack 小于下限时按上限收口（与旧的行为一致）
        assertEquals(4, ItemCountRandomizer.stableCount(seed, "minecraft:oak_sign", 3, 8, 64, 4));
        // 显式上下限
        int ranged = ItemCountRandomizer.stableCount(seed, "minecraft:diamond", 5, 8, 16, 64);
        assertTrue(ranged >= 8 && ranged <= 16, "必须落在显式范围 8..16: " + ranged);
        // 堆叠上限 <=0 / 非法时按 1 处理
        assertEquals(1, ItemCountRandomizer.stableCount(seed, "minecraft:stone", 1, 1, 64, 0));
        assertEquals(1, ItemCountRandomizer.stableCount(seed, "minecraft:stone", 1, 2, 64, -3));
    }

    @Test
    void stableCountDependsOnSeedObjectiveIdAndIndex() {
        long seedA = ItemCountRandomizer.mixSeed(1L);
        long seedB = ItemCountRandomizer.mixSeed(2L);
        // 相邻卡种子也必须给出不同数量（mixSeed 打散的意义）
        assertNotEquals(
                ItemCountRandomizer.stableCount(seedA, "minecraft:stone", 7, 1, 64, 64),
                ItemCountRandomizer.stableCount(seedB, "minecraft:stone", 7, 1, 64, 64),
                "不同卡种子应给出不同数量");
        // 同一张卡不同格子必须有差异（用大样本统计，不做单点断言避免偶发相等）
        int distinctIds = 0;
        int previous = ItemCountRandomizer.stableCount(seedA, "minecraft:acacia_slab", 3, 1, 64, 64);
        for (int i = 0; i < 20; i++) {
            int value = ItemCountRandomizer.stableCount(seedA, "minecraft:item_" + i, 3, 1, 64, 64);
            if (value != previous) {
                distinctIds++;
            }
        }
        assertTrue(distinctIds > 15, "不同目标 id 的数量不应大面积重复: " + distinctIds + "/20");
        // 同一 id、不同格子序号也要能取到不同值（同卡上可能出现两个同 id 的格）
        int distinctIndexes = 0;
        int base = ItemCountRandomizer.stableCount(seedA, "minecraft:stone", 0, 1, 64, 64);
        for (int i = 1; i <= 20; i++) {
            if (ItemCountRandomizer.stableCount(seedA, "minecraft:stone", i, 1, 64, 64) != base) {
                distinctIndexes++;
            }
        }
        assertTrue(distinctIndexes > 12, "不同格子序号的数量不应大面积相同: " + distinctIndexes + "/20");
    }

    @Test
    void cellKeyIsStableAndDisambiguatesSameObjectiveId() {
        assertEquals(ItemCountRandomizer.cellKey("minecraft:stone", 3),
                ItemCountRandomizer.cellKey("minecraft:stone", 3));
        assertNotEquals(ItemCountRandomizer.cellKey("minecraft:stone", 3),
                ItemCountRandomizer.cellKey("minecraft:stone", 4));
        assertNotEquals(ItemCountRandomizer.cellKey("minecraft:stone", 3),
                ItemCountRandomizer.cellKey("minecraft:diamond", 3));
        assertNotNull(ItemCountRandomizer.cellKey(null, 0));
    }

    // ------------------------------------------------------------------
    // 端到端（假卡）：多趟 init 幂等
    // ------------------------------------------------------------------

    /** 24 格的假卡（够模拟 Bingo 的 entries 下标）。 */
    public static final class FakeCard {
        public final List<Object> entries = new ArrayList<>();
        public final Map<String, Object> objectives = new LinkedHashMap<>();
        public final long seed;
        public boolean initialized;
        public int entriesCalls;

        FakeCard(long seed) {
            this.seed = seed;
        }

        public List<Object> getEntries() {
            entriesCalls++;
            return entries;
        }

        public Map<String, Object> getObjectives() {
            return objectives;
        }

        public long getSeed() {
            return seed;
        }

        public boolean isInitialized() {
            return initialized;
        }

        public void setInitialized(boolean initialized) {
            this.initialized = initialized;
        }

        /** 模拟 Bingo 给卡面加一个顶层 item 格子（count=1，交给我们随机）。 */
        FakeCard cell(String objectiveId) {
            entries.add(new FakeEntry(objectiveId));
            objectives.put(objectiveId, new BingoObjective.ItemEntry(objectiveId,
                    new FakeItemData(1), 1));
            return this;
        }
    }

    /** 假卡条目（Bingo 的 {@code BingoCardEntry} 只需 {@code getObjectiveId()}）。 */
    public static final class FakeEntry {
        private final String objectiveId;

        FakeEntry(String objectiveId) {
            this.objectiveId = objectiveId;
        }

        public String getObjectiveId() {
            return objectiveId;
        }
    }

    /** 假 {@code ObjectiveData$Item}（提供 {@code getCount()}，默认 Constant(1)）。 */
    public static final class FakeItemData {
        private final NumberProvider.Constant count;

        FakeItemData(int count) {
            this.count = new NumberProvider.Constant(count);
        }

        public Object getCount() {
            return count;
        }
    }

    /**
     * 假「复合目标」对象：只有 {@code getDependsOnObjectives()} 有意义。
     *
     * <p>用来模拟线上那次触发旧 bug 的关键变更：随机复合目标的成员集合在第一趟之后被换成了
     * 新成员，其中某个成员 id（{@code minecraft:cherry_slab}）恰好与顶层 item 格子同名。
     * 如果将来有人把「按 childIds 跳过顶层格子」的顺序 RNG 逻辑加回来，本测试的第二趟就会
     * 因为多跳了一格而错位，从而失败。
     */
    public static final class CompositeMarker extends BingoObjective {
        private final java.util.Set<String> children;

        CompositeMarker(String... childIds) {
            this.children = java.util.Set.of(childIds);
        }

        @Override
        public java.util.Set<String> getDependsOnObjectives() {
            return children;
        }
    }

    /** 远程第二轮真实卡面上的 15 个 item 格（顺序 = Bingo entries 顺序，id/maxStack 来自 26.3）。 */
    static FakeCard remoteRound2Card() {
        FakeCard card = new FakeCard(5991042741985495856L);
        // 按持久化状态里的 entries 顺序插入（中间非 item 格子用假 stats 条目占位）。
        card.entries.add(new FakeEntry("infinity_bingo:kill_slime")); // index 0
        card.cell("minecraft:dead_bubble_coral_block");              // index 1
        card.cell("minecraft:cherry_slab");                          // index 2
        card.entries.add(new FakeEntry("infinity_bingo:rand_one_4_6")); // index 3
        card.cell("minecraft:resin_clump");                          // index 4
        card.entries.add(new FakeEntry("infinity_bingo:kill_piglin")); // index 5
        card.cell("minecraft:brown_terracotta");                     // index 6
        card.cell("minecraft:pitcher_pod");                          // index 7
        card.cell("minecraft:diamond_leggings");                     // index 8
        card.entries.add(new FakeEntry("infinity_bingo:copper_set_copper_bulb")); // 9
        card.entries.add(new FakeEntry("infinity_bingo:one_of_music_disc"));      // 10
        card.entries.add(new FakeEntry("infinity_bingo:rand_one_3_5"));           // 11
        card.entries.add(new FakeEntry("infinity_bingo:netherite_set"));          // 12
        card.entries.add(new FakeEntry("infinity_bingo:one_of_enchanted_book"));  // 13
        card.cell("minecraft:gray_wool");                            // index 14
        card.cell("minecraft:polished_deepslate_slab");              // index 15
        card.cell("minecraft:golden_apple");                         // index 16
        card.cell("minecraft:glow_lichen");                           // index 17
        card.cell("minecraft:chiseled_tuff");                         // index 18
        card.entries.add(new FakeEntry("infinity_bingo:rand_all_3_4")); // index 19
        card.cell("minecraft:lantern");                              // index 20
        card.cell("minecraft:mangrove_button");                      // index 21
        card.entries.add(new FakeEntry("infinity_bingo:rand_some_8_16")); // index 22
        card.cell("minecraft:cinnabar_bricks");                      // index 23
        card.cell("minecraft:brown_egg");                            // index 24
        return card;
    }

    /** 读回假卡上每个<b>顶层格子</b>的当前 {@code itemCount}（= Bingo 判定阈值）。 */
    static Map<String, Integer> thresholds(FakeCard card) {
        Map<String, Integer> values = new LinkedHashMap<>();
        for (Object entry : card.entries) {
            String objectiveId = ((FakeEntry) entry).getObjectiveId();
            Object objective = card.objectives.get(objectiveId);
            if (objective instanceof BingoObjective.ItemEntry item) {
                values.put(objectiveId, item.getItemCount());
            }
        }
        return values;
    }

    @Test
    void remoteRound2CardCountsStayStableAcrossTheSecondInitPass() {
        FakeCard card = remoteRound2Card();
        // 0.9.26 审查 P1 后的语义：复合目标成员在「阶段 1」先安装，然后阶段 2 才随机顶层 item。
        // 这里直接模拟阶段 1 的产物：rand_some_8_16 的成员包含 minecraft:cherry_slab，
        // 而 cherry_slab 同时是顶层 D 档格子（两者共享同一个 ItemEntry 对象）。
        card.objectives.put("infinity_bingo:rand_some_8_16",
                new CompositeMarker("minecraft:cherry_slab", "minecraft:powered_rail"));

        // 第一趟：Bingo 还没初始化卡面（isInitialized=false），我们随机化 → 随后 initInternal 生成显示。
        assertTrue(ItemCountRandomizer.randomize(card) > 0, "第一趟必须真的改到数量");
        Map<String, Integer> displayed = thresholds(card);
        // 与复合成员同 id 的顶层格必须保持 count=1（成员数量不在卡面逐项显示，写大数会显示≠实际）。
        assertEquals(1, displayed.get("minecraft:cherry_slab"),
                "与复合成员同 id 的顶层 item 格必须保持 count=1");
        // 模拟 Bingo 在 initInternal 之后把 isInitialized 置 true（显示已经生成）。
        card.initialized = true;

        // 第二趟（同一张卡，Bingo 每 tick 的重复 init）：数量必须与第一趟完全一致（= 卡面显示）。
        assertEquals(0, ItemCountRandomizer.randomize(card),
                "第二趟不应再改动任何数量：卡面显示已经生成，判定阈值必须保持与显示一致");
        assertEquals(displayed, thresholds(card),
                "第二趟不能改掉已经显示过的数量");
        assertTrue(card.initialized, "第二趟不应触发自愈（数量没有变化）");
        assertEquals(0, ItemCountRandomizer.displayRebuildCount(), "没有改写就不需要重建显示");
    }

    @Test
    void divergenceOnInitializedCardTriggersOneTimeDisplayRebuild() {
        FakeCard card = remoteRound2Card();
        ItemCountRandomizer.randomize(card);
        card.initialized = true;
        // 人为破坏一个格子的阈值（模拟「未来 Bingo 结构变化让数量在显示之后被改写」）。
        Object deadBubble = card.objectives.get("minecraft:dead_bubble_coral_block");
        ((BingoObjective.ItemEntry) deadBubble).setItemCount(999);

        int changed = ItemCountRandomizer.randomize(card);
        assertTrue(changed > 0, "已初始化卡面被改写数量时应报告 changed>0");
        assertFalse(card.initialized,
                "自愈必须把 isInitialized 置回 false，让 Bingo 的 init 重建显示");
        assertEquals(1, ItemCountRandomizer.displayRebuildCount(), "自愈只应触发一次");
        // 数量已恢复成稳定值（= 第一趟卡面显示值），且卡被标记为 done（不会每 tick 反复改写）
        assertEquals(ItemCountRandomizer.stableCount(
                        ItemCountRandomizer.mixSeed(5991042741985495856L),
                        "minecraft:dead_bubble_coral_block", 1, 1, 64, 64),
                thresholdsOf(card).get("minecraft:dead_bubble_coral_block"),
                "自愈后数量必须回到单格确定性值");
        card.initialized = true; // 模拟 Bingo 随后重建显示完成
        assertTrue(card.entriesCalls > 0);
    }

    static Map<String, Integer> thresholdsOf(FakeCard card) {
        return thresholds(card);
    }

    @Test
    void displayRebuildDegradesGracefullyWhenBingoHasNoSetter() {
        Object noSetterCard = new Object() {
            public boolean isInitialized() {
                return true;
            }

            public long getSeed() {
                return 1L;
            }

            public List<Object> getEntries() {
                return List.of();
            }

            public Map<String, Object> getObjectives() {
                return Map.of();
            }
        };
        assertFalse(ItemCountRandomizer.requestDisplayRebuild(noSetterCard, 1),
                "没有 setInitialized 时应安全降级（保持原行为，不崩）");
    }
}
