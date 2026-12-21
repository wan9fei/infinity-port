package net.jhjack.infinity.server;

import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * A generated lava sea under a combustible shape can ignite thousands of blocks at once.
 * Keep normal fires on vanilla ticks. Retry excess work over a range of ticks, including
 * distant fires, so an approaching player never finds a permanently paused fire.
 */
public final class FireSpreadBudget {
    static final int LIMIT = 96;
    private static final ThreadLocal<WeakHashMap<ServerLevel, FireSpreadBudget>> BUDGETS =
            ThreadLocal.withInitial(WeakHashMap::new);
    private static final AtomicLong DEFERRED = new AtomicLong();
    private static final AtomicLong IGNITIONS_SKIPPED = new AtomicLong();

    private int tick;
    private int used;

    int delay(int now, boolean distant, int jitter) {
        if (distant) return 100 + (jitter & 63);
        if (tick != now) {
            tick = now;
            used = 0;
        }
        if (used >= LIMIT) return 10 + (jitter & 31);
        used++;
        return 0;
    }

    public static int delayFor(ServerLevel level, BlockPos pos) {
        if (!InfinityConfig.worldgenUpdateFreeze() || InfinityConfig.worldgenFreezeRadius() <= 0
                || !RandomDimensions.isRandomDimension(level) || !level.getServer().isSameThread()) return 0;
        var budget = BUDGETS.get().computeIfAbsent(level, ignored -> new FireSpreadBudget());
        int now = level.getServer().getTickCount();
        int delay = budget.delay(now, WorldgenUpdateFreeze.unobserved(level, pos),
                pos.hashCode() * 31 + now);
        if (delay != 0) DEFERRED.incrementAndGet();
        return delay;
    }

    public static boolean skipLavaIgnition(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread() || !WorldgenUpdateFreeze.unobserved(level, pos)) return false;
        IGNITIONS_SKIPPED.incrementAndGet();
        return true;
    }

    public static long deferred() { return DEFERRED.get(); }
    public static long ignitionsSkipped() { return IGNITIONS_SKIPPED.get(); }

    static void reset() {
        BUDGETS.remove();
        DEFERRED.set(0);
        IGNITIONS_SKIPPED.set(0);
    }
}
