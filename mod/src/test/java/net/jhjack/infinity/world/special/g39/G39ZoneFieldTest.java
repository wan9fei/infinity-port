package net.jhjack.infinity.world.special.g39;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link G39ZoneField}: the {@code half = (int)(noise * surface / 3) - 1} formula and the
 * six-octave field that drives 20w14's zones dimension.
 *
 * <p>The 3D placement needs a {@code WorldGenLevel} and is exercised on the server; the formula and
 * the field's determinism are locked down here.
 */
class G39ZoneFieldTest {

    private static final long SEED = 1916276638L;

    @Test
    @DisplayName("half = (int)(noise * surface / 3) - 1")
    void zoneHeightMatchesTheFormula() {
        assertEquals(-1, G39ZoneField.zoneHeight(0.0, 70), "a zero noise never creates a zone");
        assertEquals(9, G39ZoneField.zoneHeight(0.5, 60), "0.5 * 60 / 3 = 10 -> 9");
        assertEquals(-11, G39ZoneField.zoneHeight(-0.5, 60), "-10 - 1");
        assertEquals(2, G39ZoneField.zoneHeight(0.1, 90), "3.0 truncates to 3 -> 2");
        assertEquals(89, G39ZoneField.zoneHeight(3.0, 90), "allows tall columns");
        assertEquals(-1, G39ZoneField.zoneHeight(0.05, 59), "too small to survive the -1");
        // (int) truncates towards zero, it does not floor: -0.25 * 60 / 3 = -5 -> -6.
        assertEquals(-6, G39ZoneField.zoneHeight(-0.25, 60));
    }

    @Test
    @DisplayName("the field is deterministic per seed")
    void fieldIsDeterministic() {
        G39ZoneField first = new G39ZoneField(SEED);
        G39ZoneField second = new G39ZoneField(SEED);
        G39ZoneField other = new G39ZoneField(SEED + 1);

        boolean differs = false;
        for (int x = -64; x <= 64; x += 16) {
            for (int z = -64; z <= 64; z += 16) {
                assertEquals(first.valueAt(x, z), second.valueAt(x, z), 0.0,
                        "same seed must produce the same field at (" + x + "," + z + ")");
                if (first.valueAt(x, z) != other.valueAt(x, z)) {
                    differs = true;
                }
            }
        }
        assertTrue(differs, "a different seed must produce a different field");
    }

    @Test
    @DisplayName("valueAt is getValue(x/16, z/16)")
    void valueAtScalesTheInput() {
        G39ZoneField field = new G39ZoneField(SEED);
        for (int x : new int[] {-1000, -17, 0, 17, 1000}) {
            for (int z : new int[] {-1000, -17, 0, 17, 1000}) {
                assertEquals(field.getValue(x / 16.0, z / 16.0), field.valueAt(x, z), 0.0,
                        "valueAt(" + x + "," + z + ")");
            }
        }
    }

    @Test
    @DisplayName("the field is bounded, non-constant and mostly near zero")
    void fieldShape() {
        G39ZoneField field = new G39ZoneField(SEED);
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        double sum = 0.0;
        int samples = 0;
        for (int x = -2048; x <= 2048; x += 64) {
            for (int z = -2048; z <= 2048; z += 64) {
                double value = field.valueAt(x, z);
                min = Math.min(min, value);
                max = Math.max(max, value);
                sum += value;
                samples++;
                // The 1.16 ladder's amplitudes sum to 2 + 1 + 1/2 + ... + 1/16 = 3.9375, so a simplex
                // value in [-1, 1] can never leave that band.
                assertTrue(Math.abs(value) <= 3.94, "out of band: " + value);
            }
        }
        assertEquals(65 * 65, samples);
        assertTrue(max - min > 0.2, "the field must not be constant");
        assertTrue(Math.abs(sum / samples) < 1.0, "the field must be roughly zero-mean");
    }

    @Test
    @DisplayName("about half of the columns get a positive zone height")
    void mostColumnsHaveZones() {
        G39ZoneField field = new G39ZoneField(SEED);
        int positive = 0;
        int total = 0;
        for (int x = -1024; x <= 1024; x += 32) {
            for (int z = -1024; z <= 1024; z += 32) {
                int surface = 63 + (int) (Math.sin(x * 0.01) * 24.0);
                if (G39ZoneField.zoneHeight(field.valueAt(x, z), surface) > 0) {
                    positive++;
                }
                total++;
            }
        }
        assertEquals(65 * 65, total);
        assertTrue(positive > 1_000, "expected many zone columns, got " + positive);
        assertTrue(positive < total, "not every column should be a zone");
    }

    @Test
    @DisplayName("the octave ladder is the original's rangeClosed(-4, 1)")
    void octaveLadder() {
        assertEquals(6, G39ZoneField.OCTAVES);
        assertEquals(-4, G39ZoneField.LOWEST_OCTAVE);
        assertEquals(1, G39ZoneField.HIGHEST_OCTAVE);
        assertEquals(1.0 / 16.0, G39ZoneField.SAMPLE_SCALE, 0.0);
        assertNotEquals(0, G39ZoneField.OCTAVES);
    }
}
