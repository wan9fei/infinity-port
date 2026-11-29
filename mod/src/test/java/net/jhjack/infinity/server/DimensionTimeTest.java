package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-JVM tests for {@link DimensionTime}'s clock maths.
 *
 * <p>No {@code ServerLevel}, {@code MinecraftServer} or environment attribute is constructed: the
 * methods exercised here only take the spec's {@code ticksPerDay} / {@code fixedTime} /
 * {@code fixedTimeValue} and primitive tick counters, which is exactly the part that must stay
 * testable without launching the game.
 */
class DimensionTimeTest {

    private static final double VANILLA = DimensionTime.VANILLA_TICKS_PER_DAY;

    @Test
    @DisplayName("vanilla 24000-tick day advances the clock at rate 1")
    void vanillaDayHasRateOne() {
        assertEquals(1.0f, DimensionTime.stepFor(24000.0, false), 1.0e-7f);
    }

    @Test
    @DisplayName("day length scales the rate: 48000 -> 1/2, 12000 -> 2")
    void rateIsInverseDayLength() {
        assertEquals(0.5f, DimensionTime.stepFor(48000.0, false), 1.0e-7f);
        assertEquals(2.0f, DimensionTime.stepFor(12000.0, false), 1.0e-7f);
        // The effective day length round-trips (24 000 ticks of timeline per day).
        assertEquals(48000.0, VANILLA / DimensionTime.stepFor(48000.0, false), 1.0e-3);
    }

    @Test
    @DisplayName("very short days clamp at 64x (375 real ticks)")
    void shortDayClampsAtMaximum() {
        assertEquals(DimensionTime.MAX_STEP, DimensionTime.stepFor(100.0, false), 0.0f);
        assertEquals(DimensionTime.MAX_STEP, DimensionTime.stepFor(1.0, false), 0.0f);
        assertEquals(375.0, VANILLA / DimensionTime.stepFor(100.0, false), 1.0e-3);
    }

    @Test
    @DisplayName("very long days clamp at 1/64x (1 536 000 real ticks)")
    void longDayClampsAtMinimum() {
        assertEquals(DimensionTime.MIN_STEP, DimensionTime.stepFor(1.0e9, false), 0.0f);
        assertEquals(DimensionTime.MIN_STEP, DimensionTime.stepFor(Double.MAX_VALUE, false), 0.0f);
        assertEquals(1536000.0, VANILLA / DimensionTime.stepFor(1.0e9, false), 1.0e-3);
    }

    @Test
    @DisplayName("a fixed dimension never advances (step 0)")
    void fixedTimeHasZeroStep() {
        assertEquals(0.0f, DimensionTime.stepFor(24000.0, true), 0.0f);
        assertEquals(0.0f, DimensionTime.stepFor(100.0, true), 0.0f);
        assertEquals(0.0f, DimensionTime.stepFor(1.0e9, true), 0.0f);
    }

    @Test
    @DisplayName("broken ticksPerDay falls back to the vanilla rate")
    void invalidDayLengthIsVanilla() {
        assertEquals(1.0f, DimensionTime.stepFor(0.0, false), 0.0f);
        assertEquals(1.0f, DimensionTime.stepFor(-5.0, false), 0.0f);
        assertEquals(1.0f, DimensionTime.stepFor(Double.NaN, false), 0.0f);
        assertEquals(1.0f, DimensionTime.stepFor(Double.POSITIVE_INFINITY, false), 0.0f);
    }

    @Test
    @DisplayName("fixedTimeValue is a 0..1 fraction of the day")
    void fixedTicksMapTheDayFraction() {
        assertEquals(0L, DimensionTime.fixedTicks(0.0f));
        assertEquals(6000L, DimensionTime.fixedTicks(0.25f));
        assertEquals(12000L, DimensionTime.fixedTicks(0.5f));
        assertEquals(18000L, DimensionTime.fixedTicks(0.75f));
        // 1.0 is the same instant as 0.0; 1.5 is clamped, not wrapped to the middle of the night.
        assertEquals(0L, DimensionTime.fixedTicks(1.0f));
        assertEquals(0L, DimensionTime.fixedTicks(-0.5f));
        assertEquals(0L, DimensionTime.fixedTicks(Float.NaN));
    }

    @Test
    @DisplayName("phase offset is deterministic, in range, and differs between ids")
    void phaseOffsetIsDeterministic() {
        assertEquals(DimensionTime.offsetFor(59), DimensionTime.offsetFor(59), 0.0);
        assertTrue(DimensionTime.offsetFor(59) >= 0.0);
        assertTrue(DimensionTime.offsetFor(59) < VANILLA);
        assertNotEquals(DimensionTime.offsetFor(59), DimensionTime.offsetFor(60), 1.0e-9);
        // Negative ids (20w14 allows them) also give a positive offset.
        assertTrue(DimensionTime.offsetFor(-5) >= 0.0);
        assertTrue(DimensionTime.offsetFor(-5) < VANILLA);
    }

    @Test
    @DisplayName("a fixed rule always reports the same phase")
    void fixedRuleIsFrozen() {
        DimensionTime.Rule rule = new DimensionTime.Rule(7, true, 0.0f, 0.0, 12000L);
        assertEquals(12000L, DimensionTime.phaseTicks(rule, 0L));
        assertEquals(12000L, DimensionTime.phaseTicks(rule, 1234567L));
        assertEquals(0.5, DimensionTime.dayFraction(rule, 999L), 1.0e-9);
    }

    @Test
    @DisplayName("a scaled rule advances by the clamped rate and wraps at 24000")
    void scaledRuleAdvancesAndWraps() {
        DimensionTime.Rule fast = new DimensionTime.Rule(1, false, 2.0f, 0.0, 0L);
        assertEquals(0L, DimensionTime.phaseTicks(fast, 0L));
        assertEquals(2L, DimensionTime.phaseTicks(fast, 1L));
        assertEquals(23998L, DimensionTime.phaseTicks(fast, 11999L));
        assertEquals(0L, DimensionTime.phaseTicks(fast, 12000L));
        assertEquals(4L, DimensionTime.phaseTicks(fast, 12002L));

        DimensionTime.Rule slow = new DimensionTime.Rule(2, false, 0.5f, 0.0, 0L);
        assertEquals(0L, DimensionTime.phaseTicks(slow, 0L));
        assertEquals(0L, DimensionTime.phaseTicks(slow, 1L));
        assertEquals(1L, DimensionTime.phaseTicks(slow, 2L));
    }

    @Test
    @DisplayName("sun/moon convention: 0 = noon, 90 = sunset, 180 = midnight, 270 = sunrise")
    void sunAngleMatchesThe26xConvention() {
        assertEquals(0.0f, DimensionTime.sunAngleDegrees(0.25), 1.0e-4f);
        assertEquals(90.0f, DimensionTime.sunAngleDegrees(0.5), 1.0e-4f);
        assertEquals(180.0f, DimensionTime.sunAngleDegrees(0.75), 1.0e-4f);
        assertEquals(270.0f, DimensionTime.sunAngleDegrees(0.0), 1.0e-4f);
        assertEquals(0.0f, DimensionTime.moonAngleDegrees(0.75), 1.0e-4f);
        assertEquals(270.0f, DimensionTime.moonAngleDegrees(0.5), 1.0e-4f);
    }

    @Test
    @DisplayName("sky light level/factor are full at noon and darkened at midnight")
    void skyLightFollowsTheDayFraction() {
        assertEquals(15.0f, DimensionTime.skyLightLevel(0.25), 1.0e-4f);
        assertEquals(4.0f, DimensionTime.skyLightLevel(0.75), 1.0e-3f);
        assertEquals(1.0f, DimensionTime.skyLightFactor(0.25), 1.0e-4f);
        assertEquals(0.24f, DimensionTime.skyLightFactor(0.75), 1.0e-4f);
        assertEquals(0.5f, DimensionTime.starBrightness(0.75), 1.0e-4f);
        assertEquals(0.0f, DimensionTime.starBrightness(0.25), 1.0e-4f);
        float[] day = DimensionTime.skyLightColor(0.25);
        float[] night = DimensionTime.skyLightColor(0.75);
        assertEquals(1.0f, day[0], 1.0e-4f);
        assertEquals(1.0f, day[1], 1.0e-4f);
        assertEquals(1.0f, day[2], 1.0e-4f);
        assertEquals(0x7a / 255.0f, night[0], 1.0e-4f);
        assertEquals(0x7a / 255.0f, night[1], 1.0e-4f);
        assertEquals(1.0f, night[2], 1.0e-4f);
    }

    @Test
    @DisplayName("ruleFor derives the effective day length from the spec")
    void ruleForUsesTheSpec() {
        // id 507 is a golden-vector fixed-time dimension (G21 report); its rule must freeze.
        DimensionSpec fixed = DimensionSpec.from(507);
        assertTrue(fixed.fixedTime(), "id 507 is expected to be a fixed-time dimension");
        DimensionTime.Rule fixedRule = DimensionTime.ruleFor(fixed);
        assertTrue(fixedRule.fixed());
        assertEquals(0.0f, fixedRule.step(), 0.0f);
        assertEquals(DimensionTime.fixedTicks(fixed.fixedTimeValue()), fixedRule.fixedTicks());

        // A random non-fixed spec (id 0) keeps a positive rate and a day length near its draw.
        DimensionSpec scaled = DimensionSpec.from(0);
        DimensionTime.Rule scaledRule = DimensionTime.ruleFor(scaled);
        float expected = DimensionTime.stepFor(scaled.ticksPerDay(), scaled.fixedTime());
        assertEquals(expected, scaledRule.step(), 0.0f);
        if (!scaled.fixedTime()) {
            assertTrue(scaledRule.dayLengthTicks() > 0.0);
        }
        String described = DimensionTime.describe(scaled);
        assertTrue(described.contains("day=") || described.contains("fixed@"),
                "describe() must name the active rule: " + described);
    }

    @Test
    @DisplayName("night window is 12542..23460 and monsters burn outside it")
    void nightWindowAndBurning() {
        assertTrue(DimensionTime.isNight(12542.5 / VANILLA));
        assertTrue(DimensionTime.isNight(18000.0 / VANILLA));
        assertTrue(DimensionTime.isNight(23459.5 / VANILLA));
        assertTrue(!DimensionTime.isNight(0.0));
        assertTrue(!DimensionTime.isNight(12541.5 / VANILLA));
        assertTrue(!DimensionTime.isNight(23460.5 / VANILLA));
        assertEquals(!DimensionTime.isNight(6000.0 / VANILLA), DimensionTime.monstersBurn(6000.0 / VANILLA));
        assertEquals(!DimensionTime.isNight(18000.0 / VANILLA), DimensionTime.monstersBurn(18000.0 / VANILLA));
    }

    @Test
    @DisplayName("creaking and fireflies use the 12600..23401 night window")
    void creakingAndFireflies() {
        assertTrue(DimensionTime.creakingActive(13000.0 / VANILLA));
        assertTrue(DimensionTime.fireflySounds(20000.0 / VANILLA));
        assertTrue(!DimensionTime.creakingActive(6000.0 / VANILLA));
        assertTrue(!DimensionTime.fireflySounds(12599.0 / VANILLA));
        assertTrue(!DimensionTime.creakingActive(23401.0 / VANILLA));
    }

    @Test
    @DisplayName("turtle/cat gameplay floats are day/night values")
    void turtleAndCatValues() {
        assertEquals(1.0f, DimensionTime.turtleEggHatchChance(6000.0 / VANILLA), 0.0f);
        assertEquals(0.002f, DimensionTime.turtleEggHatchChance(18000.0 / VANILLA), 0.0f);
        assertEquals(0.7f, DimensionTime.catGiftChance(6000.0 / VANILLA), 0.0f);
        assertEquals(0.0f, DimensionTime.catGiftChance(18000.0 / VANILLA), 0.0f);
    }

    @Test
    @DisplayName("clock calibration packet is due on join/change and every 20 ticks")
    void clockPacketCadence() {
        assertTrue(DimensionTime.packetDue(true, 0L, 0L));
        assertTrue(DimensionTime.packetDue(false, null, 0L));
        assertTrue(DimensionTime.packetDue(false, 100L, 120L));
        assertTrue(!DimensionTime.packetDue(false, 100L, 119L));
    }
}
