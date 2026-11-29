package net.jhjack.infinity.server;

import java.util.Arrays;
import java.util.Locale;

/**
 * The Minecraft-free half of {@link LevelTickTimer}: the rolling per-dimension tick-cost arithmetic.
 *
 * <h2>Why it is extracted</h2>
 *
 * <p>{@link LevelTickTimer} itself runs inside {@code ServerLevel#tick} through a mixin, so it cannot
 * be unit-tested without a server. The two things that are easy to get wrong — the ring-buffer rolling
 * mean/max and the attribution share arithmetic — are pure and live here:
 *
 * <ul>
 *   <li>a {@link Ticker} keeps the last {@code capacity} samples in a fixed {@code long[]} ring, so
 *       recording one tick is an O(1) array store and the rolling mean is an O(1) division (the sum
 *       is maintained incrementally, never recomputed),</li>
 *   <li>{@link #share(double, double)} is the {@code cost / sum(costs)} used by the attribution
 *       decision, with the documented "a broken/empty measurement is 0, never NaN" rule,</li>
 *   <li>{@link #millis(long)} is the only nanoseconds→milliseconds conversion of the timer.</li>
 * </ul>
 *
 * <h2>Ring vs average</h2>
 *
 * <p>The average covers only the samples actually recorded (a freshly built level is judged on its
 * first sample instead of being diluted by an empty window), exactly like
 * {@link PerformanceGuardMath.Window}. This matters here: a dimension built one tick ago already
 * shows its true per-tick cost, and the attribution decision compares it with dimensions that have a
 * full window.
 */
public final class LevelTickMath {

    /** Nanoseconds in one millisecond (the comparisons are fractional). */
    public static final double NANOS_PER_MILLI = 1_000_000.0d;

    private LevelTickMath() {}

    /** Nanoseconds to milliseconds; a negative value is clamped to 0 (a broken clock is not "free"). */
    public static double millis(long nanos) {
        return Math.max(0L, nanos) / NANOS_PER_MILLI;
    }

    /**
     * {@code part / total}, with the safe edge cases of a live measurement:
     *
     * <ul>
     *   <li>{@code total <= 0} or a non-finite operand → {@code 0.0} (a sum of nothing is not
     *       "100 % of the cost", which would migrate the only level for free),</li>
     *   <li>a negative {@code part} is clamped to 0.</li>
     * </ul>
     */
    public static double share(double part, double total) {
        if (!Double.isFinite(part) || !Double.isFinite(total) || total <= 0.0d) {
            return 0.0d;
        }
        if (part <= 0.0d) {
            return 0.0d;
        }
        double ratio = part / total;
        return ratio > 1.0d ? 1.0d : ratio;
    }

    /** Formats one millisecond figure the way the guard logs do (never NaN/Infinity). */
    public static String format(double millisValue) {
        return Double.isFinite(millisValue) ? String.format(Locale.ROOT, "%.1f", millisValue) : "n/a";
    }

    /**
     * A fixed-capacity ring buffer of tick durations, in nanoseconds.
     *
     * <p>All mutating methods are O(1); the rolling mean and maximum are O(1) because the sum is
     * maintained incrementally and the maximum is tracked on the ring (a removed maximum is recomputed
     * lazily only when it is the sample being overwritten, which costs one pass over the window only
     * in that case). One instance exists per level, so the whole timer costs one array store + two
     * additions per level tick.
     */
    public static final class Ticker {

        private final long[] samples;
        private int cursor;
        private int size;
        private long sumNanos;
        private long maxNanos;
        private long lastNanos;

        public Ticker(int capacity) {
            if (capacity <= 0) {
                throw new IllegalArgumentException("tick window capacity must be positive, got "
                        + capacity);
            }
            this.samples = new long[capacity];
        }

        /** Records one level tick; a negative duration (broken clock) is clamped to 0. */
        public void add(long nanos) {
            long value = Math.max(0L, nanos);
            long removed = this.size == this.samples.length ? this.samples[this.cursor] : 0L;
            this.samples[this.cursor] = value;
            this.cursor = (this.cursor + 1) % this.samples.length;
            if (this.size < this.samples.length) {
                this.size++;
            }
            this.sumNanos += value - removed;
            this.lastNanos = value;
            if (value >= this.maxNanos) {
                this.maxNanos = value;
            } else if (removed == this.maxNanos && removed > value) {
                // The overwritten sample was the maximum: recompute it.
                long max = 0L;
                for (int i = 0; i < this.samples.length; i++) {
                    if (this.samples[i] > max) {
                        max = this.samples[i];
                    }
                }
                this.maxNanos = max;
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

        /** The rolling mean in milliseconds; {@code 0.0} while the window is empty. */
        public double rollingMillis() {
            return this.size == 0 ? 0.0d : millis(this.sumNanos) / this.size;
        }

        /** The most recent sample in milliseconds; {@code 0.0} before the first one. */
        public double lastMillis() {
            return millis(this.lastNanos);
        }

        /** The largest retained sample in milliseconds; {@code 0.0} while the window is empty. */
        public double maxMillis() {
            return this.size == 0 ? 0.0d : millis(this.maxNanos);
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
            this.sumNanos = 0L;
            this.maxNanos = 0L;
            this.lastNanos = 0L;
        }
    }
}
