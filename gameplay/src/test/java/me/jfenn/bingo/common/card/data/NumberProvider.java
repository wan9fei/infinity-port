package me.jfenn.bingo.common.card.data;

/**
 * 单测用的 Bingo {@code ObjectiveData$Item} / {@code NumberProvider} 影子类（0.9.26）。
 *
 * <p>{@code ItemCountRandomizer#hasDefaultCount()} 用「provider 类名是否以
 * {@code NumberProvider$Constant} 结尾 + {@code getValue()==1}」判断该格是不是
 * 「JSON 里没写 count 的纯物品格子」。这里提供同名内部类，让单测可以精确控制这个分支。
 *
 * <p>不要在生产代码里引用本类（只在 {@code src/test/java} 下）。
 */
public final class NumberProvider {

    private NumberProvider() {}

    /** 与 Bingo 2.15.1 的 {@code NumberProvider.Constant} 同名（内部类名 {@code $Constant}）。 */
    public static final class Constant {
        private final int value;

        public Constant(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }
}
