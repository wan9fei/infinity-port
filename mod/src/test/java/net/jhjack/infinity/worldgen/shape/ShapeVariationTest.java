package net.jhjack.infinity.worldgen.shape;

import java.util.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShapeVariationTest {
    @Test
    void volumeOfTheOldDrawIsPreservedAsACeiling() {
        var rng = new SplittableRandom(9476);
        for (var metric : new ShapeMetric[] {ShapeMetric.TAXICAB, ShapeMetric.EUCLIDIAN})
            for (int n = 0; n < 400; n++) {
                double radius = n < 15 ? n + 1 : rng.nextDouble(1, 15);
                int low = -rng.nextInt(16), high = rng.nextInt(16), count = 0;
                for (int y = low; y <= high; y++)
                    for (int x = -15; x <= 15; x++)
                        for (int z = -15; z <= 15; z++)
                            if (metric.distance(x, y, z) < radius)
                                count++;
                assertEquals(count, ShapeVariation.legacyVolume(metric, radius, low, high));
                var style = ShapeVariation.at(2907, 57, rng.nextLong());
                int cap = rng.nextInt(1, 1537);
                var m = style.fit(metric, radius, count, cap, true, 11);
                assertTrue(m.volume() <= count && m.writes() <= cap && m.extent() <= 11 && m.writes() > 0);
                var all = new HashSet<Integer>();
                var shell = new HashSet<Integer>();
                m.visit((a, b, c, inside) -> {
                    int id = a * 4096 + b * 64 + c;
                    all.add(id);
                    if (!inside)
                        shell.add(id);
                });
                assertEquals(m.volume(), all.size());
                assertEquals(m.writes(), shell.size());
                for (int id : all) {
                    boolean exposed = false;
                    for (int d : new int[] {-1, 1, -64, 64, -4096, 4096})
                        if (!all.contains(id + d)) {
                            exposed = true;
                            break;
                        }
                    assertEquals(exposed, shell.contains(id));
                }
            }
    }
    @Test
    void variationIsBiomeSpecific() {
        int enabled = 0;
        for (int i = 0; i < 5000; i++) {
            var a = ShapeVariation.at(561, i, 1);
            var b = ShapeVariation.at(561, i, 2);
            assertEquals(a.variable(), b.variable());
            if (a.variable()) {
                enabled++;
                assertNotEquals(a.rotation(), b.rotation());
                assertNotEquals(a.radius(15, 2), b.radius(15, 2));
                assertTrue(a.radius(5, 4) >= 4 && a.radius(5, 4) <= 5);
            } else
                assertEquals(11, a.radius(11, 4));
        }
        assertTrue(enabled > 2800 && enabled < 3200);
    }
}
