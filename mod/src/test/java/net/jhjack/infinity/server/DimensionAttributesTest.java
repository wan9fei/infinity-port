package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.server.DimensionAttributes.Axis;
import net.jhjack.infinity.server.DimensionAttributes.Tuning;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.Test;

/**
 * The pure half of {@link DimensionAttributes}: the deterministic per-id profile.
 *
 * <p>No Minecraft type is touched by {@code tuningFor}, {@code seedFor} or {@code eligible}, so these
 * tests run in the ordinary JUnit JVM. The apply/remove/flight paths need a live {@code ServerPlayer}
 * and are covered by the manual checks in {@code docs/research/38-player-attributes.md}.
 *
 * <p>The 20,000-id sample should include roughly 1,000 flight worlds and 1,000 extreme axes.
 * Pin the previous flight set too, so an increased share cannot reshuffle existing destinations.
 */
class DimensionAttributesTest {

    /** How many ids the distribution tests sample. */
    private static final int SAMPLE = 20_000;

    @Test
    void sameIdAlwaysProducesTheSameProfile() {
        for (int id : new int[] {0, 1, 42, 123_456, SpecialDimensionIds.G06_SHAPES}) {
            assertEquals(DimensionAttributes.tuningFor(id), DimensionAttributes.tuningFor(id),
                    "profile of id " + id + " is not deterministic");
        }
    }

    @Test
    void seedIsDeterministicAndNonNegative() {
        for (int id : new int[] {Integer.MIN_VALUE, -1, 0, 1, 123_456, Integer.MAX_VALUE}) {
            int seed = DimensionAttributes.seedFor(id);
            assertEquals(seed, DimensionAttributes.seedFor(id));
            assertTrue(seed >= 0, "DimHash must return a non-negative 31-bit seed");
        }
    }

    @Test
    void differentIdsUsuallyProduceDifferentProfiles() {
        Set<Tuning> seen = new HashSet<>();
        for (int id = 0; id < 512; id++) {
            seen.add(DimensionAttributes.tuningFor(id));
        }
        assertEquals(512, seen.size(), "profiles should be unique for 512 consecutive ids");
    }

    @Test
    void profilesStayInsideTheirBoundsAndEveryAxisCanBeExtreme() {
        Set<Axis> extremesSeen = EnumSet.noneOf(Axis.class);
        for (int id = 0; id < SAMPLE; id++) {
            Tuning tuning = DimensionAttributes.tuningFor(id);
            assertProfileBounds(id, tuning);
            if (tuning.extremeAxis() != Axis.NONE) {
                extremesSeen.add(tuning.extremeAxis());
            }
        }
        for (Axis axis : Axis.values()) {
            if (axis != Axis.NONE) {
                assertTrue(extremesSeen.contains(axis), "no sampled dimension had an extreme " + axis);
            }
        }
    }

    @Test
    void extremeAxisIsRare() {
        int count = 0;
        for (int id = 0; id < SAMPLE; id++) {
            if (DimensionAttributes.tuningFor(id).extremeAxis() != Axis.NONE) {
                count++;
            }
        }
        // 1/20 of 20 000 = 1 000, standard deviation ~31; +-150 is a >4-sigma window.
        assertTrue(count >= 850 && count <= 1_150,
                "expected ~1000 extreme dimensions in " + SAMPLE + ", got " + count);
    }

    @Test
    void flightShareIsFivePercent() {
        assertEquals(20, DimensionAttributes.FLIGHT_ONE_IN);
        var flight = flightIdsIn(0, SAMPLE - 1);
        assertEquals(1_026, flight.size());
        assertEquals(53, flight.stream().filter(DimensionAttributes::hasProfile).count());
        assertTrue(flight.stream().allMatch(DimensionAttributes::eligible));
    }

    @Test
    void flightIdSetIsComputableAndPinned() {
        assertEquals(java.util.List.of(37, 54, 82, 92, 97, 128, 180), flightIdsIn(0, 199));
        assertEquals(java.util.List.of(876, 896, 943, 990, 1_000, 1_004, 1_026, 1_047,
                1_062, 1_069, 1_104, 1_105, 1_110, 1_123), flightIdsIn(850, 1_149));
        // The final roll for 92 is 9, and for 101 it is 10.
        assertTrue(DimensionAttributes.grantsFlight(92));
        assertFalse(DimensionAttributes.grantsFlight(101));
    }

    @Test
    void flightExpansionPreservesEveryPreviousGrantAndModifierSelection() {
        // Exhaustive flight results for the sample in bundle 0.1.21.
        Set<Integer> previous = Set.of(
                82, 128, 431, 619, 833, 990, 1000, 1513, 1520, 1521, 1806, 2010, 2081, 2088,
                2361, 2441, 2454, 2522, 2838, 2911, 3156, 3513, 3745, 4148, 4837, 5071, 5189,
                5425, 6169, 6224, 6258, 6376, 6506, 6648, 7211, 7542, 7560, 7740, 7792, 8011,
                8017, 8071, 8175, 8442, 8707, 8879, 9035, 9098, 9176, 9275, 9675, 9790, 9884,
                10027, 10079, 10339, 10558, 10783, 10981, 11048, 11275, 11408, 11607, 11782,
                12059, 12340, 12341, 12415, 13224, 13243, 13455, 13585, 13668, 13709, 14037,
                14216, 14218, 14352, 14406, 14474, 14562, 14824, 14998, 15527, 15549, 15570,
                16311, 16399, 16408, 16427, 16656, 17334, 17392, 17910, 18108, 18308, 18513,
                19058, 19423, 19427, 19488, 19536, 19697, 19976);
        assertEquals(104, previous.size());
        for (int id = 0; id < SAMPLE; id++) {
            var selection = DimensionAttributes.selectionFor(id);
            if (previous.contains(id)) {
                assertTrue(selection.tuning().flight(), "legacy flight lost at " + id);
            }
            assertEquals(previous.contains(id) || DimensionAttributes.hasProfile(id),
                    selection.modifiers(), "modifier selection changed at " + id);
            assertEquals(selection.tuning().flight(), DimensionAttributes.grantsFlight(id),
                    "gameplay notice and server ability differ at " + id);
        }
    }

    @Test
    void flightIsSpreadAcrossTheIdSpace() {
        for (int start = 0; start < SAMPLE; start += 5_000) {
            int count = flightIdsIn(start, start + 4_999).size();
            assertTrue(count >= 175 && count <= 325,
                    "expected roughly 250 flights in the 5,000 ids starting at " + start + ", got " + count);
        }
    }

    @Test
    void flightAndModifiersCanBeSelectedIndependently() {
        var flightOnly = DimensionAttributes.selectionFor(37);
        assertTrue(flightOnly.active());
        assertTrue(flightOnly.tuning().flight());
        assertFalse(flightOnly.modifiers());
        var modifiersOnly = DimensionAttributes.selectionFor(22);
        assertTrue(modifiersOnly.active());
        assertFalse(modifiersOnly.tuning().flight());
        assertTrue(modifiersOnly.modifiers());
        assertFalse(DimensionAttributes.selectionFor(0).active());
        // 82 was a legacy flight exemption, 266 wins both normal draws.
        assertFalse(DimensionAttributes.hasProfile(82));
        assertTrue(DimensionAttributes.hasProfile(266));
        for (int id : new int[] {82, 266, 6_169}) {
            var both = DimensionAttributes.selectionFor(id);
            assertTrue(both.modifiers());
            assertTrue(both.tuning().flight());
        }
    }

    @Test
    void goldenFlightProfileOfDim82PinsTheWholeRecordAndTheFlightField() {
        // Captured from the offline oracle and from the compiled class; the 82 profile is the
        // regression guard for the draw order *including* the flight roll (the last draw). It also
        // protects an original flight world's modifier values and extreme axis.
        Tuning tuning = DimensionAttributes.tuningFor(82);
        assertEquals(new Tuning(0.898, 0.823, 0.915, 0.876, 0.885, 0.712, 1.333, 0.856, 1.08,
                        1.176, 1.018, 0.846, 0.255, 0.0, 0.0, 0.0, 0.265, true, Axis.NONE),
                tuning,
                "golden flight profile of dim_82 changed");
        assertTrue(tuning.flight(), "Tuning.flight() of dim_82");
        assertFalse(DimensionAttributes.tuningFor(81).flight(), "dim_81 must stay non-flight");
    }

    @Test
    void goldenProfilesPinTheDrawOrder() {
        // These exact values were captured from the implementation and are the regression guard for
        // the RNG call order. If the distribution is intentionally changed, update both rows *and*
        // the distribution table in DimensionAttributes + docs/research/38-player-attributes.md.
        assertEquals(
                new Tuning(1.044, 0.913, 1.165, 1.267, 0.809, 1.509, 0.715, 1.036, 0.870, 0.745,
                        1.119, 1.064, 0.0, 0.0, 2.751, 0.256, 0.025, false, Axis.NONE),
                DimensionAttributes.tuningFor(0),
                "golden profile of dim_0 changed");
        assertEquals(
                new Tuning(1.467, 0.948, 1.179, 1.238, 1.026, 0.625, 1.153, 1.044, 0.801, 1.031,
                        0.990, 0.983, 0.0, 0.359, 1.983, 0.0, 0.324, false, Axis.NONE),
                DimensionAttributes.tuningFor(42),
                "golden profile of dim_42 changed");
    }

    @Test
    void hardCodedAndVanillaIdsAreNotEligible() {
        for (int id : SpecialDimensionIds.all()) {
            assertFalse(DimensionAttributes.grantsFlight(id));
            assertFalse(DimensionAttributes.eligible(id),
                    "hard-coded dimension " + SpecialDimensionIds.name(id) + " must be untouched");
        }
        assertFalse(DimensionAttributes.grantsFlight(SpecialDimensionIds.LAST_PAGE));
        assertFalse(DimensionAttributes.grantsFlight(DimensionManager.NO_ID));
        assertFalse(DimensionAttributes.eligible(SpecialDimensionIds.LAST_PAGE));
        assertFalse(DimensionAttributes.eligible(DimensionManager.NO_ID));
        assertTrue(DimensionAttributes.eligible(0));
        assertTrue(DimensionAttributes.eligible(123_456));
        assertTrue(DimensionAttributes.eligible(-1));
    }

    @Test
    void enabledReadsTheSystemPropertyLive() {
        String previous = System.getProperty(DimensionAttributes.ENABLED_PROPERTY);
        try {
            System.clearProperty(DimensionAttributes.ENABLED_PROPERTY);
            assertTrue(DimensionAttributes.enabled(), "default must be on");
            assertTrue(DimensionAttributes.grantsFlight(37));
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, "false");
            assertFalse(DimensionAttributes.enabled());
            assertFalse(DimensionAttributes.grantsFlight(37));
            assertFalse(DimensionAttributes.grantsFlight(82));
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, " FALSE ");
            assertFalse(DimensionAttributes.enabled());
            assertFalse(DimensionAttributes.grantsFlight(37));
            assertFalse(DimensionAttributes.grantsFlight(82));
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, "true");
            assertTrue(DimensionAttributes.enabled());
            // A typo must not silently disable the feature: only the literal false disables it.
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, "0");
            assertTrue(DimensionAttributes.enabled());
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, "");
            assertTrue(DimensionAttributes.enabled());
        } finally {
            if (previous == null) {
                System.clearProperty(DimensionAttributes.ENABLED_PROPERTY);
            } else {
                System.setProperty(DimensionAttributes.ENABLED_PROPERTY, previous);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Flight-set helper: the pure-function answer to "which dimensions can I fly in?"
    // ---------------------------------------------------------------------------------------

    /** The flight ids of an inclusive id window, in id order. */
    private static java.util.List<Integer> flightIdsIn(int fromInclusive, int toInclusive) {
        java.util.List<Integer> ids = new java.util.ArrayList<>();
        for (int id = fromInclusive; id <= toInclusive; id++) {
            if (DimensionAttributes.tuningFor(id).flight()) {
                ids.add(id);
            }
        }
        return ids;
    }

    // ---------------------------------------------------------------------------------------
    // Bounds helpers: the expected ranges are repeated here on purpose, as the test-side spec.
    // ---------------------------------------------------------------------------------------

    private static void assertProfileBounds(int id, Tuning tuning) {
        assertScaled(id, tuning, Axis.GRAVITY, tuning.gravity(), 0.50, 1.50, 0.35, 1.90);
        assertScaled(id, tuning, Axis.MOVEMENT_SPEED, tuning.movementSpeed(),
                0.80, 1.20, 0.65, 1.45);
        assertScaled(id, tuning, Axis.JUMP_STRENGTH, tuning.jumpStrength(),
                0.80, 1.20, 0.65, 1.45);
        assertScaled(id, tuning, Axis.SCALE, tuning.scale(), 0.70, 1.30, 0.55, 1.60);
        assertScaled(id, tuning, Axis.STEP_HEIGHT, tuning.stepHeight(),
                0.80, 1.30, 0.65, 1.55);
        assertScaled(id, tuning, Axis.SAFE_FALL_DISTANCE, tuning.safeFallDistance(),
                0.60, 1.60, 0.40, 2.00);
        assertScaled(id, tuning, Axis.FALL_DAMAGE, tuning.fallDamage(),
                0.60, 1.60, 0.40, 2.20);
        assertScaled(id, tuning, Axis.INTERACTION_RANGE, tuning.interactionRange(),
                0.85, 1.15, 0.75, 1.30);
        assertScaled(id, tuning, Axis.SNEAKING_SPEED, tuning.sneakingSpeed(),
                0.80, 1.20, 0.70, 1.40);
        assertScaled(id, tuning, Axis.FRICTION, tuning.friction(), 0.65, 1.35, 0.40, 1.90);
        assertScaled(id, tuning, Axis.AIR_DRAG, tuning.airDrag(), 0.70, 1.40, 0.50, 1.80);
        assertScaled(id, tuning, Axis.BURNING_TIME, tuning.burningTime(),
                0.60, 1.60, 0.40, 2.00);

        // Situational axes: zero or the normal band, never an extreme.
        assertSituational(id, "bounciness", tuning.bounciness(), 0.05, 0.30);
        assertSituational(id, "waterMovementEfficiency",
                tuning.waterMovementEfficiency(), 0.10, 0.60);
        assertSituational(id, "oxygenBonus", tuning.oxygenBonus(), 1.00, 4.00);
        assertSituational(id, "explosionKnockbackResistance",
                tuning.explosionKnockbackResistance(), 0.05, 0.35);
        assertFinite(id, "knockbackResistance", tuning.knockbackResistance());
        assertTrue(tuning.knockbackResistance() >= -0.20 && tuning.knockbackResistance() <= 0.40,
                () -> "id " + id + " knockbackResistance outside -0.20..0.40: "
                        + tuning.knockbackResistance());
    }

    @Test
    void profileShareIsFivePercent() {
        int profiles = 0;
        for (int id = 0; id < 20_000; id++) {
            boolean first = DimensionAttributes.hasProfile(id);
            assertTrue(first == DimensionAttributes.hasProfile(id), "id " + id);
            if (first) {
                profiles++;
            }
        }
        assertTrue(profiles > 800 && profiles < 1_200, "profiles " + profiles);
    }

    private static void assertScaled(int id, Tuning tuning, Axis axis, double value,
                                     double normalMin, double normalMax,
                                     double hardMin, double hardMax) {
        assertFinite(id, axis.name(), value);
        if (tuning.extremeAxis() == axis) {
            assertTrue(value == hardMin || value == hardMax,
                    () -> "id " + id + " extreme " + axis + " should be " + hardMin + " or "
                            + hardMax + ", was " + value);
        } else {
            assertTrue(value >= normalMin && value <= normalMax,
                    () -> "id " + id + " " + axis + " outside " + normalMin + ".." + normalMax
                            + ": " + value);
        }
    }

    private static void assertSituational(int id, String name, double value,
                                          double normalMin, double normalMax) {
        assertFinite(id, name, value);
        assertTrue(value == 0.0 || (value >= normalMin && value <= normalMax),
                () -> "id " + id + " " + name + " outside {0} or " + normalMin + ".." + normalMax
                        + ": " + value);
    }

    private static void assertFinite(int id, String name, double value) {
        assertTrue(Double.isFinite(value), () -> "id " + id + " " + name + " is not finite: " + value);
    }
}
