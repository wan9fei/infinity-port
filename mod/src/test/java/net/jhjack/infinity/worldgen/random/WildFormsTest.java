package net.jhjack.infinity.worldgen.random;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.SplittableRandom;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WildFormsTest {
    @Test
    void independentShapesAcrossChunkBoundaries() {
        assertEquals(78, WildKind.SKY.length);
        assertEquals(26, WildKind.PATCH.length);
        int all = 0, largest = 0, smallest = Integer.MAX_VALUE;
        for (var kind : WildKind.values()) {
            var distinct = new HashSet<Long>();
            var silhouettes = new HashSet<Long>();
            int low = Integer.MAX_VALUE, high = 0;
            for (int i = 0; i < 24; i++) {
                int r = kind.local ? 7 : 32;
                long seed = Seeds.mix64(725361 + 897L * i);
                var model = kind.build(seed, r, kind.local ? 20 : 64);
                var stats = render(model, false);
                if (i == 0) {
                    assertEquals(model, kind.build(seed, r, kind.local ? 20 : 64));
                    assertEquals(stats, render(model, true), kind + " depends on order");
                }
                assertTrue(stats.size > 0, kind + " empty " + seed);
                low = Math.min(low, stats.size);
                high = Math.max(high, stats.size);
                all += stats.size;
                distinct.add(stats.hash);
                silhouettes.add(stats.geometry);
            }
            System.out.println("FORM " + kind + " " + low + " " + high + " distinct=" + distinct.size()
                    + " geometry=" + silhouettes.size());
            assertTrue(silhouettes.size() >= 22, kind + " relies on material changes");
            assertTrue(distinct.size() >= 22, kind.toString());
            smallest = Math.min(smallest, low);
            largest = Math.max(largest, high);
        }
        System.out.println("RANGE " + smallest + ".." + largest + ", voxels=" + all);
    }

    @Test
    void giantFormsChangeGeometryAtTheSameSiteAndScale() {
        var kinds = EnumSet.noneOf(MegaLandforms.Kind.class);
        for (int i = 0; i < 1024; i++) {
            var kind = MegaNature.select(i);
            if (kind != null) kinds.add(kind);
        }
        assertEquals(10, kinds.size());
        for (var kind : kinds) {
            var geometry = new HashSet<Long>();
            for (int i = 0; i < 12; i++) {
                long seed = Seeds.mix64(6161 + 41L * i);
                var model = MegaNature.make(kind, seed, 94, 175);
                var sample = render(model, false);
                assertTrue(sample.size > 1000, kind + " too small at " + seed);
                assertTrue(geometry.add(sample.geometry), kind + " duplicate at " + seed);
                if (i == 0) {
                    assertEquals(model, MegaNature.make(kind, seed, 94, 175));
                    assertEquals(sample, render(model, true), kind + " depends on order");
                }
            }
        }
    }

    @Test
    void symmetricCellsHaveIndependentRandomStreams() {
        var natural = new HashSet<Long>();
        var details = new HashSet<SkyVariation>();
        for (int u = -64; u <= 64; u++) {
            for (int v = -64; v <= 64; v++) {
                long seed = 5600263L;
                var a = WildForms.anchor(seed, u, v);
                assertTrue(natural.add(a.salt()), "duplicated natural form at " + u + "," + v);
                var s = SkyForms.anchor(seed, 192 * u, 192 * v);
                if (s != null) {
                    var site = SkyForms.site(s, 3137, -64, 319, 63, false);
                    assertTrue(details.add(site.variation()), "duplicated sky detail at " + u + "," + v);
                }
            }
        }
        assertEquals(16641, natural.size());
        assertTrue(details.size() > 9000);
    }

    @Test
    void smallGroundFormsStillHaveSubstanceAtMinimumRadius() {
        for (var kind : WildKind.PATCH) {
            var distinct = new HashSet<Long>();
            int smallest = Integer.MAX_VALUE;
            for (int i = 0; i < 256; i++) {
                var model = kind.build(Seeds.mix64(5600263L + i), 4 + (i & 3), 9 + i / 4 % 13);
                var sample = render(model, false);
                smallest = Math.min(smallest, sample.size);
                distinct.add(sample.geometry);
            }
            System.out.println("SMALL " + kind + " min=" + smallest + " geometry=" + distinct.size());
            assertTrue(smallest >= 8, kind + " collapsed to " + smallest + " blocks");
            assertTrue(distinct.size() > 220, kind + " too few distinct shapes at small sizes");
        }
    }

    private record Sample(int size, long hash, long geometry) {}
    private static Sample render(Growth.Model m, boolean rev) {
        int cx = -17, cz = 34, cy = 66;
        int[] count = {0};
        long[] sum = {0, 0};
        int xMin = (cx - m.radius()) >> 4, xMax = (cx + m.radius()) >> 4;
        int zMin = (cz - m.radius()) >> 4, zMax = (cz + m.radius()) >> 4;
        for (int i = xMin; i <= xMax; i++)
            for (int j = zMin; j <= zMax; j++) {
                int x0 = (rev ? xMax - i + xMin : i) * 16, z0 = (rev ? zMax - j + zMin : j) * 16;
                m.paint(cx, cy, cz, x0, z0, (x, y, z, k) -> {
                    if (k < 1 || k > 4 || x < x0 || x >= x0 + 16 || z < z0 || z >= z0 + 16 || y < cy
                            || y >= cy + m.height() || Math.abs(x - cx) > m.radius() || Math.abs(z - cz) > m.radius())
                        fail("bounds " + x + "," + y + "," + z);
                    count[0]++;
                    long voxel = ((long) x << 40) ^ ((long) z << 16) ^ (y << 4);
                    sum[0] += Seeds.mix64(voxel ^ k);
                    sum[1] += Seeds.mix64(voxel);
                });
            }
        return new Sample(count[0], sum[0], sum[1]);
    }

    @Test
    void pathsAreConnectedEvenWhenSplitAcrossChunks() {
        for (var k : new WildKind[] {WildKind.HAIRLINE, WildKind.ZIGZAG})
            for (int i = 0; i < 90; i++) {
                var m = k.build(i, 8 + i % 29, 37);
                var remaining = new HashSet<Integer>();
                for (int x = -48; x < 48; x += 16)
                    for (int z = -48; z < 48; z += 16)
                        m.paint(0, 0, 0, x, z, (a, y, b, role) -> remaining.add((a + 64) * 16384 + y * 128 + b + 64));
                var pending = new ArrayDeque<Integer>();
                int first = remaining.iterator().next();
                remaining.remove(first);
                pending.add(first);
                while (!pending.isEmpty()) {
                    int a = pending.remove();
                    for (int d : new int[] {1, -1, 128, -128, 16384, -16384})
                        if (remaining.remove(a + d))
                            pending.add(a + d);
                }
                assertTrue(remaining.isEmpty(), k + " broken at " + i);
            }
    }

    @Test
    void biomeMixCanReachEveryFormAndStaysInsideCells() {
        var kinds = EnumSet.noneOf(WildKind.class);
        int sky = 0, patch = 0;
        for (int i = -10000; i < 10000; i++) {
            var a = WildForms.anchor(5600263L, i, -i);
            var b = WildForms.anchor(5600263L, i, -i);
            assertEquals(a, b);
            var spec = WildForms.pick(a.salt(), Math.abs(i), false);
            if (spec != null) {
                sky++;
                kinds.add(spec.kind());
                assertTrue(a.x() - spec.radius() >= i * WildForms.SPAN
                        && a.x() + spec.radius() < (i + 1) * WildForms.SPAN);
                assertTrue(a.z() - spec.radius() >= -i * WildForms.SPAN
                        && a.z() + spec.radius() < (-i + 1) * WildForms.SPAN);
            }
            var micro = WildForms.pick(WildForms.patchSeed(700, i * 16, -i * 16), Math.abs(i), true);
            if (micro != null) {
                patch++;
                kinds.add(micro.kind());
                assertTrue(micro.radius() <= 7);
            }
        }
        assertEquals(EnumSet.allOf(WildKind.class), kinds);
        assertTrue(sky > 11900 && sky < 13400);
        assertTrue(patch > 4100 && patch < 5300);
    }
    @Test
    void oldSceneryHasIndependentInteriorParameters() {
        Set<Integer> links = new HashSet<>(), petals = new HashSet<>();
        Set<Double> mid = new HashSet<>(), inner = new HashSet<>(), core = new HashSet<>();
        var random = new SplittableRandom(310);
        for (int i = 0; i < 500; i++) {
            long seed = random.nextLong();
            var v = SkyVariation.of(seed);
            assertEquals(v, SkyVariation.of(seed));
            assertTrue(v.core() >= .14 && v.core() < .48 && v.core() < v.innerGap());
            assertTrue(v.rings() >= 2 && v.rings() <= 6);
            assertTrue(v.linkSpacing() + 2 * v.linkTube() < 2);
            double r = .985 / (1. + (v.rings() - 1) * .5 * v.linkSpacing() + v.linkTube());
            for (int j = 0; j < v.rings(); j++) {
                double x = (j - (v.rings() - 1) * .5) * v.linkSpacing() * r;
                assertNotEquals(0, v.links(x, j % 2 == 0 ? r : 0, j % 2 == 0 ? 0 : r));
            }
            links.add(v.rings());
            petals.add(v.petals());
            core.add(v.core());
            mid.add(v.middleAngle());
            inner.add(v.innerAngle());
        }
        assertEquals(5, links.size());
        assertEquals(10, petals.size());
        assertEquals(500, core.size());
        assertEquals(500, mid.size());
        assertEquals(500, inner.size());
    }
}
