package net.jhjack.infinity.server;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The Minecraft-free half of {@link PerformanceGuard}: the rolling tick window, the threshold
 * arithmetic and the one-shot quarantine book.
 *
 * <p>Everything here is plain Java on purpose. The guard itself has to teleport players and touch
 * {@code MinecraftServer.levels}, which cannot be unit-tested without a running server; the two
 * decisions that are actually easy to get wrong — "how bad is the server, really?" and "may this
 * dimension be quarantined, and only once?" — are therefore extracted into this class and covered by
 * {@code PerformanceGuardTest}.
 *
 * <h2>The three rules</h2>
 *
 * <ol>
 *   <li>{@link Window} keeps a fixed number of recent tick durations (nanoseconds, measured with
 *       {@link System#nanoTime()}) and averages them. The window is a ring buffer, so a single
 *       terrible tick ages out after {@code capacity} ticks instead of skewing the average forever.</li>
 *   <li>{@link #sustained(int, double, double, int)} is strict on both axes: the average must exceed
 *       the threshold <em>and</em> at least {@code requiredTicks} consecutive ticks must have exceeded
 *       it. A short GC pause or a world-save hiccup therefore never quarantines a dimension; only a
 *       dip that stays down does.</li>
 *   <li>{@link QuarantineBook} is the one-shot state machine. A dimension may be quarantined at most
 *       once per server session ({@link QuarantineBook#hasTriggered(int)} survives
 *       {@link QuarantineBook#release(int)}), so a player who deliberately walks back into a
 *       quarantined dimension is not teleported out again and again.</li>
 * </ol>
 *
 * <p>Two further gates keep the guard from blaming a dimension for its own birth
 * ({@code PerformanceGuard}): {@link #settled(long, int)} (the build spike must have aged out of the
 * rolling window) and {@link #insideLongEnough(long, int)} (the player must have been in the dimension
 * long enough to have experienced the lag).
 *
 * <p>The comparison is always {@code value > threshold}, never {@code >=}: a server sitting exactly
 * on the configured 50 ms is considered healthy, which is what the documentation promises.
 */
public final class PerformanceGuardMath {

    /** At the tail of MinecraftServer.tickServer the just-completed tick has been
     * written at tickCount % length. Inter-tick sleep is outside this sample. */
    static long completedTickNanos(long[] samples, int tickCount) {
        return Math.max(0L, samples[Math.floorMod(tickCount, samples.length)]);
    }

    /** Nanoseconds in one millisecond, as a double (the comparisons are fractional). */
    public static final double NANOS_PER_MILLI = 1_000_000.0;

    /**
     * How many ticks a freshly built level is ignored for.
     *
     * <p>Equal to the rolling window length on purpose: a build can stall one tick by seconds (26.3
     * generates the spawn chunk inside the build), and a {@value} tick sample would otherwise dominate
     * the average for the whole window. Waiting one full window guarantees the spike has been overwritten
     * before the dimension can be judged.
     */
    public static final int IGNORE_BUILD_TICKS = 200;

    private PerformanceGuardMath() {}

    /** Nanoseconds to milliseconds. */
    public static double nanosToMillis(long nanos) {
        return nanos / NANOS_PER_MILLI;
    }

    // ---------------------------------------------------------------------------------------
    // Rolling window
    // ---------------------------------------------------------------------------------------

    /**
     * A fixed-capacity ring buffer of tick durations, in nanoseconds.
     *
     * <p>{@link #averageMillis()} is the rolling average the guard compares against the threshold.
     * Before the window is full the average covers only the samples seen so far, so a server that
     * lags from its very first tick is noticed immediately rather than after {@code capacity} ticks.
     */
    public static final class Window {

        private final long[] samples;
        private int cursor;
        private int size;

        public Window(int capacity) {
            if (capacity <= 0) {
                throw new IllegalArgumentException("window capacity must be positive, got " + capacity);
            }
            this.samples = new long[capacity];
        }

        /** Records one tick duration; negative values are clamped to zero. */
        public void add(long nanos) {
            this.samples[this.cursor] = Math.max(0L, nanos);
            this.cursor = (this.cursor + 1) % this.samples.length;
            if (this.size < this.samples.length) {
                this.size++;
            }
        }

        public int capacity() {
            return this.samples.length;
        }

        /** How many samples the window currently holds (at most {@link #capacity()}). */
        public int size() {
            return this.size;
        }

        public boolean isEmpty() {
            return this.size == 0;
        }

        /** Sum of the retained samples, in nanoseconds. */
        public long totalNanos() {
            long total = 0L;
            for (int i = 0; i < this.size; i++) {
                total += this.samples[i];
            }
            return total;
        }

        /** The rolling average in nanoseconds; {@code 0.0} while the window is empty. */
        public double averageNanos() {
            return this.size == 0 ? 0.0 : (double) totalNanos() / this.size;
        }

        /** The rolling average in milliseconds; {@code 0.0} while the window is empty. */
        public double averageMillis() {
            return averageNanos() / NANOS_PER_MILLI;
        }

        /** The retained samples, oldest first (diagnostics and tests). */
        public long[] snapshot() {
            long[] out = new long[this.size];
            int start = (this.cursor - this.size + this.samples.length) % this.samples.length;
            for (int i = 0; i < this.size; i++) {
                out[i] = this.samples[(start + i) % this.samples.length];
            }
            return out;
        }

        public void clear() {
            Arrays.fill(this.samples, 0L);
            this.cursor = 0;
            this.size = 0;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Thresholds
    // ---------------------------------------------------------------------------------------

    /** Whether one tick (in nanoseconds) is slower than the threshold. */
    public static boolean tickOverThreshold(long tickNanos, double thresholdMillis) {
        return nanosToMillis(tickNanos) > thresholdMillis;
    }

    /**
     * The consecutive-laggy-tick counter after one more tick: incremented when the tick was over the
     * threshold, reset to zero otherwise.
     */
    public static int advance(int consecutiveOver, long tickNanos, double thresholdMillis) {
        return tickOverThreshold(tickNanos, thresholdMillis) ? consecutiveOver + 1 : 0;
    }

    /**
     * Whether the lag has been sustained long enough to act.
     *
     * <p>A {@code requiredTicks} of zero or less degrades to "is the average over the threshold",
     * which is what a test or a diagnostic caller wants; the config clamps the real value to at least
     * one tick.
     */
    public static boolean sustained(int consecutiveOver, double averageMillis, double thresholdMillis,
                                    int requiredTicks) {
        if (!(averageMillis > thresholdMillis)) {
            return false;
        }
        if (requiredTicks <= 0) {
            return true;
        }
        return consecutiveOver >= requiredTicks;
    }

    /**
     * Whether a level is old enough to be judged: the build spike must have aged out.
     *
     * <p>{@code Long.MAX_VALUE} (an unknown/older-than-this-session level) is always settled; a
     * non-positive {@code ignoreBuildTicks} disables the rule for tests and diagnostics.
     */
    public static boolean settled(long levelAgeTicks, int ignoreBuildTicks) {
        if (ignoreBuildTicks <= 0) {
            return true;
        }
        return levelAgeTicks >= ignoreBuildTicks;
    }

    /**
     * Whether the players of a dimension have been inside it long enough to judge the dimension.
     *
     * <p>A non-positive {@code requiredTicks} disables the rule (tests).
     */
    public static boolean insideLongEnough(long insideTicks, int requiredTicks) {
        if (requiredTicks <= 0) {
            return true;
        }
        return insideTicks >= requiredTicks;
    }

    /**
     * The complete trigger decision for one dimension.
     *
     * <p>Equivalent to {@link #shouldTrigger(boolean, boolean, boolean, int, double, double, int,
     * boolean)} with {@code dimensionSettled = true}.
     *
     * @param enabled          whether the guard is configured on
     * @param alreadyTriggered whether this dimension was already quarantined in this session
     * @param playerInside     whether at least one player is in this infinity dimension right now
     */
    public static boolean shouldTrigger(boolean enabled, boolean alreadyTriggered, boolean playerInside,
                                        int consecutiveOver, double averageMillis, double thresholdMillis,
                                        int requiredTicks) {
        return shouldTrigger(enabled, alreadyTriggered, playerInside, consecutiveOver, averageMillis,
                thresholdMillis, requiredTicks, true);
    }

    /**
     * The complete trigger decision for one dimension, including the "build spike" and "player just
     * arrived" gates.
     *
     * @param dimensionSettled whether the level is older than {@link #IGNORE_BUILD_TICKS} <b>and</b>
     *                         its players have been inside for {@code requiredTicks}; see
     *                         {@link #settled(long, int)} and {@link #insideLongEnough(long, int)}
     */
    public static boolean shouldTrigger(boolean enabled, boolean alreadyTriggered, boolean playerInside,
                                        int consecutiveOver, double averageMillis, double thresholdMillis,
                                        int requiredTicks, boolean dimensionSettled) {
        if (!enabled || alreadyTriggered || !playerInside || !dimensionSettled) {
            return false;
        }
        return sustained(consecutiveOver, averageMillis, thresholdMillis, requiredTicks);
    }

    // ---------------------------------------------------------------------------------------
    // One-shot quarantine bookkeeping
    // ---------------------------------------------------------------------------------------

    /**
     * The quarantine state machine of one server session.
     *
     * <p>Two sets, on purpose:
     *
     * <ul>
     *   <li>{@code quarantined} is the <em>active</em> quarantine: the dimension is known to be
     *       expensive, its forced chunks were released and the players were moved out. The level
     *       itself stays loaded — the guard never detaches a level (see {@code PerformanceGuard}).
     *       {@link #release(int)} clears it (the manual {@code /infinity goto} path),</li>
     *   <li>{@code triggered} is the permanent "already fired once" marker. It is <b>not</b> cleared by
     *       {@link #release(int)}, so a player who goes back to a dimension the guard already rescued
     *       them from is not teleported out a second time.</li>
     * </ul>
     */
    public static final class QuarantineBook {

        private final Set<Integer> quarantined = new LinkedHashSet<>();
        private final Set<Integer> triggered = new LinkedHashSet<>();

        /**
         * Quarantines {@code id} unless it already fired in this session.
         *
         * @return {@code true} when this call performed the quarantine, {@code false} when the
         *         dimension had already been quarantined before (one shot per dimension per session)
         */
        public boolean quarantine(int id) {
            if (!this.triggered.add(id)) {
                return false;
            }
            this.quarantined.add(id);
            return true;
        }

        /**
         * Lifts the active quarantine, e.g. because the player used {@code /infinity goto}.
         *
         * @return {@code true} when the dimension was quarantined
         */
        public boolean release(int id) {
            return this.quarantined.remove(id);
        }

        public boolean isQuarantined(int id) {
            return this.quarantined.contains(id);
        }

        /** Whether the guard already fired for {@code id} in this session (sticky, survives release). */
        public boolean hasTriggered(int id) {
            return this.triggered.contains(id);
        }

        /** Whether the guard may still quarantine {@code id} (the inverse of {@link #hasTriggered}). */
        public boolean canTrigger(int id) {
            return !this.triggered.contains(id);
        }

        /** The actively quarantined ids, in insertion order. */
        public Set<Integer> quarantined() {
            return Collections.unmodifiableSet(new LinkedHashSet<>(this.quarantined));
        }

        /** The ids the guard fired for in this session, in insertion order. */
        public Set<Integer> triggered() {
            return Collections.unmodifiableSet(new LinkedHashSet<>(this.triggered));
        }

        public void clear() {
            this.quarantined.clear();
            this.triggered.clear();
        }
    }
}
