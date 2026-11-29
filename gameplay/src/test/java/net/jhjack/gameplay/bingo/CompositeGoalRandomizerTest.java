package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link CompositeGoalRandomizer} 的纯逻辑单测（不加载 Minecraft/Bingo 类）。
 *
 * <p>0.7.0 起随机化的复合目标不再“从 JSON 展开后的成员里抽子集”，而是从 1304 物品池里抽全新成员
 * （见 {@link RandomGoalPoolTest}）；这里只测不依赖 Bingo 的纯函数与降级行为：
 * {@code bounds()}（all_of/some_of 集齐 K 个、one_of 任意 1 个）、未知 data 返回 null、
 * 非复合目标返回空成员，以及 {@link CompositeGoalRandomizer#statusSuffix()} 的初始状态。
 */
class CompositeGoalRandomizerTest {

    @Test
    void allOfBoundsRequireAllKinds() {
        assertArrayEquals(new int[] {3, 3}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_ALL_OF, 3));
        assertArrayEquals(new int[] {2, 2}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_ALL_OF, 2));
    }

    @Test
    void someOfBoundsRequireAllKinds() {
        // 0.7.0：some_of 的成员是“随机抽到的这 K 个候选”，因此要求集齐 K 个。
        assertArrayEquals(new int[] {5, 5}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_SOME_OF, 5));
    }

    @Test
    void oneOfBoundsAllowAnySingleKind() {
        assertArrayEquals(new int[] {1, 4}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_ONE_OF, 4));
    }

    @Test
    void boundsClampZeroOrNegativeToAtLeastOne() {
        assertArrayEquals(new int[] {1, 1}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_SOME_OF, 0));
        assertArrayEquals(new int[] {1, 1}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_ALL_OF, -5));
        assertArrayEquals(new int[] {1, 1}, CompositeGoalRandomizer.bounds(
                CompositeGoalRandomizer.KIND_ONE_OF, 0));
    }

    @Test
    void unknownDataKindReturnsNull() {
        assertNull(CompositeGoalRandomizer.kindOf(null));
        assertNull(CompositeGoalRandomizer.kindOf("not a bingo data object"));
        assertNull(CompositeGoalRandomizer.kindOf(Integer.valueOf(1)));
    }

    @Test
    void nonCompositeObjectiveHasNoMembers() {
        assertFalse(CompositeGoalRandomizer.isSomeOfEntry(String.class));
        assertEquals(List.of(), CompositeGoalRandomizer.members(null));
        assertEquals(List.of(), CompositeGoalRandomizer.members("not bingo"));
        assertEquals(0, CompositeGoalRandomizer.memberCount(null));
    }

    @Test
    void seedMixingSpreadsAdjacentCardSeeds() {
        // 回归：直接用 seed^salt 时，/bingo card seed 7001..7040 的 K 全是 4
        // （Java Random 对相邻种子的第一个 nextInt 小上界取值相同）。打散后应出现多种 K。
        java.util.Set<Integer> kinds = new java.util.HashSet<>();
        for (long seed = 7001; seed <= 7040; seed++) {
            java.util.Random random = new java.util.Random(
                    ItemCountRandomizer.mixSeed(seed) ^ 0x434D50474F414C31L);
            kinds.add(3 + random.nextInt(4));
        }
        assertTrue(kinds.size() >= 3,
                "40 个相邻种子应抽出至少 3 种不同 K（实得 " + kinds + "）");
    }

    @Test
    void statusIsIdleBeforeAnyRewrite() {
        CompositeGoalRandomizer.resetState();
        String status = CompositeGoalRandomizer.statusSuffix();
        assertTrue(status.contains("未触发"), status);
    }
}
