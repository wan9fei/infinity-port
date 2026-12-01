package net.jhjack.gameplay.relay;

/**
 * 由 {@code RelayRuntimeMixin} 实现的只读/写计时访问口（不引用任何 relay-survival 类型）。
 */
public interface RelayTimerAccess {

    int gameplay$getRemainingTicks();

    int gameplay$getTurnTotalTicks();

    void gameplay$setRemainingTicks(int ticks);
}
