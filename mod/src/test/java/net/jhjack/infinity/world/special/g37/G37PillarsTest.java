package net.jhjack.infinity.world.special.g37;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link G37Pillars}: the per-chunk lottery and the pixel-circle geometry of 20w14's
 * pillars dimension.
 *
 * <p>The 3D fill needs a {@code WorldGenLevel} and is exercised on the server; this pins the numbers
 * it writes.
 */
class G37PillarsTest {

    @Test
    @DisplayName("the chunk RNG is the 1.16 setBaseChunkSeed arithmetic")
    void chunkSeedMatchesTheOriginal() {
        assertEquals(0L, G37Pillars.chunkSeed(0, 0));
        assertEquals(341873128712L, G37Pillars.chunkSeed(1, 0));
        assertEquals(132897987541L, G37Pillars.chunkSeed(0, 1));
        assertEquals(341873128712L + 132897987541L, G37Pillars.chunkSeed(1, 1));
        assertEquals(-341873128712L, G37Pillars.chunkSeed(-1, 0));
        assertNotEquals(G37Pillars.chunkSeed(1, 0), G37Pillars.chunkSeed(0, 1));
    }

    @Test
    @DisplayName("hasPillar is deterministic and about one chunk in ten")
    void hasPillarIsOneInTen() {
        int pillars = 0;
        int total = 0;
        for (int chunkX = -50; chunkX < 50; chunkX++) {
            for (int chunkZ = -50; chunkZ < 50; chunkZ++) {
                boolean first = G37Pillars.hasPillar(chunkX, chunkZ);
                assertEquals(first, G37Pillars.hasPillar(chunkX, chunkZ), "not deterministic");
                if (first) {
                    pillars++;
                }
                total++;
            }
        }
        assertEquals(10_000, total);
        // 10%: allow a generous window so the test never depends on the exact RNG implementation.
        assertTrue(pillars > 800 && pillars < 1200,
                "expected about 1000 pillars in " + total + " chunks, got " + pillars);
    }

    @Test
    @DisplayName("the core is sqrt(k²+1), the ring is sqrt((k+3)²+1)")
    void radiiMatchTheOriginalSquares() {
        assertEquals(2, G37Pillars.coreLimitSq(1));
        assertEquals(5, G37Pillars.coreLimitSq(2));
        assertEquals(101, G37Pillars.coreLimitSq(10));

        assertEquals(17, G37Pillars.ringLimitSq(1));
        assertEquals(26, G37Pillars.ringLimitSq(2), "(2+3)² + 1");
        assertEquals(170, G37Pillars.ringLimitSq(10));

        assertEquals(4, G37Pillars.extent(1), "i1 = k + 3");
        assertEquals(13, G37Pillars.extent(10));
    }

    @Test
    @DisplayName("the radius roll is 1..10")
    void radiusRollRange() {
        RandomSource random = RandomSource.create(0L);
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int i = 0; i < 5_000; i++) {
            int radius = G37Pillars.drawRadius(random);
            min = Math.min(min, radius);
            max = Math.max(max, radius);
        }
        assertEquals(G37Pillars.MIN_RADIUS, min);
        assertEquals(G37Pillars.MAX_RADIUS, max);
    }

    @Test
    @DisplayName("core and ring are disjoint and exhaustive inside the extent")
    void coreAndRingPartitionTheArea() {
        int radius = 4;
        int extent = G37Pillars.extent(radius);
        int core = 0;
        int ring = 0;
        int outside = 0;
        for (int dx = -extent; dx <= extent; dx++) {
            for (int dz = -extent; dz <= extent; dz++) {
                boolean inCore = G37Pillars.isCore(radius, dx, dz);
                boolean inRing = G37Pillars.isRing(radius, dx, dz);
                assertFalse(inCore && inRing, "(" + dx + "," + dz + ") is both core and ring");
                if (inCore) {
                    core++;
                } else if (inRing) {
                    ring++;
                } else {
                    outside++;
                }
                // Symmetric in every direction (the original uses squared distances).
                assertEquals(inCore, G37Pillars.isCore(radius, -dx, -dz));
                assertEquals(inCore, G37Pillars.isCore(radius, dz, dx));
            }
        }
        // The lattice points of a circle of radius sqrt(17) ≈ 4.12: 57 columns.
        assertTrue(core > 45 && core < 70, "core columns = " + core);
        // The outer circle is sqrt(50) ≈ 7.07: 161 columns, so the 3-wide ring is 104.
        assertTrue(ring > 90 && ring < 120, "ring columns = " + ring);
        assertTrue(outside > 0, "the square extent is bigger than the outer circle");
    }

    @Test
    @DisplayName("a radius-10 pillar covers its centre and leaves the ring around it empty")
    void radiusTenGeometry() {
        assertTrue(G37Pillars.isCore(10, 0, 0));
        assertTrue(G37Pillars.isCore(10, 10, 0), "100 <= 101");
        assertFalse(G37Pillars.isCore(10, 11, 0), "121 > 101");
        assertTrue(G37Pillars.isRing(10, 11, 0), "121 <= 170");
        assertTrue(G37Pillars.isRing(10, 13, 0), "169 <= 170");
        assertFalse(G37Pillars.isRing(10, 14, 0), "196 > 170");
        assertFalse(G37Pillars.isRing(10, 0, 0));
    }

    @Test
    @DisplayName("chunkCentreIsClear requires the chunk and its three east/south neighbours to be free")
    void chunkCentreClearNeedsFourFreeChunks() {
        for (int chunkX = -20; chunkX <= 20; chunkX++) {
            for (int chunkZ = -20; chunkZ <= 20; chunkZ++) {
                boolean expected = !G37Pillars.hasPillar(chunkX, chunkZ)
                        && !G37Pillars.hasPillar(chunkX + 1, chunkZ)
                        && !G37Pillars.hasPillar(chunkX, chunkZ + 1)
                        && !G37Pillars.hasPillar(chunkX + 1, chunkZ + 1);
                assertEquals(expected, G37Pillars.chunkCentreIsClear(chunkX, chunkZ),
                        "chunkCentreIsClear(" + chunkX + "," + chunkZ + ")");
            }
        }
    }
}
