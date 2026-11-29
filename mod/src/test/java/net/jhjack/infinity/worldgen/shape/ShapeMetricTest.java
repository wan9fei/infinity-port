package net.jhjack.infinity.worldgen.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The three metrics are what turn one radius lottery into three different solids; this pins their
 * formulas (and therefore the sphere / octahedron / cube distinction the wiki documents).
 */
class ShapeMetricTest {

    private static final double EPSILON = 1.0E-9;

    @Test
    void euclidianIsTheL2Ball() {
        assertEquals(0.0, ShapeMetric.EUCLIDIAN.distance(0, 0, 0), EPSILON);
        assertEquals(1.0, ShapeMetric.EUCLIDIAN.distance(1, 0, 0), EPSILON);
        assertEquals(Math.sqrt(3.0), ShapeMetric.EUCLIDIAN.distance(1, 1, 1), EPSILON);
        assertEquals(Math.sqrt(9.0), ShapeMetric.EUCLIDIAN.distance(-2, -2, -1), EPSILON);
    }

    @Test
    void taxicabIsTheL1BallAnOctahedron() {
        assertEquals(1.0, ShapeMetric.TAXICAB.distance(1, 0, 0), EPSILON);
        // (1,1,1) is on the L1 sphere of radius 3, which is why an octahedron's corners are axis-aligned.
        assertEquals(3.0, ShapeMetric.TAXICAB.distance(1, 1, 1), EPSILON);
        assertEquals(6.0, ShapeMetric.TAXICAB.distance(-2, -2, -2), EPSILON);
    }

    @Test
    void chessboardIsTheLInfinityBallACube() {
        assertEquals(1.0, ShapeMetric.CHESSBOARD.distance(1, 0, 0), EPSILON);
        assertEquals(1.0, ShapeMetric.CHESSBOARD.distance(1, 1, 1), EPSILON);
        assertEquals(2.0, ShapeMetric.CHESSBOARD.distance(-2, 0, 1), EPSILON);
        assertEquals(3.0, ShapeMetric.CHESSBOARD.distance(3, -3, 3), EPSILON);
    }

    @Test
    void theSameRadiusIncludesDifferentPositionsPerMetric() {
        // Radius 2.5: euclidian excludes (2,0,0)? No - 2 < 2.5 includes it; (2,2,0) has distance 2.83.
        assertTrue(ShapeMetric.EUCLIDIAN.distance(2, 0, 0) < 2.5);
        assertFalse(ShapeMetric.EUCLIDIAN.distance(2, 2, 0) < 2.5);

        // Octahedron: (2,0,0) is inside, (1,1,1) (L1 = 3) is outside.
        assertTrue(ShapeMetric.TAXICAB.distance(2, 0, 0) < 2.5);
        assertFalse(ShapeMetric.TAXICAB.distance(1, 1, 1) < 2.5);

        // Cube: (2,2,2) is inside because the L-infinity distance is 2.
        assertTrue(ShapeMetric.CHESSBOARD.distance(2, 2, 2) < 2.5);
        assertFalse(ShapeMetric.CHESSBOARD.distance(3, 0, 0) < 2.5);
    }

    @Test
    void farthestFaceMatchesAllSixNeighboursAcrossGeneratedShapeRange() {
        for (ShapeMetric metric : ShapeMetric.values()) {
            for (int x = -15; x <= 15; x++) {
                for (int y = -15; y <= 15; y++) {
                    for (int z = -15; z <= 15; z++) {
                        double a = Math.max(metric.distance(x-1,y,z), metric.distance(x+1,y,z));
                        double b = Math.max(metric.distance(x,y-1,z), metric.distance(x,y+1,z));
                        double c = Math.max(metric.distance(x,y,z-1), metric.distance(x,y,z+1));
                        assertEquals(Math.max(a, Math.max(b, c)), metric.farthestFaceDistance(x, y, z));
                    }
                }
            }
        }
    }

    @Test
    void wireIdsMatchTheOriginalEnum() {
        assertEquals("euclidian", ShapeMetric.EUCLIDIAN.id());
        assertEquals("taxicab", ShapeMetric.TAXICAB.id());
        assertEquals("chessboard", ShapeMetric.CHESSBOARD.id());
        assertEquals(ShapeMetric.TAXICAB, ShapeMetric.fromId("taxicab"));
        assertThrows(IllegalArgumentException.class, () -> ShapeMetric.fromId("octahedron"));
        assertTrue(ShapeMetric.TAXICAB.isOctahedron());
        assertFalse(ShapeMetric.EUCLIDIAN.isOctahedron());
    }
}
