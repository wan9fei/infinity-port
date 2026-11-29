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
 * <p>The statistical tests deliberately use a 20 000-id sample. The flight roll is 1/200 (expected
 * 100 hits, standard deviation ~10) and the extreme roll is 1/20 (expected 1 000 hits, standard
 * deviation ~31), so the asserted windows are more than five standard deviations wide and cannot
 * flake for a deterministic stream.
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
    void flightIsRareButPresent() {
        int count = 0;
        for (int id = 0; id < SAMPLE; id++) {
            if (DimensionAttributes.tuningFor(id).flight()) {
                count++;
            }
        }
        // 1/200 of 20 000 = 100, standard deviation ~10; 40..200 is >5 sigma.
        assertTrue(count >= 40 && count <= 200,
                "expected ~100 flight dimensions in " + SAMPLE + ", got " + count);
        // The stream is pinned by this first hit, which documents that flight is a boundary event and
        // not an artefact of a later axis. Id 82 is the first flight dimension of the 20w14 id space.
        assertFalse(DimensionAttributes.tuningFor(81).flight());
        assertTrue(DimensionAttributes.tuningFor(82).flight());
    }

    @Test
    void flightIdSetIsComputableAndPinned() {
        // The flight roll is a pure function of the id, so the set of flight dimensions can be
        // enumerated offline (run/m42/flight/compute_flight_ids.py, an independent Java-Random
        // reimplementation). These exact sets are the "which dimension can I fly in?" answer:
        // dim_82 is the first flight id of the whole id space and dim_990 is the first one whose
        // gameplay-weighted plan is an open overworld-style plan (see docs/research/118).
        assertEquals(java.util.List.of(82, 128), flightIdsIn(0, 199),
                "the 0..199 flight ids changed");
        assertEquals(java.util.List.of(990, 1000), flightIdsIn(850, 1_149),
                "the 850..1149 flight ids changed");
        assertEquals(82, flightIdsIn(0, 1_000).getFirst(), "dim_82 must stay the first flight id");
    }

    @Test
    void flightIdsInTheFullSampleAreRareAndNeverSpecial() {
        java.util.List<Integer> flight = flightIdsIn(0, SAMPLE - 1);
        // 1/200 of 20 000 = 100 and the historical measured count is 104 (report 38 §3.4); this
        // pins the exact stream, not just the window.
        assertEquals(104, flight.size(), "the 0..19999 flight count changed");
        for (int id : flight) {
            assertFalse(SpecialDimensionIds.isSpecial(id),
                    "flight id " + id + " is a hard-coded G-series id and must never be reached");
            assertTrue(DimensionAttributes.eligible(id),
                    "flight id " + id + " must be inside the tuned random-dimension scope");
        }
        assertEquals(7, (int) flight.stream().filter(id -> DimensionAttributes.hasProfile(id)).count(),
                "the 1/20 profile coin and the 1/200 flight coin are independent: both combinations"
                        + " must exist in 20 000 ids");
        assertEquals(Integer.valueOf(6_169),
                flight.stream().filter(id -> DimensionAttributes.hasProfile(id)).findFirst()
                        .orElseThrow(),
                "dim_6169 must stay the first flight dimension that also has an attribute profile");
    }

    @Test
    void flightIsSpreadAcrossTheIdSpace() {
        // Four 5 000-id windows: 25/28/30/21 measured, 25.5 expected each. A 10..45 window is more
        // than three standard deviations wide and the stream is deterministic, so it cannot flake.
        int[] edges = {0, 5_000, 10_000, 15_000, 20_000};
        for (int window = 0; window < 4; window++) {
            int count = flightIdsIn(edges[window], edges[window + 1] - 1).size();
            assertTrue(count >= 10 && count <= 45,
                    "flight dimensions in ids " + edges[window] + ".." + edges[window + 1]
                            + ": expected ~25, got " + count);
        }
    }

    @Test
    void flightIsNotGatedByTheFivePercentProfileCoin() {
        // dim_82 is flight-only: the 1/20 profile coin missed it, so hasProfile(82) is false, but the
        // gate reconcile/refresh use is `hasProfile(id) || tuning.flight()`, i.e. a flight dimension
        // is exempt from the profile coin. This test pins the two concrete ids the report and the
        // runtime runbook use.
        assertFalse(DimensionAttributes.hasProfile(82),
                "dim_82 is a flight-only dimension on purpose (the gate exemption case)");
        assertTrue(DimensionAttributes.tuningFor(82).flight());
        // dim_6169 is the first id that is both a profile and a flight dimension.
        assertTrue(DimensionAttributes.hasProfile(6_169));
        assertTrue(DimensionAttributes.tuningFor(6_169).flight());
        // The runtime attribute check in docs/research/118 §6 uses dim_22: it is the first id of the
        // 5 % profile coin (and it is not a flight dimension, so the flight tests above cannot
        // accidentally depend on it).
        assertTrue(DimensionAttributes.hasProfile(22), "dim_22 must stay the first profile id");
        assertFalse(DimensionAttributes.tuningFor(22).flight(), "dim_22 must stay non-flight");
        // dim_0 (used by the flight revoke step of the runbook) has no profile: the 5 % coin missed
        // it, so entering it takes the clear() path rather than the apply() path. The old manual
        // attribute example of report 38 §7.1 predates the 5 % gate.
        assertFalse(DimensionAttributes.hasProfile(0));
        // The gate as used by reconcile/refresh (the expression is in DimensionAttributes):
        for (int id : new int[] {82, 6_169}) {
            assertTrue(DimensionAttributes.hasProfile(id) || DimensionAttributes.tuningFor(id).flight(),
                    "gate must accept flight id " + id);
        }
    }

    @Test
    void goldenFlightProfileOfDim82PinsTheWholeRecordAndTheFlightField() {
        // Captured from the offline oracle and from the compiled class; the 82 profile is the
        // regression guard for the draw order *including* the flight roll (the last draw). It also
        // proves that a profile can be flight-only: extremeAxis NONE, hasProfile false above.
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
            assertFalse(DimensionAttributes.eligible(id),
                    "hard-coded dimension " + SpecialDimensionIds.name(id) + " must be untouched");
        }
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
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, "false");
            assertFalse(DimensionAttributes.enabled());
            System.setProperty(DimensionAttributes.ENABLED_PROPERTY, " FALSE ");
            assertFalse(DimensionAttributes.enabled());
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
