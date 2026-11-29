package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@link DynamicRecipeSampler} 的纯逻辑单测（不加载 Minecraft 类，可在普通 JVM 里跑）。
 *
 * <p>覆盖用户要求的确定性/范围/去重三条：
 * (a) 同 seed + 同池 → 同结果；
 * (b) 书 3~5 种、瓶 1~3 种，且配方内部不重复、两个配方之间也不重复；
 * (c) 池太小时抛出明确异常（不会被静默夹断成错误配方）。
 */
class DynamicRecipeSamplerTest {

    private static final int POOL_SIZE = 96;

    private static DynamicRecipeSampler.Selection sample(long seed) {
        return DynamicRecipeSampler.sample(seed, POOL_SIZE);
    }

    @Test
    void sameSeedIsDeterministic() {
        for (long seed : new long[] {0L, 1L, 42L, -7L, 123456789L, Long.MIN_VALUE, Long.MAX_VALUE}) {
            DynamicRecipeSampler.Selection first = sample(seed);
            DynamicRecipeSampler.Selection second = sample(seed);
            assertEquals(first.bookExtras(), second.bookExtras(), "同 seed 的书的种数应一致");
            assertEquals(first.bookIndices(), second.bookIndices(), "同 seed 的书的材料应一致");
            assertEquals(first.bottleExtras(), second.bottleExtras(), "同 seed 的瓶的种数应一致");
            assertEquals(first.bottleIndices(), second.bottleIndices(), "同 seed 的瓶的材料应一致");
        }
    }

    @Test
    void sameSeedSameResultAcrossManySeeds() {
        // 模拟 e2e 反复查询：同一轮内任意多次查询必须完全一致。
        for (long seed = 0; seed < 50; seed++) {
            assertEquals(sample(seed), sample(seed));
        }
    }

    @Test
    void bookExtraCountIsAlwaysBetween3And5() {
        Set<Integer> seen = new HashSet<>();
        for (long seed = 0; seed < 400; seed++) {
            int count = sample(seed).bookExtras();
            assertTrue(count >= DynamicRecipeSampler.BOOK_EXTRA_MIN
                    && count <= DynamicRecipeSampler.BOOK_EXTRA_MAX,
                    "书的额外材料种数越界：" + count + "（seed=" + seed + "）");
            seen.add(count);
        }
        assertEquals(3, seen.size(), "400 个种子应覆盖 3/4/5 三种数量（实得 " + seen + "）");
    }

    @Test
    void bottleExtraCountIsAlwaysBetween1And3() {
        Set<Integer> seen = new HashSet<>();
        for (long seed = 0; seed < 400; seed++) {
            int count = sample(seed).bottleExtras();
            assertTrue(count >= DynamicRecipeSampler.BOTTLE_EXTRA_MIN
                    && count <= DynamicRecipeSampler.BOTTLE_EXTRA_MAX,
                    "瓶的额外材料种数越界：" + count + "（seed=" + seed + "）");
            seen.add(count);
        }
        assertEquals(3, seen.size(), "400 个种子应覆盖 1/2/3 三种数量（实得 " + seen + "）");
    }

    @Test
    void indicesAreUniqueAndInRange() {
        for (long seed = 0; seed < 200; seed++) {
            DynamicRecipeSampler.Selection selection = sample(seed);
            List<Integer> book = selection.bookIndices();
            List<Integer> bottle = selection.bottleIndices();
            assertEquals(selection.bookExtras(), book.size());
            assertEquals(selection.bottleExtras(), bottle.size());
            Set<Integer> all = new HashSet<>();
            for (int index : book) {
                assertTrue(index >= 0 && index < POOL_SIZE, "书材料下标越界：" + index);
                assertTrue(all.add(index), "书材料出现重复下标：" + index);
            }
            for (int index : bottle) {
                assertTrue(index >= 0 && index < POOL_SIZE, "瓶材料下标越界：" + index);
                assertTrue(all.add(index), "两个配方之间出现重复材料下标：" + index);
            }
        }
    }

    @Test
    void differentSeedsOftenProduceDifferentMaterials() {
        // 不同卡种子应该让配方不一样（至少不能全同）。只要求「有差异」，不要求逐位不同。
        Set<List<Integer>> bookVariants = new HashSet<>();
        for (long seed = 0; seed < 50; seed++) {
            bookVariants.add(sample(seed).bookIndices());
        }
        assertTrue(bookVariants.size() > 10,
                "50 个种子的书材料应有多样性（实得 " + bookVariants.size() + " 种）");
        assertNotEquals(sample(0L), sample(1L), "seed 0 与 1 的结果不应完全一致");
    }

    @Test
    void poolTooSmallIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> DynamicRecipeSampler.sample(0L, DynamicRecipeSampler.MIN_POOL_SIZE - 1));
        // 刚好够用（8）应该可以：书最多 5 + 瓶最多 3，不会越界。
        for (long seed = 0; seed < 50; seed++) {
            DynamicRecipeSampler.Selection selection =
                    DynamicRecipeSampler.sample(seed, DynamicRecipeSampler.MIN_POOL_SIZE);
            int book = selection.bookExtras();
            int bottle = selection.bottleExtras();
            assertTrue(book >= DynamicRecipeSampler.BOOK_EXTRA_MIN
                    && book <= DynamicRecipeSampler.BOOK_EXTRA_MAX);
            assertTrue(bottle >= DynamicRecipeSampler.BOTTLE_EXTRA_MIN
                    && bottle <= DynamicRecipeSampler.BOTTLE_EXTRA_MAX);
            assertEquals(book + bottle,
                    new HashSet<>(concat(selection.bookIndices(), selection.bottleIndices())).size(),
                    "两个配方的材料在池 8 项时必须互不重复");
        }
    }

    private static List<Integer> concat(List<Integer> first, List<Integer> second) {
        List<Integer> all = new java.util.ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    @Test
    void mixIsStableAndSaltSensitive() {
        assertEquals(DynamicRecipeSampler.mix(123L, 456L),
                DynamicRecipeSampler.mix(123L, 456L));
        assertNotEquals(DynamicRecipeSampler.mix(123L, 456L),
                DynamicRecipeSampler.mix(123L, 789L));
    }
}
