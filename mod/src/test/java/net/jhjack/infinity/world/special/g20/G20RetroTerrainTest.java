package net.jhjack.infinity.world.special.g20;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link G20RetroTerrain} and the deterministic height field behind it
 * ({@link G20HeightField}).
 *
 * <p>The height formula and the grid test are transcribed from 20w14's {@code G20.Generator}; the
 * height field replaces 1.16's {@code PerlinSimplexNoise}, so only its properties (determinism, range)
 * are pinned, never 1.16's exact values.
 */
class G20RetroTerrainTest {

    private static final double EPSILON = 1.0e-9;

    @Test
    @DisplayName("columnHeight is 64 + (noise + 1) * 20, clamped into 64..104")
    void columnHeightFormula() {
        assertEquals(64.0, G20RetroTerrain.columnHeight(-1.0), EPSILON);
        assertEquals(84.0, G20RetroTerrain.columnHeight(0.0), EPSILON);
        assertEquals(104.0, G20RetroTerrain.columnHeight(1.0), EPSILON);
        assertEquals(74.0, G20RetroTerrain.columnHeight(-0.5), EPSILON);
        assertEquals(94.0, G20RetroTerrain.columnHeight(0.5), EPSILON);
        // Out-of-range samples are clamped instead of producing a column outside the world band.
        assertEquals(64.0, G20RetroTerrain.columnHeight(-7.0), EPSILON);
        assertEquals(104.0, G20RetroTerrain.columnHeight(7.0), EPSILON);
        assertEquals(104.0, G20RetroTerrain.MAX_COLUMN_HEIGHT, EPSILON);
    }

    @Test
    @DisplayName("topSolidY follows the original k < d0 loop, including the exact-boundary case")
    void topSolidY() {
        // d0 = 84.0 fills y = 0..83 (k < 84.0), so the top block is 83.
        assertEquals(83, G20RetroTerrain.topSolidY(84.0));
        // d0 = 84.3 fills y = 0..84 (k = 84 still satisfies 84 < 84.3).
        assertEquals(84, G20RetroTerrain.topSolidY(84.3));
        assertEquals(63, G20RetroTerrain.topSolidY(64.0));
        assertEquals(103, G20RetroTerrain.topSolidY(104.0));
        // A degenerate zero-height column still has its y=0 block (the grid floor).
        assertEquals(G20RetroTerrain.MIN_Y, G20RetroTerrain.topSolidY(0.0));
        assertEquals(G20RetroTerrain.MAX_Y, G20RetroTerrain.topSolidY(1.0e9));
    }

    @Test
    @DisplayName("the lime grid is drawn on every 16th x, y and z plane")
    void gridLine() {
        assertTrue(G20RetroTerrain.isGridLine(0, 1, 1));
        assertTrue(G20RetroTerrain.isGridLine(1, 0, 1));
        assertTrue(G20RetroTerrain.isGridLine(1, 1, 0));
        assertTrue(G20RetroTerrain.isGridLine(16, 5, 7));
        assertTrue(G20RetroTerrain.isGridLine(-16, 5, 7));
        assertTrue(G20RetroTerrain.isGridLine(5, 32, 7));
        assertTrue(G20RetroTerrain.isGridLine(5, 7, -48));
        assertFalse(G20RetroTerrain.isGridLine(1, 1, 1));
        assertFalse(G20RetroTerrain.isGridLine(15, 15, 15));
        assertFalse(G20RetroTerrain.isGridLine(-1, 1, 1));
        assertFalse(G20RetroTerrain.isGridLine(5, 31, 7));
    }

    @Test
    @DisplayName("the noise is sampled per chunk section: chunkX + localX / 16")
    void noiseSamples() {
        assertEquals(0.0, G20RetroTerrain.sampleX(0), EPSILON);
        assertEquals(15.0 / 16.0, G20RetroTerrain.sampleX(15), EPSILON);
        assertEquals(1.0, G20RetroTerrain.sampleX(16), EPSILON);
        assertEquals(1.0 + 1.0 / 16.0, G20RetroTerrain.sampleX(17), EPSILON);
        // Negative coordinates: chunk -1, local 15 -> -1 + 15/16.
        assertEquals(-1.0 + 15.0 / 16.0, G20RetroTerrain.sampleX(-1), EPSILON);
        assertEquals(0.0, G20RetroTerrain.sampleZ(0), EPSILON);
        assertEquals(2.0 + 3.0 / 16.0, G20RetroTerrain.sampleZ(35), EPSILON);
    }

    @Test
    @DisplayName("the 26.3 replacement height field is deterministic and stays in the 64..104 band")
    void heightField() {
        int first = G20HeightField.topSolidY(0, 0);
        assertEquals(first, G20HeightField.topSolidY(0, 0), "the field must be a pure function");
        for (int x = -64; x <= 64; x += 8) {
            for (int z = -64; z <= 64; z += 8) {
                double noise = G20HeightField.noiseAt(x, z);
                assertTrue(noise >= -1.0 && noise <= 1.0, "noise out of range at " + x + "," + z);
                int top = G20HeightField.topSolidY(x, z);
                assertTrue(top >= 63 && top <= 103, "top " + top + " outside the 64..104 band at "
                        + x + "," + z);
            }
        }
    }

    @Test
    @DisplayName("the origin column is inside the world and above the noise floor")
    void originColumn() {
        int top = G20HeightField.topSolidY(0, 0);
        assertTrue(top >= G20RetroTerrain.MIN_Y && top <= G20RetroTerrain.MAX_Y);
        assertTrue(G20RetroTerrain.isGridLine(0, top, 0), "the origin column is a lime grid column");
    }
}
