package net.jhjack.infinity.server;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The M39 tuning keys of the guard work of this round: per-dimension attribution, the falling-block
 * burst detector and the fast strict dropped-item cleanup.
 *
 * <h2>Why a separate owner class</h2>
 *
 * <p>{@link net.jhjack.infinity.InfinityConfig} already carries every pre-M39 knob and is a 2,700-line
 * class with one hand-written field + getter + config-file appender per key. The later rounds were
 * asked to use the generic {@link TuningSupport} layer instead: one {@code define(key, default,
 * comment)} per knob, memoised resolution (system property {@code infinity.<key>} → config file →
 * default), a config-file append of the missing key on first use, and a unit-test
 * {@link TuningSupport#override(String, Object)} hook. This class is the single owner of the guard's
 * new keys, so the attribution/entity work never has to touch {@code InfinityConfig} (which is shared
 * with other agents).
 *
 * <h2>Memoisation is mandatory (docs/research/84 §5)</h2>
 *
 * <p>The M38 crash happened because a per-block hot path read {@code config/infinity.properties}
 * through the non-caching {@code integerSetting}. Everything here is memoised by
 * {@link TuningSupport}, and the hot paths of this round therefore only pay a
 * {@code ConcurrentHashMap} lookup (no file I/O, no parsing, no string concatenation):
 *
 * <ul>
 *   <li>{@code GravityFreezeRadius.freeze} reads {@link #fallingBurstKill()} and
 *       {@link #fallingBurstThawRadius()} while a gravity block may still fall;</li>
 *   <li>{@code FallBurstTracker.countEntity} reads <b>nothing</b> (only the two cached booleans are
 *       read once per level tick); it is the pure counter;</li>
 *   <li>{@code GravityTickGuard.thawAround} reads the hold radius only on a player block edit.</li>
 * </ul>
 *
 * <h2>0 / negative semantics</h2>
 *
 * <ul>
 *   <li>{@code guard.perDimensionAttribution=false} restores the pre-M39 guard path byte for byte
 *       (the A/B switch; {@code PerformanceGuard} keeps both code paths alive),</li>
 *   <li>{@code guard.attributionMinMillis} / {@code guard.attributionMinShare}: a top dimension whose
 *       cost is below them is never migrated; {@code 0} disables the respective gate,</li>
 *   <li>{@code guard.fallingBurstMinEntities} or {@code guard.fallingBurstCubicFactor} {@code <= 0}
 *       disarms the burst detector ({@code guard.fallingBurstKill=true} alone is not enough: the
 *       detector needs both a count and a shape gate),</li>
 *   <li>{@code guard.fallingBurstHoldTicks=0} disables the post-kill protection window,</li>
 *   <li>{@code guard.fallingBurstThawRadius=0} is the documented default: during the hold a player
 *       edit must <b>not</b> thaw a batch of frozen gravity blocks; a positive radius is the "hole"
 *       around the editing player</li>
 *   <li>{@code guard.itemFastThreshold=0} (or {@code guard.itemFastCleanup=false}) disables the
 *       fast path; {@code guard.itemFastKeepRadius=0} keeps only player-thrown items.</li>
 * </ul>
 */
public final class GuardTuning {

    // ---------------------------------------------------------------------------------------
    // A. Per-dimension tick cost attribution
    // ---------------------------------------------------------------------------------------

    /** Master switch of the M39 per-dimension attribution (false = pre-M39 guard path). */
    public static final String PER_DIMENSION_ATTRIBUTION_KEY = "guard.perDimensionAttribution";
    /** Rolling window length of {@code LevelTickTimer}, in ticks. */
    public static final String TICK_WINDOW_TICKS_KEY = "guard.tickWindowTicks";
    /** The minimum share of the summed tick cost a dimension must own to be "the suspect". */
    public static final String ATTRIBUTION_MIN_SHARE_KEY = "guard.attributionMinShare";
    /** The minimum rolling cost (ms) a dimension must have to be "the suspect". */
    public static final String ATTRIBUTION_MIN_MILLIS_KEY = "guard.attributionMinMillis";

    // ---------------------------------------------------------------------------------------
    // B. Falling-block cubic burst + immediate kill + hold
    // ---------------------------------------------------------------------------------------

    /** Master switch of the falling-block burst detector/killer. */
    public static final String FALLING_BURST_KILL_KEY = "guard.fallingBurstKill";
    /** The absolute count gate of one level tick's falling-entity ticks. */
    public static final String FALLING_BURST_MIN_ENTITIES_KEY = "guard.fallingBurstMinEntities";
    /** The cubic coefficient: {@code n >= factor * elapsed^3}. */
    public static final String FALLING_BURST_CUBIC_FACTOR_KEY = "guard.fallingBurstCubicFactor";
    /** Whether the measured fast-onset criterion (b) is enabled. */
    public static final String FALLING_BURST_FAST_ONSET_KEY = "guard.fallingBurstFastOnset";
    /** (b) net growth of the ticking-falling count required inside one growth window. */
    public static final String FALLING_BURST_GROWTH_PER_WINDOW_KEY = "guard.fallingBurstGrowthPerWindow";
    /** (b) the growth window, in level ticks. */
    public static final String FALLING_BURST_FAST_WINDOW_TICKS_KEY = "guard.fallingBurstFastWindowTicks";
    /** How many level ticks of history the burst detector keeps. */
    public static final String FALLING_BURST_WINDOW_TICKS_KEY = "guard.fallingBurstWindowTicks";
    /** How long (level ticks) frozen gravity blocks stay frozen after a burst kill. */
    public static final String FALLING_BURST_HOLD_TICKS_KEY = "guard.fallingBurstHoldTicks";
    /** The thaw hole radius during the hold window; {@code 0} = no player-edit thaw at all. */
    public static final String FALLING_BURST_THAW_RADIUS_KEY = "guard.fallingBurstThawRadius";

    // ---------------------------------------------------------------------------------------
    // C. Fast strict dropped-item cleanup
    // ---------------------------------------------------------------------------------------

    /** Master switch of the fast dropped-item cleanup. */
    public static final String ITEM_FAST_CLEANUP_KEY = "guard.itemFastCleanup";
    /** The ticking-item count that arms the fast cleanup (inclusive; {@code 0} disables it). */
    public static final String ITEM_FAST_THRESHOLD_KEY = "guard.itemFastThreshold";
    /** How often (server ticks) the O(1) count is checked. */
    public static final String ITEM_FAST_INTERVAL_TICKS_KEY = "guard.itemFastIntervalTicks";
    /** The strict keep radius of the fast path, in blocks. */
    public static final String ITEM_FAST_KEEP_RADIUS_KEY = "guard.itemFastKeepRadius";

    // ---------------------------------------------------------------------------------------
    // Documented defaults / ranges
    // ---------------------------------------------------------------------------------------

    /** Default of {@link #tickWindowTicks()}: one second at 20 TPS. */
    public static final int DEFAULT_TICK_WINDOW_TICKS = 20;
    /** Default of {@link #attributionMinShare()}. */
    public static final double DEFAULT_ATTRIBUTION_MIN_SHARE = 0.25d;
    /** Default of {@link #attributionMinMillis()}. */
    public static final double DEFAULT_ATTRIBUTION_MIN_MILLIS = 20.0d;
    /** Default of {@link #fallingBurstMinEntities()}. */
    public static final int DEFAULT_FALLING_BURST_MIN_ENTITIES = 200;
    /** Default of {@link #fallingBurstCubicFactor()}: 0.001 * elapsed^3. */
    public static final double DEFAULT_FALLING_BURST_CUBIC_FACTOR = 0.001d;
    /** Default of {@link #fallingBurstFastOnset()}: the criterion that fires on the measured first wave. */
    public static final boolean DEFAULT_FALLING_BURST_FAST_ONSET = true;
    /** Default of {@link #fallingBurstGrowthPerWindow()} (200 net new ticking falling entities / second). */
    public static final int DEFAULT_FALLING_BURST_GROWTH_PER_WINDOW = 200;
    /** Default of {@link #fallingBurstFastWindowTicks()}: one second at 20 TPS. */
    public static final int DEFAULT_FALLING_BURST_FAST_WINDOW_TICKS = 20;
    /** Default of {@link #fallingBurstWindowTicks()}: six seconds at 20 TPS. */
    public static final int DEFAULT_FALLING_BURST_WINDOW_TICKS = 120;
    /** Default of {@link #fallingBurstHoldTicks()}: five seconds at 20 TPS. */
    public static final int DEFAULT_FALLING_BURST_HOLD_TICKS = 100;
    /** Default of {@link #fallingBurstThawRadius()} (documented "no thaw during the hold"). */
    public static final int DEFAULT_FALLING_BURST_THAW_RADIUS = 0;
    /** Default of {@link #itemFastThreshold()}. */
    public static final int DEFAULT_ITEM_FAST_THRESHOLD = 200;
    /** Default of {@link #itemFastIntervalTicks()}: one second at 20 TPS. */
    public static final int DEFAULT_ITEM_FAST_INTERVAL_TICKS = 20;
    /** Default of {@link #itemFastKeepRadius()}: two blocks, much stricter than the M37 16-block rule. */
    public static final int DEFAULT_ITEM_FAST_KEEP_RADIUS = 2;

    static {
        // Registering every key here means the config file gets one discoverable block with the
        // documented default and comment the first time any of them is resolved
        // (TuningSupport.materialise() appends the missing keys).
        TuningSupport.define(PER_DIMENSION_ATTRIBUTION_KEY, "true",
                "measure the tick cost of every built infinity dimension and only migrate the "
                        + "dimension that owns >= attributionMinShare of the measured cost "
                        + "(false = the pre-M39 'first lagging dimension with a player' guard)");
        TuningSupport.define(TICK_WINDOW_TICKS_KEY, "20",
                "rolling window (ticks) of the per-dimension tick-cost timer (default 20 = 1 s); "
                        + "costs are O(1) rolling means, no scan per tick");
        TuningSupport.define(ATTRIBUTION_MIN_SHARE_KEY, "0.25",
                "a dimension is only migrated when it owns at least this share (0..1) of the summed "
                        + "infinity-dimension tick cost; a lower top share means the lag is not "
                        + "attributable to one dimension and nobody is moved this episode");
        TuningSupport.define(ATTRIBUTION_MIN_MILLIS_KEY, "20",
                "a dimension is only migrated when its rolling tick cost is at least this many "
                        + "milliseconds (20 = 40 % of a 50 ms/MSPT tick); 0 disables the gate");
        TuningSupport.define(FALLING_BURST_KILL_KEY, "true",
                "kill a falling-block-entity burst immediately (no MSPT window, no hasTriggered/"
                        + "settled gates) and freeze the dimension's gravity blocks for "
                        + "fallingBurstHoldTicks ticks");
        TuningSupport.define(FALLING_BURST_MIN_ENTITIES_KEY, "200",
                "the absolute count gate of the cubic burst detector: one level tick must tick at "
                        + "least this many FallingBlockEntity instances before the shape test runs; "
                        + "<= 0 disarms the detector");
        TuningSupport.define(FALLING_BURST_CUBIC_FACTOR_KEY, "0.001",
                "the cubic coefficient of burst criterion (a): n >= factor * elapsed^3 (elapsed in "
                        + "level ticks from the start of the monotonic rise); <= 0 disables (a)");
        TuningSupport.define(FALLING_BURST_FAST_ONSET_KEY, "true",
                "the fast-onset burst criterion (b), added after the 2026-11-24 evidence: the real "
                        + "sand storms are a single huge first wave, not cubic growth; (b) fires when "
                        + "n >= fallingBurstMinEntities and the net growth over the last "
                        + "fallingBurstFastWindowTicks is >= fallingBurstGrowthPerWindow");
        TuningSupport.define(FALLING_BURST_GROWTH_PER_WINDOW_KEY, "200",
                "(b) net new ticking falling entities required inside one fast window (200 = the "
                        + "measured first wave of ~10k entities is caught inside the first second, "
                        + "before fallingBlockMaxPerTick is saturated long enough to lag); <= 0 "
                        + "disables (b)");
        TuningSupport.define(FALLING_BURST_FAST_WINDOW_TICKS_KEY, "20",
                "(b) the growth window in level ticks (20 = 1 s): deliberately much shorter than the "
                        + "cubic sample window so the kill is immediate");
        TuningSupport.define(FALLING_BURST_WINDOW_TICKS_KEY, "120",
                "how many level ticks of falling-entity counts the burst detector keeps (window of "
                        + "the sample series; 120 = 6 s at 20 TPS)");
        TuningSupport.define(FALLING_BURST_HOLD_TICKS_KEY, "100",
                "after a burst kill, every gravity block of that dimension stays frozen for this "
                        + "many level ticks (100 = 5 s); 0 disables the protection window");
        TuningSupport.define(FALLING_BURST_THAW_RADIUS_KEY, "0",
                "during the post-burst hold a player edit thaws frozen gravity blocks only within "
                        + "this radius (blocks); 0 = the documented default, no batch thaw at all");
        TuningSupport.define(ITEM_FAST_CLEANUP_KEY, "true",
                "check the ticking ItemEntity count of every dimension that has players once per "
                        + "itemFastIntervalTicks and clean strictly when it reaches "
                        + "itemFastThreshold (in place, no migration, no quarantine)");
        TuningSupport.define(ITEM_FAST_THRESHOLD_KEY, "200",
                "the ticking ItemEntity count that triggers the fast strict cleanup (inclusive); "
                        + "<= 0 disables the fast path");
        TuningSupport.define(ITEM_FAST_INTERVAL_TICKS_KEY, "20",
                "how often (server ticks) the O(1) ticking-item count is checked (20 = once per "
                        + "second)");
        TuningSupport.define(ITEM_FAST_KEEP_RADIUS_KEY, "2",
                "the fast cleanup keeps only player-thrown items and items within this many blocks "
                        + "of a player (2 = much stricter than the M37 performanceGuardEntityKeepRadius "
                        + "of 16)");
    }

    private GuardTuning() {}

    /** Forces the registered keys into {@code config/infinity.properties} (startup, cold path). */
    public static void materialise() {
        TuningSupport.materialise();
    }

    // ---------------------------------------------------------------------------------------
    // A. Attribution
    // ---------------------------------------------------------------------------------------

    /** Whether the M39 per-dimension attribution is on (false = the pre-M39 guard path). */
    public static boolean perDimensionAttribution() {
        return TuningSupport.flag(PER_DIMENSION_ATTRIBUTION_KEY, true);
    }

    /** Rolling window length of {@code LevelTickTimer}, in ticks. */
    public static int tickWindowTicks() {
        return TuningSupport.integer(TICK_WINDOW_TICKS_KEY, DEFAULT_TICK_WINDOW_TICKS, 1, 600);
    }

    /** The minimum share of the summed tick cost the suspect must own; clamped to 0..1. */
    public static double attributionMinShare() {
        return TuningSupport.decimal(ATTRIBUTION_MIN_SHARE_KEY, DEFAULT_ATTRIBUTION_MIN_SHARE, 0.0d,
                1.0d);
    }

    /** The minimum rolling cost in milliseconds of the suspect; clamped to 0..10,000. */
    public static double attributionMinMillis() {
        return TuningSupport.decimal(ATTRIBUTION_MIN_MILLIS_KEY, DEFAULT_ATTRIBUTION_MIN_MILLIS,
                0.0d, 10_000.0d);
    }

    // ---------------------------------------------------------------------------------------
    // B. Falling-block burst + hold
    // ---------------------------------------------------------------------------------------

    /** Whether the falling-block burst detector/killer is on. */
    public static boolean fallingBurstKill() {
        return TuningSupport.flag(FALLING_BURST_KILL_KEY, true);
    }

    /** The absolute count gate of the burst detector. */
    public static int fallingBurstMinEntities() {
        return TuningSupport.integer(FALLING_BURST_MIN_ENTITIES_KEY,
                DEFAULT_FALLING_BURST_MIN_ENTITIES, 0, 1_000_000);
    }

    /** The cubic coefficient of burst criterion (a). */
    public static double fallingBurstCubicFactor() {
        return TuningSupport.decimal(FALLING_BURST_CUBIC_FACTOR_KEY,
                DEFAULT_FALLING_BURST_CUBIC_FACTOR, 0.0d, 1_000.0d);
    }

    /** Whether the measured fast-onset criterion (b) is enabled. */
    public static boolean fallingBurstFastOnset() {
        return TuningSupport.flag(FALLING_BURST_FAST_ONSET_KEY, true);
    }

    /** (b) the net growth of ticking falling entities required inside one fast window. */
    public static int fallingBurstGrowthPerWindow() {
        return TuningSupport.integer(FALLING_BURST_GROWTH_PER_WINDOW_KEY,
                DEFAULT_FALLING_BURST_GROWTH_PER_WINDOW, 0, 1_000_000);
    }

    /** (b) the growth window in level ticks. */
    public static int fallingBurstFastWindowTicks() {
        return TuningSupport.integer(FALLING_BURST_FAST_WINDOW_TICKS_KEY,
                DEFAULT_FALLING_BURST_FAST_WINDOW_TICKS, 1, 2_400);
    }

    /** How many level ticks of counts the burst detector keeps. */
    public static int fallingBurstWindowTicks() {
        return TuningSupport.integer(FALLING_BURST_WINDOW_TICKS_KEY,
                DEFAULT_FALLING_BURST_WINDOW_TICKS, 4, 2_400);
    }

    /** How long (level ticks) the post-burst hold lasts. */
    public static int fallingBurstHoldTicks() {
        return TuningSupport.integer(FALLING_BURST_HOLD_TICKS_KEY,
                DEFAULT_FALLING_BURST_HOLD_TICKS, 0, 24_000);
    }

    /** The thaw hole radius during the hold; {@code 0} = no player-edit thaw. */
    public static int fallingBurstThawRadius() {
        return TuningSupport.integer(FALLING_BURST_THAW_RADIUS_KEY,
                DEFAULT_FALLING_BURST_THAW_RADIUS, 0, 64);
    }

    /** Whether the burst detector has at least one enabled criterion and the mandatory count gate. */
    public static boolean fallingBurstArmed() {
        if (!fallingBurstKill() || fallingBurstMinEntities() <= 0) {
            return false;
        }
        return fallingBurstCubicFactor() > 0.0d
                || (fallingBurstFastOnset() && fallingBurstGrowthPerWindow() > 0);
    }

    // ---------------------------------------------------------------------------------------
    // C. Fast item cleanup
    // ---------------------------------------------------------------------------------------

    /** Whether the fast dropped-item cleanup is on. */
    public static boolean itemFastCleanup() {
        return TuningSupport.flag(ITEM_FAST_CLEANUP_KEY, true);
    }

    /** The ticking-item count that arms the fast cleanup (inclusive). */
    public static int itemFastThreshold() {
        return TuningSupport.integer(ITEM_FAST_THRESHOLD_KEY, DEFAULT_ITEM_FAST_THRESHOLD,
                0, 1_000_000);
    }

    /** How often (server ticks) the O(1) item count is checked. */
    public static int itemFastIntervalTicks() {
        return TuningSupport.integer(ITEM_FAST_INTERVAL_TICKS_KEY,
                DEFAULT_ITEM_FAST_INTERVAL_TICKS, 1, 2_400);
    }

    /** The strict keep radius of the fast path, in blocks. */
    public static int itemFastKeepRadius() {
        return TuningSupport.integer(ITEM_FAST_KEEP_RADIUS_KEY, DEFAULT_ITEM_FAST_KEEP_RADIUS,
                0, 64);
    }

    /** Whether the fast item path is armed (switch on and a positive threshold). */
    public static boolean itemFastArmed() {
        return itemFastCleanup() && itemFastThreshold() > 0;
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /** One line describing the effective M39 guard policy, for the startup log / {@code /infinity perf}. */
    public static String describePolicy() {
        if (!perDimensionAttribution()) {
            return "per-dimension attribution OFF (guard.perDimensionAttribution=false): the pre-M39 "
                    + "'first lagging dimension with a player is migrated' guard runs unchanged";
        }
        return "per-dimension attribution ON: suspect = highest rolling tick cost measured by "
                + "LevelTickTimer over " + tickWindowTicks() + " tick(s); migrate it only when its "
                + "cost >= " + format(attributionMinMillis()) + " ms and its share of the summed "
                + "infinity-dimension cost >= " + format(attributionMinShare())
                + "; a dimension with entity pressure (falling burst hold / >= "
                + fallingBurstMinEntities() + " falling ticks / >= " + itemFastThreshold()
                + " item ticks) is cleaned in place and never migrated in that episode; "
                + "falling burst = (cubic: n >= " + format(fallingBurstCubicFactor())
                + "*(t-t0)^3 with 2nd diff > 0) OR (fast onset: n >= "
                + fallingBurstMinEntities() + " and net growth >= "
                + fallingBurstGrowthPerWindow() + " over " + fallingBurstFastWindowTicks()
                + " tick(s)); kill + " + fallingBurstHoldTicks() + "-tick hold; fast item cleanup = "
                + ">= " + itemFastThreshold() + " ticking items checked every "
                + itemFastIntervalTicks() + " tick(s), keep radius " + itemFastKeepRadius()
                + " block(s) + player-thrown items";
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }
}
