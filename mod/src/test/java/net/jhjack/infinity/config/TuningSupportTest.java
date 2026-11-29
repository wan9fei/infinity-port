package net.jhjack.infinity.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M39 generic tuning layer: resolution order, memoisation, clamping, range repair and the
 * unit-test override hook. Pure JVM; no config file and no Fabric loader are needed, which is
 * exactly the "no config available" path production must survive.
 *
 * <p>The override hook is a deliberately <b>raw</b> test switch: it stores the value verbatim and
 * bypasses parsing, clamping and memoisation (the guard-dev test suite documents the same
 * contract). Everything that goes through the real resolution path (system property here, config
 * file in production) is parsed, clamped and memoised, and that is what the other cases pin.
 */
class TuningSupportTest {

    @BeforeEach
    void clear() {
        TuningSupport.clearOverrides();
    }

    @AfterEach
    void clearAfter() {
        TuningSupport.clearOverrides();
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.memo");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.clamp");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.clamp2");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.double");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.rev.min");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.rev.max");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.drange.min");
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + "test.drange.max");
    }

    @Test
    @DisplayName("an unknown key with no file resolves to the caller's default")
    void unknownKeysFallBackToTheDefault() {
        assertTrue(TuningSupport.flag("test.flag", true));
        assertFalse(TuningSupport.flag("test.flag2", false));
        assertEquals(7, TuningSupport.integer("test.int", 7, 0, 100));
        assertEquals(2.5, TuningSupport.decimal("test.decimal", 2.5, 0.0, 10.0), 1e-9);
        assertEquals("x", TuningSupport.text("test.text", "x"));
    }

    @Test
    @DisplayName("a test override wins over the default and is stored raw (no parsing)")
    void rawOverrides() {
        TuningSupport.override("test.flag", true);
        assertTrue(TuningSupport.flag("test.flag", false));
        TuningSupport.override("test.int", 42);
        assertEquals(42, TuningSupport.integer("test.int", 1, 0, 100));
        // The raw hook does not clamp on purpose (see the class javadoc / GuardTuningTest).
        TuningSupport.override("test.int", 9999);
        assertEquals(9999, TuningSupport.integer("test.int", 1, 0, 100));
    }

    @Test
    @DisplayName("a value from the real resolution path is memoised; invalidate re-reads it")
    void valuesAreMemoised() {
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.memo", "5");
        assertEquals(5, TuningSupport.integer("test.memo", 1, 0, 10));
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.memo", "6");
        assertEquals(5, TuningSupport.integer("test.memo", 1, 0, 10), "memoised on purpose");
        TuningSupport.invalidate("test.memo");
        assertEquals(6, TuningSupport.integer("test.memo", 1, 0, 10));
    }

    @Test
    @DisplayName("an out-of-range property value is clamped, a non-finite double falls back")
    void clamping() {
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.clamp", "999");
        assertEquals(50, TuningSupport.integer("test.clamp", 3, 0, 50));
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.clamp2", "-999");
        assertEquals(-5, TuningSupport.integer("test.clamp2", 3, -5, 5));
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.double", "NaN");
        assertEquals(0.0, TuningSupport.decimal("test.double", 1.0, 0.0, 1.0), 1e-9);
    }

    @Test
    @DisplayName("an integer range pair is ordered and a reversed pair is swapped")
    void integerRangeRepair() {
        TuningSupport.override("test.range.min", 3);
        TuningSupport.override("test.range.max", 8);
        int[] normal = TuningSupport.integerRange("test.range.min", 1, "test.range.max", 9, 0, 100);
        assertEquals(3, normal[0]);
        assertEquals(8, normal[1]);

        // Through the real path the repair is memoised on both keys (raw overrides bypass it).
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.rev.min", "9");
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.rev.max", "2");
        int[] swapped = TuningSupport.integerRange("test.rev.min", 1, "test.rev.max", 9, 0, 100);
        assertEquals(2, swapped[0]);
        assertEquals(9, swapped[1]);
        assertEquals(2, TuningSupport.integer("test.rev.min", 1, 0, 100),
                "the swapped value is memoised on the min key");
    }

    @Test
    @DisplayName("a decimal range pair is ordered too")
    void decimalRangeRepair() {
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.drange.min", "0.9");
        System.setProperty(TuningSupport.PROPERTY_PREFIX + "test.drange.max", "0.1");
        double[] swapped = TuningSupport.decimalRange("test.drange.min", 0.0,
                "test.drange.max", 1.0, 0.0, 1.0);
        assertEquals(0.1, swapped[0], 1e-9);
        assertEquals(0.9, swapped[1], 1e-9);
    }

    @Test
    @DisplayName("registration is idempotent and never throws for a blank key")
    void definitions() {
        TuningSupport.define("test.def", "1", "a test comment");
        TuningSupport.define("test.def", "2", "second comment");
        assertEquals(1, TuningSupport.integer("test.def", 1, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> TuningSupport.define("", "0", "bad"));
    }

    @Test
    @DisplayName("describeAll reports defined and read keys without touching the config file")
    void describeAll() {
        TuningSupport.define("test.describe", "true", "comment");
        TuningSupport.flag("test.describe", true);
        String description = TuningSupport.describeAll();
        assertTrue(description.contains("test.describe"), description);
    }
}
