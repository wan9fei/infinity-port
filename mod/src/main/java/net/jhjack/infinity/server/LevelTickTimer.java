package net.jhjack.infinity.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.core.DimensionIds;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Per-level wall-clock tick timing (M39): the measurement the guard needs to blame the right
 * dimension.
 *
 * <h2>The bug this fixes</h2>
 *
 * <p>Before M39 {@link PerformanceGuard} measured only the <b>global</b> server tick, then walked the
 * list of dimensions that currently hold a player and migrated the <b>first</b> one whose gates
 * (sustained lag, age, inside-time) passed. The 2026-11-24 second play-test log shows what that does:
 * at 20:21:41 the guard quarantined {@code dim_1755380796} (mspt 81.2) and moved three players out,
 * while the real cost was {@code dim_770826703} — 2,692 falling-block entities, mspt 159.9 — which was
 * only entity-cleaned sixteen seconds later (see
 * {@code docs/research/88-watchdog-cubic-burst-and-attribution.md}). The guard never
 * measured which dimension was expensive; it only knew <b>when</b> the server was slow.
 *
 * <p>This class measures the wall-clock cost of each {@code ServerLevel#tick} call (through
 * {@code ServerLevelTickTimingMixin}), including <b>levels with no players</b>. A level that has
 * nobody inside still pays chunk-source work for forced tickets and world generation; that cost must
 * be attributable too, otherwise the suspect is always "the dimension that happens to have a
 * spectator".
 *
 * <h2>Cost per tick (must stay tiny)</h2>
 *
 * <ul>
 *   <li>one {@link ConcurrentHashMap} lookup per begin/end on the <b>interned</b>
 *       {@link ResourceKey} of the level ({@code ServerLevel#dimension()} returns the same object
 *       every call, and {@code ResourceKey} has no string hash of its own: the map is an identity
 *       lookup, no allocation, no string concatenation),</li>
 *   <li>one {@code System.nanoTime()} call, two array/field writes and one {@code long} addition,</li>
 *   <li>no object is created per tick; the ring buffer is allocated once per level.</li>
 * </ul>
 *
 * <h2>Exception safety</h2>
 *
 * <p>The normal path and every early return are covered by the mixin's {@code @At("RETURN")} injection
 * (which matches every RETURN opcode) plus an idempotent {@code @At("TAIL")} call (see
 * {@code ServerLevelTickTimingMixin}; both end hooks call {@link #end(ServerLevel)}, and the second
 * one is a no-op). An <b>exception</b> thrown by the vanilla tick body skips all return injections;
 * {@link #begin(ServerLevel)} therefore detects the dangling start of the previous tick and records
 * the elapsed time as an abnormal sample, so a level that keeps throwing can neither leak an
 * unbounded measurement nor silently disappear from the diagnostics. (A throwing level tick ends the
 * server tick with a {@code ReportedException} anyway, so this is a belt-and-braces rule.)
 */
public final class LevelTickTimer {

    /** One measured level: the ring buffer of its recent tick durations. */
    private static final class Slot {
        private final LevelTickMath.Ticker ticker;
        private long startedAtNanos;
        private long abnormalTicks;

        private Slot(int capacity) {
            this.ticker = new LevelTickMath.Ticker(capacity);
        }
    }

    /** {@code ResourceKey} is interned in 26.3, so this map is keyed by the same object every tick. */
    private static final Map<ResourceKey<Level>, Slot> SLOTS = new ConcurrentHashMap<>();
    private static final AtomicLong TOTAL_MEASURED_NANOS = new AtomicLong();

    private LevelTickTimer() {}

    // ---------------------------------------------------------------------------------------
    // Setup
    // ---------------------------------------------------------------------------------------

    /** Drops every measurement; called when a server stops (the levels are gone with it). */
    public static void clear() {
        SLOTS.clear();
        TOTAL_MEASURED_NANOS.set(0L);
    }

    /** How many levels are tracked right now (diagnostics / tests). */
    public static int trackedLevels() {
        return SLOTS.size();
    }

    // ---------------------------------------------------------------------------------------
    // Begin / end (called from the mixin)
    // ---------------------------------------------------------------------------------------

    /**
     * Starts the measurement of one level tick.
     *
     * @param level the level whose {@code tick} is about to run
     */
    public static void begin(ServerLevel level) {
        if (level == null) {
            return;
        }
        begin(level.dimension());
    }

    /** The {@link ResourceKey} flavour, so the timer is testable without a {@code ServerLevel}. */
    public static void begin(ResourceKey<Level> key) {
        if (key == null) {
            return;
        }
        Slot slot = slot(key);
        long now = System.nanoTime();
        if (slot.startedAtNanos != 0L) {
            // The previous tick of this level never reached a return hook (exception). Record the
            // elapsed time as an abnormal sample instead of leaking it into this tick's measurement.
            long elapsed = now - slot.startedAtNanos;
            record(slot, elapsed);
            slot.abnormalTicks++;
        }
        slot.startedAtNanos = now;
    }

    /**
     * Records the duration of the level tick that {@code begin} started.
     *
     * <p>Idempotent per begin: a second call without an intervening begin does nothing, which is what
     * makes the {@code RETURN}+{@code TAIL} pair of the mixin safe at the final return opcode.
     */
    public static void end(ServerLevel level) {
        if (level == null) {
            return;
        }
        end(level.dimension());
    }

    /** The {@link ResourceKey} flavour of {@link #end(ServerLevel)}. */
    public static void end(ResourceKey<Level> key) {
        if (key == null) {
            return;
        }
        Slot slot = SLOTS.get(key);
        if (slot == null || slot.startedAtNanos == 0L) {
            return;
        }
        long elapsed = System.nanoTime() - slot.startedAtNanos;
        slot.startedAtNanos = 0L;
        record(slot, elapsed);
    }

    private static void record(Slot slot, long elapsedNanos) {
        slot.ticker.add(elapsedNanos);
        TOTAL_MEASURED_NANOS.addAndGet(Math.max(0L, elapsedNanos));
    }

    private static Slot slot(ResourceKey<Level> key) {
        Slot slot = SLOTS.get(key);
        if (slot != null) {
            return slot;
        }
        // Cold path: only the first tick of a level pays the config read and the allocation.
        return SLOTS.computeIfAbsent(key,
                ignored -> new Slot(GuardTuning.tickWindowTicks()));
    }

    // ---------------------------------------------------------------------------------------
    // Queries (O(1))
    // ---------------------------------------------------------------------------------------

    /** The rolling mean of the last window of level ticks, in milliseconds ({@code 0} before any). */
    public static double rollingMillis(ServerLevel level) {
        return level == null ? 0.0d : rollingMillis(level.dimension());
    }

    /** The {@link ResourceKey} flavour of {@link #rollingMillis(ServerLevel)}. */
    public static double rollingMillis(ResourceKey<Level> key) {
        Slot slot = key == null ? null : SLOTS.get(key);
        return slot == null ? 0.0d : slot.ticker.rollingMillis();
    }

    /** The most recent level tick of {@code id}, in milliseconds ({@code 0} before the first). */
    public static double lastMillis(int id) {
        return lastMillis(DimensionIds.keyOf(id));
    }

    /** The most recent level tick, in milliseconds. */
    public static double lastMillis(ResourceKey<Level> key) {
        Slot slot = key == null ? null : SLOTS.get(key);
        return slot == null ? 0.0d : slot.ticker.lastMillis();
    }

    /** The rolling mean of the last window of level ticks of dimension {@code id}. */
    public static double rollingMillis(int id) {
        return rollingMillis(DimensionIds.keyOf(id));
    }

    /** The maximum retained tick of this level, in milliseconds (diagnostics). */
    public static double maxMillis(ResourceKey<Level> key) {
        Slot slot = key == null ? null : SLOTS.get(key);
        return slot == null ? 0.0d : slot.ticker.maxMillis();
    }

    /** How many samples the window of this level holds (diagnostics). */
    public static int windowSize(ResourceKey<Level> key) {
        Slot slot = key == null ? null : SLOTS.get(key);
        return slot == null ? 0 : slot.ticker.size();
    }

    /** How many level ticks of this level were measured while a previous tick never returned. */
    public static long abnormalTicks(ResourceKey<Level> key) {
        Slot slot = key == null ? null : SLOTS.get(key);
        return slot == null ? 0L : slot.abnormalTicks;
    }

    /**
     * The sum of the current rolling means of every tracked level, in milliseconds.
     *
     * <p>This is the {@code sum(costs)} the attribution decision compares the top dimension against.
     */
    public static double totalMeasuredMillis() {
        double total = 0.0d;
        for (Slot slot : SLOTS.values()) {
            total += slot.ticker.rollingMillis();
        }
        return total;
    }

    /** The lifetime sum of measured level-tick durations, in milliseconds (diagnostics). */
    public static double lifetimeMeasuredMillis() {
        return LevelTickMath.millis(TOTAL_MEASURED_NANOS.get());
    }

    /** One entry of {@link #describeLevelTimings(int)}: a dimension key plus its rolling cost. */
    public record LevelTiming(ResourceKey<Level> key, double rollingMillis, double lastMillis,
                              double maxMillis, int windowSize, long abnormalTicks) {

        /** The readable name of this level ({@code infinity:dim_<id>} or the vanilla key). */
        public String name() {
            return this.key.identifier().toString();
        }
    }

    /**
     * The most expensive levels, sorted by rolling cost (cold path: allocates a list/records, only
     * called from the {@code /infinity perf} diagnostic line and the attribution decision's log).
     *
     * @param topN how many entries to return (0 or negative = every tracked level)
     */
    public static List<LevelTiming> topLevelTimings(int topN) {
        List<LevelTiming> all = new ArrayList<>(SLOTS.size());
        for (Map.Entry<ResourceKey<Level>, Slot> entry : SLOTS.entrySet()) {
            Slot slot = entry.getValue();
            all.add(new LevelTiming(entry.getKey(), slot.ticker.rollingMillis(),
                    slot.ticker.lastMillis(), slot.ticker.maxMillis(), slot.ticker.size(),
                    slot.abnormalTicks));
        }
        all.sort((left, right) -> Double.compare(right.rollingMillis(), left.rollingMillis()));
        if (topN > 0 && all.size() > topN) {
            return List.copyOf(all.subList(0, topN));
        }
        return List.copyOf(all);
    }

    /**
     * One line of per-level timings for the diagnostics, e.g.
     * {@code rolling20t=42.3 ms; top: infinity:dim_123=42.3(1t) infinity:dim_456=0.6(20t); total=43.2
     * ms (measured 1234.5 ms lifetime)}.
     *
     * @param topN how many levels to name in the "top" list
     */
    public static String describe(int topN) {
        List<LevelTiming> top = topLevelTimings(topN);
        StringBuilder line = new StringBuilder("rolling")
                .append(GuardTuning.tickWindowTicks()).append('t')
                .append(" top:");
        if (top.isEmpty()) {
            line.append(" none");
        } else {
            for (LevelTiming timing : top) {
                line.append(' ').append(timing.name())
                        .append('=').append(LevelTickMath.format(timing.rollingMillis()))
                        .append("(last=").append(LevelTickMath.format(timing.lastMillis()))
                        .append(",max=").append(LevelTickMath.format(timing.maxMillis()))
                        .append(',').append(timing.windowSize()).append('t');
                if (timing.abnormalTicks() > 0L) {
                    line.append(",abnormal=").append(timing.abnormalTicks());
                }
                line.append(')');
            }
        }
        line.append("; levels=").append(SLOTS.size())
                .append(" sum=").append(String.format(Locale.ROOT, "%.1f",
                        totalMeasuredMillis())).append(" ms")
                .append(" lifetime=").append(String.format(Locale.ROOT, "%.1f",
                        lifetimeMeasuredMillis())).append(" ms");
        return line.toString();
    }
}
