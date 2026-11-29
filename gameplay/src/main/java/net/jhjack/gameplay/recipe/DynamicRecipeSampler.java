package net.jhjack.gameplay.recipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 动态配方的「纯逻辑」抽样器：从一个池里按种子确定性地抽出两个配方的随机材料。
 *
 * <p>规则（用户需求）：
 *
 * <ul>
 *   <li>精准采集附魔书 = 书 + <b>3~5 种</b>随机物品（每种 1 个）；</li>
 *   <li>附魔之瓶 = 玻璃瓶 + <b>1~3 种</b>随机物品（每种 1 个）；</li>
 *   <li>同一个配方内部物品不重复；两个配方之间也不重复（附魔之瓶从书配方剩下的池里抽）。</li>
 * </ul>
 *
 * <p>确定性：同 seed + 同池大小 → 同结果（{@link Random} 的算法由 JDK 规范固定，跨 JVM 一致）。
 * 两个配方用不同的 salt 混合种子，避免每次两个配方抽到完全相同的材料。
 *
 * <p>本类<b>不依赖任何 Minecraft 类型</b>，可在普通 JVM 里单测（见
 * {@code DynamicRecipeSamplerTest}）。
 */
public final class DynamicRecipeSampler {

    /** 书配方额外材料种类下限。 */
    public static final int BOOK_EXTRA_MIN = 3;
    /** 书配方额外材料种类上限。 */
    public static final int BOOK_EXTRA_MAX = 5;
    /** 附魔之瓶额外材料种类下限。 */
    public static final int BOTTLE_EXTRA_MIN = 1;
    /** 附魔之瓶额外材料种类上限。 */
    public static final int BOTTLE_EXTRA_MAX = 3;

    /** 池至少要能同时满足两个配方的最大额外材料数（且互不重复）。 */
    public static final int MIN_POOL_SIZE = BOOK_EXTRA_MAX + BOTTLE_EXTRA_MAX;

    /** 两个配方各自的种子 salt（任意常数，只要求稳定）。 */
    private static final long SALT_BOOK = 0x626F6F6B5F736975L;
    private static final long SALT_BOTTLE = 0x76656E6F6D5F6D69L;

    /**
     * 抽样结果：下标都是池下标（0-based）。
     *
     * @param bookExtras 书配方的额外材料种数（3~5）
     * @param bookIndices 书配方在池里的下标（不重复）
     * @param bottleExtras 附魔之瓶的额外材料种数（1~3）
     * @param bottleIndices 附魔之瓶在池里的下标（不重复，且与 {@code bookIndices} 不相交）
     */
    public record Selection(int bookExtras, List<Integer> bookIndices,
                            int bottleExtras, List<Integer> bottleIndices) {
        public Selection {
            bookIndices = List.copyOf(bookIndices);
            bottleIndices = List.copyOf(bottleIndices);
        }
    }

    private DynamicRecipeSampler() {}

    /**
     * 按种子抽样。
     *
     * @param seed 种子（Bingo 卡种子或兜底世界种子）
     * @param poolSize 池大小（必须 &gt;= {@link #MIN_POOL_SIZE}）
     */
    public static Selection sample(long seed, int poolSize) {
        if (poolSize < MIN_POOL_SIZE) {
            throw new IllegalArgumentException("池太小：" + poolSize + " < " + MIN_POOL_SIZE);
        }
        // 先按「书」的种子打乱整个池。
        Random bookRandom = new Random(mix(seed, SALT_BOOK));
        int bookExtras = BOOK_EXTRA_MIN + bookRandom.nextInt(BOOK_EXTRA_MAX - BOOK_EXTRA_MIN + 1);
        List<Integer> all = new ArrayList<>(poolSize);
        for (int i = 0; i < poolSize; i++) {
            all.add(i);
        }
        Collections.shuffle(all, bookRandom);
        List<Integer> bookIndices = new ArrayList<>(all.subList(0, bookExtras));

        // 附魔之瓶从剩下的池里抽，保证两个配方材料不重叠。
        Random bottleRandom = new Random(mix(seed, SALT_BOTTLE));
        int bottleExtras = BOTTLE_EXTRA_MIN + bottleRandom.nextInt(BOTTLE_EXTRA_MAX - BOTTLE_EXTRA_MIN + 1);
        List<Integer> remaining = new ArrayList<>(all.subList(bookExtras, poolSize));
        Collections.shuffle(remaining, bottleRandom);
        List<Integer> bottleIndices = new ArrayList<>(remaining.subList(0, bottleExtras));

        return new Selection(bookExtras, bookIndices, bottleExtras, bottleIndices);
    }

    /**
     * SplitMix64 风格的种子混合：把 {@code seed} 和 {@code salt} 混成一个新种子。
     *
     * <p>公开仅为单测/诊断方便；实现保持稳定，不做随机化。
     */
    public static long mix(long seed, long salt) {
        long z = seed + 0x9E3779B97F4A7C15L * (salt | 1L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
