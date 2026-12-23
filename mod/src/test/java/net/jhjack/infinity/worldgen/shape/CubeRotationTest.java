package net.jhjack.infinity.worldgen.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.BitSet;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class CubeRotationTest {
    @Test
    void biomeControlsEligibilityButEachOriginCanRollEveryDegreeOnAllThreeAxes() {
        int upright = 0, tiltedBiome = -1;
        for (int biome = 0; biome < 1000; biome++) {
            var rotation = CubeRotation.forSite(101, biome, 95);
            assertEquals(rotation, CubeRotation.forSite(101, biome, 95));
            if (rotation.equals(CubeRotation.UPRIGHT)) {
                assertEquals(CubeRotation.UPRIGHT, CubeRotation.forSite(101, biome, 96));
                upright++;
            } else {
                tiltedBiome = biome;
            }
        }
        assertTrue(upright > 320 && upright < 480);
        BitSet x = new BitSet(), y = new BitSet(), z = new BitSet();
        for (long origin = 0; origin < 10000; origin++) {
            var rotation = CubeRotation.forSite(101, tiltedBiome, origin);
            x.set(rotation.x());
            y.set(rotation.y());
            z.set(rotation.z());
        }
        for (var angles : new BitSet[]{x, y, z}) {
            assertEquals(360, angles.nextClearBit(0));
            assertEquals(360, angles.cardinality());
        }
    }

    @Test
    void uprightAndRightAnglesRetainOriginalVolumeAndShell() {
        for (var rotation : new CubeRotation[]{CubeRotation.UPRIGHT, new CubeRotation(90, 270, 180)}) {
            var solid = rotation.fit(29, 24389, 24389, false, 23);
            assertEquals(24389, solid.writes());
            var shell = rotation.fit(29, 24389, 4706, true, 23);
            assertEquals(24389, shell.volume());
            assertEquals(4706, shell.writes());
            var fitted = rotation.fit(29, 24389, 1024, true, 23);
            assertEquals(13 * 13 * 13, fitted.volume());
            assertEquals(13 * 13 * 13 - 11 * 11 * 11, fitted.writes());
        }
    }

    @Test
    void diagonalFaceHasNoMissingRows() {
        var rotation = new CubeRotation(0, 45, 0);
        var cube = rotation.fit(11, 1331, 1331, false, 23);
        // At 45 degrees the x/z section is |x| + |z| <= floor(5.5 * sqrt(2)).
        assertEquals(11 * (1 + 2 * 7 * 8), cube.volume());
        cube.visit((x, y, z, inside) -> {
            assertTrue(Math.abs(x) + Math.abs(z) <= 7);
            assertTrue(Math.abs(y) <= 5);
        });
    }

    @Test
    void compoundAnglesStayInsideZoneAndRespectBothBudgetsWithoutSlicingFaces() {
        var random = new SplittableRandom(21205);
        for (int i = 0; i < 160; i++) {
            var rotation = new CubeRotation(random.nextInt(360), random.nextInt(360), random.nextInt(360));
            int side = 1 + 2 * random.nextInt(15);
            int volume = side * side * (1 + random.nextInt(side));
            int budget = switch (i % 4) {
                case 0 -> 1;
                case 1 -> 1024;
                case 2 -> 4096;
                default -> volume;
            };
            boolean shell = (i & 4) != 0;
            int limit = (i & 8) == 0 ? 7 : 23;
            var cube = rotation.fit(side, volume, budget, shell, limit);
            assertTrue(cube.extent() <= limit);
            assertTrue(cube.volume() <= volume);
            assertTrue(cube.writes() <= budget);
            verifyComplete(cube, shell);
        }
    }

    private static void verifyComplete(CubeRotation.Raster cube, boolean shell) {
        int r = cube.extent(), width = 2 * r + 3, plane = width * width;
        int center = (r + 1) * (1 + width + plane);
        BitSet body = new BitSet(), inner = new BitSet();
        cube.visit((x, y, z, inside) -> {
            assertTrue(Math.abs(x) <= r && Math.abs(y) <= r && Math.abs(z) <= r);
            int index = center + x + y * width + z * plane;
            body.set(index);
            inner.set(index, inside);
        });
        assertTrue(body.get(center));
        assertEquals(cube.volume(), body.cardinality());
        assertEquals(cube.writes(), cube.volume() - inner.cardinality());
        for (int i = body.nextSetBit(0); i >= 0; i = body.nextSetBit(i + 1)) {
            assertTrue(body.get(2 * center - i));
            boolean enclosed = body.get(i - 1) && body.get(i + 1)
                    && body.get(i - width) && body.get(i + width)
                    && body.get(i - plane) && body.get(i + plane);
            assertEquals(shell && enclosed, inner.get(i));
        }
    }
}
