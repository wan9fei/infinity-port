package net.jhjack.infinity.server;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Diagnostics counters for the M36.10 idle random-dimension tick freeze.
 *
 * <p>Kept outside the mixin because Mixin requires helper methods in a mixin class to be
 * {@code private static}; a command needs to read these counters, so this plain class owns them.
 */
public final class IdleFreezeStats {

    private static final AtomicLong CALLS = new AtomicLong();
    private static final AtomicLong SKIPS = new AtomicLong();

    private IdleFreezeStats() {}

    /** One entry into {@code Level#tickBlockEntities}. */
    public static void onCall() {
        CALLS.incrementAndGet();
    }

    /** One entry that was cancelled because the level is a random dimension with no players. */
    public static void onSkip() {
        SKIPS.incrementAndGet();
    }

    public static long calls() {
        return CALLS.get();
    }

    public static long skips() {
        return SKIPS.get();
    }

    /** Tests / server stop. */
    public static void reset() {
        CALLS.set(0);
        SKIPS.set(0);
    }
}
