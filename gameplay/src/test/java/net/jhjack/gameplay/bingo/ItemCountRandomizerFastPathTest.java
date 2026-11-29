package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@code ItemCountRandomizer} 的「整卡已完成」快速短路（gameplay 0.9.16）。
 *
 * <p>回归守卫：Bingo 在每 tick 回调里都会调用 {@code BingoObjectiveManager#init(card)}，
 * 我们的 mixin 注入在 HEAD，所以 {@code randomize(card)} 每 tick 跑一次。没有短路时它每次都要
 * 反射 + 遍历全部目标（线上 JFR 里占 Server thread 采样的约 60%）。
 *
 * <p>这里不依赖 Bingo 的类：用一个最小假卡（{@code isInitialized()} 返回 true、
 * {@code getEntries()}/{@code getObjectives()} 会记录调用次数）来钉住「第二次调用不再反射」。
 */
class ItemCountRandomizerFastPathTest {

    /** 记录 {@code getEntries} 被调用次数的假卡。 */
    public static final class FakeCard {
        /** {@code getEntries()} 的调用计数。 */
        public int entriesCalls;

        /** Bingo 认为这张卡已经初始化。 */
        public boolean isInitialized() {
            return true;
        }

        public long getSeed() {
            return 1234L;
        }

        public java.util.List<Object> getEntries() {
            entriesCalls++;
            return java.util.List.of();
        }

        public java.util.Map<String, Object> getObjectives() {
            return java.util.Map.of();
        }
    }

    @Test
    void secondCallOnTheSameCardDoesNotTouchTheCardAgain() throws Exception {
        ItemCountRandomizer.resetDoneCacheForTests();
        FakeCard card = new FakeCard();
        // 第一次调用：会走 apply()（这里 entries/objectives 为空，返回 0，但仍会反射一次）
        ItemCountRandomizer.randomize(card);
        assertEquals(1, card.entriesCalls, "第一次必须真正反射读取卡面");

        // 之后每次（模拟每 tick 的重复 init）：应被 done() 短路，不再反射
        for (int i = 0; i < 20; i++) {
            ItemCountRandomizer.randomize(card);
        }
        assertEquals(1, card.entriesCalls, "短路之后不应再反射读取卡面");
    }

    @Test
    void aNewCardIsStillProcessed() throws Exception {
        ItemCountRandomizer.resetDoneCacheForTests();
        FakeCard first = new FakeCard();
        ItemCountRandomizer.randomize(first);
        assertEquals(1, first.entriesCalls);

        FakeCard second = new FakeCard();
        ItemCountRandomizer.randomize(second);
        assertEquals(1, second.entriesCalls, "换一张新卡仍然要处理（缓存按身份，不是按类型）");
    }

    @Test
    void doneCacheIsBoundedAndClearable() throws Exception {
        ItemCountRandomizer.resetDoneCacheForTests();
        for (int i = 0; i < 100; i++) {
            ItemCountRandomizer.randomize(new FakeCard());
        }
        assertTrue(ItemCountRandomizer.doneCacheSize() <= 64,
                "缓存不能无限增长: " + ItemCountRandomizer.doneCacheSize());
        ItemCountRandomizer.resetDoneCacheForTests();
        assertEquals(0, ItemCountRandomizer.doneCacheSize());
    }

    @Test
    void nullCardIsIgnored() throws Exception {
        assertEquals(0, ItemCountRandomizer.randomize(null));
        assertEquals(0, ItemCountRandomizer.doneCacheSize());
    }
}
