package me.jfenn.bingo.common.card.objective;

/**
 * 单测用的 Bingo {@code BingoObjective} 影子类（0.9.26）。
 *
 * <p>{@code ItemCountRandomizer} 用类名判断「是不是 Bingo 的 {@code ItemEntry}」：
 * {@code isItemEntry()} 会沿父类链找名字恰好等于
 * {@code me.jfenn.bingo.common.card.objective.BingoObjective$ItemEntry} 的类。
 * 这里用最小的假实现复现该类名，从而可以在<b>不加载 Bingo/Minecraft 运行时</b>的情况下
 * 直接单测 {@code ItemCountRandomizer#randomize(Object)} 的多趟重入幂等性。
 *
 * <p>不要在生产代码里引用本类（只在 {@code src/test/java} 下）。
 */
public class BingoObjective {

    /** Bingo 基类的依赖查询（单测里默认空；{@code CompositeMarker} 会返回成员 id）。 */
    public java.util.Set<String> getDependsOnObjectives() {
        return java.util.Set.of();
    }

    /** 与 Bingo 2.15.1 的 {@code BingoObjective.ItemEntry} 同名（内部类名会编译成 {@code $ItemEntry}）。 */
    public static class ItemEntry extends BingoObjective {
        private final String itemId;
        private final Object data;
        private int itemCount;

        public ItemEntry(String itemId, Object data, int itemCount) {
            this.itemId = itemId;
            this.data = data;
            this.itemCount = itemCount;
        }

        public String getItemId() {
            return itemId;
        }

        public Object getData() {
            return data;
        }

        public int getItemCount() {
            return itemCount;
        }

        public void setItemCount(int itemCount) {
            this.itemCount = itemCount;
        }
    }
}
