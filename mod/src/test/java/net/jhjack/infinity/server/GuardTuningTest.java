package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M39 guard tuning keys ({@link GuardTuning}): every key of the task's configuration table must
 * resolve to its documented default through the memoised {@link TuningSupport} layer, be overridable
 * for tests, clamp out-of-range values and keep the {@code 0/negative = off} semantics.
 *
 * <p>This is also the regression test of the docs/research/84 §5 lesson: the values here must never
 * be resolved by a per-block hot path (that is what crashed the M38 server at ~5 s per chunk); the
 * getters are only {@link TuningSupport} cache lookups after the first read.
 */
class GuardTuningTest {

    @BeforeEach
    void clear() {
        TuningSupport.clearOverrides();
    }

    @AfterEach
    void clearAfter() {
        TuningSupport.clearOverrides();
        for (String key : new String[] {GuardTuning.TICK_WINDOW_TICKS_KEY,
                GuardTuning.ATTRIBUTION_MIN_SHARE_KEY, GuardTuning.ATTRIBUTION_MIN_MILLIS_KEY,
                GuardTuning.ITEM_FAST_INTERVAL_TICKS_KEY, GuardTuning.ITEM_FAST_KEEP_RADIUS_KEY,
                GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY}) {
            System.clearProperty(TuningSupport.PROPERTY_PREFIX + key);
        }
    }

    @Test
    @DisplayName("every key resolves to the documented default")
    void everyKeyHasTheDocumentedDefault() {
        assertTrue(GuardTuning.perDimensionAttribution());
        assertEquals(20, GuardTuning.tickWindowTicks());
        assertEquals(0.25d, GuardTuning.attributionMinShare(), 1e-9);
        assertEquals(20.0d, GuardTuning.attributionMinMillis(), 1e-9);
        assertTrue(GuardTuning.fallingBurstKill());
        assertEquals(200, GuardTuning.fallingBurstMinEntities());
        assertEquals(0.001d, GuardTuning.fallingBurstCubicFactor(), 1e-12);
        assertTrue(GuardTuning.fallingBurstFastOnset(), "the measured first-wave criterion is on");
        assertEquals(200, GuardTuning.fallingBurstGrowthPerWindow());
        assertEquals(20, GuardTuning.fallingBurstFastWindowTicks(), "1 s onset reaction");
        assertEquals(120, GuardTuning.fallingBurstWindowTicks(), "6 s sample window");
        assertEquals(100, GuardTuning.fallingBurstHoldTicks(), "5 s post-kill hold");
        assertEquals(0, GuardTuning.fallingBurstThawRadius(), "0 = no batch thaw during the hold");
        assertTrue(GuardTuning.itemFastCleanup());
        assertEquals(200, GuardTuning.itemFastThreshold());
        assertEquals(20, GuardTuning.itemFastIntervalTicks());
        assertEquals(2, GuardTuning.itemFastKeepRadius(), "stricter than the M37 16-block radius");
    }

    @Test
    @DisplayName("every key can be overridden through TuningSupport")
    void everyKeyCanBeOverridden() {
        TuningSupport.override(GuardTuning.PER_DIMENSION_ATTRIBUTION_KEY, false);
        assertFalse(GuardTuning.perDimensionAttribution());
        TuningSupport.override(GuardTuning.TICK_WINDOW_TICKS_KEY, 7);
        assertEquals(7, GuardTuning.tickWindowTicks());
        TuningSupport.override(GuardTuning.ATTRIBUTION_MIN_SHARE_KEY, 0.4d);
        assertEquals(0.4d, GuardTuning.attributionMinShare(), 1e-9);
        TuningSupport.override(GuardTuning.ATTRIBUTION_MIN_MILLIS_KEY, 33.0d);
        assertEquals(33.0d, GuardTuning.attributionMinMillis(), 1e-9);
        TuningSupport.override(GuardTuning.FALLING_BURST_KILL_KEY, false);
        assertFalse(GuardTuning.fallingBurstKill());
        TuningSupport.override(GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY, 600);
        assertEquals(600, GuardTuning.fallingBurstMinEntities());
        TuningSupport.override(GuardTuning.FALLING_BURST_CUBIC_FACTOR_KEY, 0.002d);
        assertEquals(0.002d, GuardTuning.fallingBurstCubicFactor(), 1e-12);
        TuningSupport.override(GuardTuning.FALLING_BURST_FAST_ONSET_KEY, false);
        assertFalse(GuardTuning.fallingBurstFastOnset());
        TuningSupport.override(GuardTuning.FALLING_BURST_GROWTH_PER_WINDOW_KEY, 50);
        assertEquals(50, GuardTuning.fallingBurstGrowthPerWindow());
        TuningSupport.override(GuardTuning.FALLING_BURST_FAST_WINDOW_TICKS_KEY, 10);
        assertEquals(10, GuardTuning.fallingBurstFastWindowTicks());
        TuningSupport.override(GuardTuning.FALLING_BURST_WINDOW_TICKS_KEY, 240);
        assertEquals(240, GuardTuning.fallingBurstWindowTicks());
        TuningSupport.override(GuardTuning.FALLING_BURST_HOLD_TICKS_KEY, 20);
        assertEquals(20, GuardTuning.fallingBurstHoldTicks());
        TuningSupport.override(GuardTuning.FALLING_BURST_THAW_RADIUS_KEY, 4);
        assertEquals(4, GuardTuning.fallingBurstThawRadius());
        TuningSupport.override(GuardTuning.ITEM_FAST_CLEANUP_KEY, false);
        assertFalse(GuardTuning.itemFastCleanup());
        TuningSupport.override(GuardTuning.ITEM_FAST_THRESHOLD_KEY, 50);
        assertEquals(50, GuardTuning.itemFastThreshold());
        TuningSupport.override(GuardTuning.ITEM_FAST_INTERVAL_TICKS_KEY, 5);
        assertEquals(5, GuardTuning.itemFastIntervalTicks());
        TuningSupport.override(GuardTuning.ITEM_FAST_KEEP_RADIUS_KEY, 1);
        assertEquals(1, GuardTuning.itemFastKeepRadius());
    }

    @Test
    @DisplayName("the key names are the documented config-file keys")
    void theKeyNamesMatchTheConfigurationTable() {
        assertEquals("guard.perDimensionAttribution", GuardTuning.PER_DIMENSION_ATTRIBUTION_KEY);
        assertEquals("guard.tickWindowTicks", GuardTuning.TICK_WINDOW_TICKS_KEY);
        assertEquals("guard.attributionMinShare", GuardTuning.ATTRIBUTION_MIN_SHARE_KEY);
        assertEquals("guard.attributionMinMillis", GuardTuning.ATTRIBUTION_MIN_MILLIS_KEY);
        assertEquals("guard.fallingBurstKill", GuardTuning.FALLING_BURST_KILL_KEY);
        assertEquals("guard.fallingBurstMinEntities", GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY);
        assertEquals("guard.fallingBurstCubicFactor", GuardTuning.FALLING_BURST_CUBIC_FACTOR_KEY);
        assertEquals("guard.fallingBurstFastOnset", GuardTuning.FALLING_BURST_FAST_ONSET_KEY);
        assertEquals("guard.fallingBurstGrowthPerWindow",
                GuardTuning.FALLING_BURST_GROWTH_PER_WINDOW_KEY);
        assertEquals("guard.fallingBurstFastWindowTicks",
                GuardTuning.FALLING_BURST_FAST_WINDOW_TICKS_KEY);
        assertEquals("guard.fallingBurstWindowTicks", GuardTuning.FALLING_BURST_WINDOW_TICKS_KEY);
        assertEquals("guard.fallingBurstHoldTicks", GuardTuning.FALLING_BURST_HOLD_TICKS_KEY);
        assertEquals("guard.fallingBurstThawRadius", GuardTuning.FALLING_BURST_THAW_RADIUS_KEY);
        assertEquals("guard.itemFastCleanup", GuardTuning.ITEM_FAST_CLEANUP_KEY);
        assertEquals("guard.itemFastThreshold", GuardTuning.ITEM_FAST_THRESHOLD_KEY);
        assertEquals("guard.itemFastIntervalTicks", GuardTuning.ITEM_FAST_INTERVAL_TICKS_KEY);
        assertEquals("guard.itemFastKeepRadius", GuardTuning.ITEM_FAST_KEEP_RADIUS_KEY);
        // Distinctness: a copy-paste of one key constant would silently merge two knobs.
        assertNotEquals(GuardTuning.TICK_WINDOW_TICKS_KEY, GuardTuning.FALLING_BURST_WINDOW_TICKS_KEY);
        assertNotEquals(GuardTuning.FALLING_BURST_FAST_WINDOW_TICKS_KEY,
                GuardTuning.FALLING_BURST_WINDOW_TICKS_KEY);
        assertNotEquals(GuardTuning.FALLING_BURST_GROWTH_PER_WINDOW_KEY,
                GuardTuning.ITEM_FAST_THRESHOLD_KEY);
    }

    @Test
    @DisplayName("out-of-range values are clamped with the documented bounds")
    void outOfRangeValuesAreClamped() {
        // The TuningSupport override hook deliberately stores raw test values (no clamp), so the
        // clamp is exercised through the production resolution path: a system property follows the
        // same parse/clamp as the config file.
        setProperty(GuardTuning.TICK_WINDOW_TICKS_KEY, "0");
        assertEquals(1, GuardTuning.tickWindowTicks(), "a zero-tick window is clamped to 1");
        setProperty(GuardTuning.TICK_WINDOW_TICKS_KEY, "10000");
        assertEquals(600, GuardTuning.tickWindowTicks());
        setProperty(GuardTuning.ATTRIBUTION_MIN_SHARE_KEY, "2.0");
        assertEquals(1.0d, GuardTuning.attributionMinShare(), 1e-9);
        setProperty(GuardTuning.ATTRIBUTION_MIN_SHARE_KEY, "-1.0");
        assertEquals(0.0d, GuardTuning.attributionMinShare(), 1e-9);
        setProperty(GuardTuning.ATTRIBUTION_MIN_MILLIS_KEY, "-5.0");
        assertEquals(0.0d, GuardTuning.attributionMinMillis(), 1e-9);
        setProperty(GuardTuning.ITEM_FAST_INTERVAL_TICKS_KEY, "0");
        assertEquals(1, GuardTuning.itemFastIntervalTicks());
        setProperty(GuardTuning.ITEM_FAST_KEEP_RADIUS_KEY, "999");
        assertEquals(64, GuardTuning.itemFastKeepRadius());
        setProperty(GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY, "-1");
        assertEquals(0, GuardTuning.fallingBurstMinEntities(), "0 documents 'detector off'");
    }

    private static void setProperty(String key, String value) {
        System.setProperty(TuningSupport.PROPERTY_PREFIX + key, value);
        // Drop the memoised value of any previous resolution of the same key.
        TuningSupport.invalidate(key);
    }

    @Test
    @DisplayName("the burst detector is armed only with a positive count gate and one criterion")
    void fallingBurstArmingTruthTable() {
        assertTrue(GuardTuning.fallingBurstArmed(), "shipped defaults arm it");
        TuningSupport.override(GuardTuning.FALLING_BURST_KILL_KEY, false);
        assertFalse(GuardTuning.fallingBurstArmed(), "guard.fallingBurstKill=false disarms everything");
        TuningSupport.clearOverrides();

        TuningSupport.override(GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY, 0);
        assertFalse(GuardTuning.fallingBurstArmed(), "a non-positive count gate is 'off'");
        TuningSupport.clearOverrides();

        TuningSupport.override(GuardTuning.FALLING_BURST_CUBIC_FACTOR_KEY, 0.0d);
        assertTrue(GuardTuning.fallingBurstArmed(), "the fast-onset criterion still arms it");
        TuningSupport.override(GuardTuning.FALLING_BURST_GROWTH_PER_WINDOW_KEY, 0);
        assertFalse(GuardTuning.fallingBurstArmed(), "both criteria off -> disarmed");
        TuningSupport.clearOverrides();

        TuningSupport.override(GuardTuning.FALLING_BURST_FAST_ONSET_KEY, false);
        TuningSupport.override(GuardTuning.FALLING_BURST_CUBIC_FACTOR_KEY, 0.0d);
        assertFalse(GuardTuning.fallingBurstArmed());
        TuningSupport.override(GuardTuning.FALLING_BURST_CUBIC_FACTOR_KEY, 0.001d);
        assertTrue(GuardTuning.fallingBurstArmed(), "cubic alone arms it");
    }

    @Test
    @DisplayName("the fast item path arms on the switch plus a positive threshold")
    void itemFastArming() {
        assertTrue(GuardTuning.itemFastArmed());
        TuningSupport.override(GuardTuning.ITEM_FAST_CLEANUP_KEY, false);
        assertFalse(GuardTuning.itemFastArmed());
        TuningSupport.override(GuardTuning.ITEM_FAST_CLEANUP_KEY, true);
        TuningSupport.override(GuardTuning.ITEM_FAST_THRESHOLD_KEY, 0);
        assertFalse(GuardTuning.itemFastArmed(), "threshold 0 disables the fast path");
    }

    @Test
    @DisplayName("describePolicy states the effective rules and honours the A/B switch")
    void thePolicyDescriptionReflectsTheConfiguration() {
        String defaults = GuardTuning.describePolicy();
        assertTrue(defaults.contains("per-dimension attribution ON"), defaults);
        assertTrue(defaults.contains("cubic"), defaults);
        assertTrue(defaults.contains("fast onset"), defaults);
        assertTrue(defaults.contains("kill + 100-tick hold"), defaults);
        TuningSupport.override(GuardTuning.PER_DIMENSION_ATTRIBUTION_KEY, false);
        String legacy = GuardTuning.describePolicy();
        assertTrue(legacy.contains("per-dimension attribution OFF"), legacy);
        assertTrue(legacy.contains("pre-M39"), legacy);
    }
}
