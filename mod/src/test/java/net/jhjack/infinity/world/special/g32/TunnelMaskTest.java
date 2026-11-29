package net.jhjack.infinity.world.special.g32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The sea-lantern tunnels of 20w14inf's {@code G32}, ported from the {@code BitSet}s and
 * {@code appendSide} of {@code G32.java:62-150}.
 *
 * <p>{@code sectionPosToInt(i, j, k) = i << 8 | j << 4 | k}, the six prisms are 4 × 4 × 10 with the
 * 6³ chamber in the middle of a 16³ section, and each neighbour connection is one
 * {@code Random#nextBoolean} after two {@code setBaseChunkSeed} calls. The golden vectors of
 * {@code chunk (0,0)} come from the reference RNG.
 */
class TunnelMaskTest {

    @Test
    @DisplayName("sectionPosToInt packs x, y, z as i<<8 | j<<4 | k")
    void index() {
        assertEquals(0, TunnelMask.index(0, 0, 0));
        assertEquals(1, TunnelMask.index(0, 0, 1));
        assertEquals(16, TunnelMask.index(0, 1, 0));
        assertEquals(256, TunnelMask.index(1, 0, 0));
        assertEquals(291, TunnelMask.index(1, 2, 3));
        assertEquals(4095, TunnelMask.index(15, 15, 15));
        assertEquals(4096, TunnelMask.VOLUME);
    }

    @Test
    @DisplayName("north: 4x4 opening from the -Z face to z=8")
    void northPrism() {
        for (int x = 6; x < 10; x++) {
            for (int y = 6; y < 10; y++) {
                for (int z = 0; z <= 8; z++) {
                    assertTrue(TunnelMask.north(x, y, z), "N (" + x + "," + y + "," + z + ")");
                }
            }
        }
        assertFalse(TunnelMask.north(5, 6, 0));
        assertFalse(TunnelMask.north(6, 6, 9));
        assertFalse(TunnelMask.south(6, 6, 6), "south starts at z=7");
        assertTrue(TunnelMask.south(6, 6, 15));
        assertTrue(TunnelMask.south(6, 6, 7));
        assertTrue(TunnelMask.west(0, 6, 6));
        assertTrue(TunnelMask.west(8, 6, 6));
        assertFalse(TunnelMask.west(9, 6, 6));
        assertTrue(TunnelMask.east(15, 6, 6));
        assertTrue(TunnelMask.east(7, 6, 6));
        assertFalse(TunnelMask.east(6, 6, 6));
        assertTrue(TunnelMask.up(6, 15, 6));
        assertTrue(TunnelMask.up(6, 7, 6));
        assertFalse(TunnelMask.up(6, 6, 6));
        assertTrue(TunnelMask.down(6, 0, 6));
        assertTrue(TunnelMask.down(6, 8, 6));
        assertFalse(TunnelMask.down(6, 9, 6));
    }

    @Test
    @DisplayName("chamber: the 6^3 node at (5..10)^3")
    void chamber() {
        for (int x = 5; x <= 10; x++) {
            for (int y = 5; y <= 10; y++) {
                for (int z = 5; z <= 10; z++) {
                    assertTrue(TunnelMask.chamber(x, y, z), "chamber (" + x + "," + y + "," + z + ")");
                }
            }
        }
        assertFalse(TunnelMask.chamber(4, 5, 5));
        assertFalse(TunnelMask.chamber(11, 5, 5));
        assertFalse(TunnelMask.chamber(5, 4, 5));
        assertFalse(TunnelMask.chamber(5, 5, 11));
    }

    @Test
    @DisplayName("chunk (0,0) section 6 draws E/W/S: its chamber and three arms are open")
    void goldenSectionSix() {
        boolean[] mask = TunnelMask.sectionMask(0, 6, 0);
        // chamber
        assertTrue(mask[TunnelMask.index(8, 8, 8)]);
        assertTrue(mask[TunnelMask.index(5, 5, 5)]);
        assertTrue(mask[TunnelMask.index(10, 10, 10)]);
        // east arm (x 7..15), west arm (x 0..8), south arm (z 7..15)
        assertTrue(mask[TunnelMask.index(15, 9, 6)]);
        assertTrue(mask[TunnelMask.index(0, 9, 6)]);
        assertTrue(mask[TunnelMask.index(6, 9, 15)]);
        // north arm not drawn, upstream not drawn
        assertFalse(mask[TunnelMask.index(6, 6, 0)]);
        assertFalse(mask[TunnelMask.index(6, 15, 6)]);
        assertFalse(mask[TunnelMask.index(6, 0, 6)]);
    }

    @Test
    @DisplayName("section 0 has no downward connection, section 14 draws nothing at all")
    void edgeSections() {
        boolean[] section0 = TunnelMask.sectionMask(0, 0, 0);
        // the -Y draw is skipped for y = -1, so nothing of TUNNEL_D can be open
        assertFalse(section0[TunnelMask.index(6, 0, 6)]);
        assertTrue(section0[TunnelMask.index(6, 8, 0)], "north arm of section 0");
        assertEquals(false, section0[TunnelMask.index(6, 15, 6)], "no up arm in section 0");

        boolean[] section14 = TunnelMask.sectionMask(0, 14, 0);
        for (boolean open : section14) {
            assertFalse(open, "section 14 of chunk (0,0) draws no connection -> fully solid");
        }
        assertEquals(TunnelMask.VOLUME, TunnelMask.lanternCount(section14));
    }

    @Test
    @DisplayName("section masks are deterministic and 0 < lanterns <= 4096")
    void determinism() {
        Set<Integer> lanternCounts = new HashSet<>();
        for (int chunkX = -4; chunkX <= 4; chunkX++) {
            for (int chunkZ = -4; chunkZ <= 4; chunkZ++) {
                for (int section = 0; section < TunnelMask.SECTIONS; section++) {
                    boolean[] first = TunnelMask.sectionMask(chunkX, section, chunkZ);
                    boolean[] second = TunnelMask.sectionMask(chunkX, section, chunkZ);
                    assertArrayEquals(first, second);
                    int lanterns = TunnelMask.lanternCount(first);
                    assertTrue(lanterns > 0 && lanterns <= TunnelMask.VOLUME);
                    lanternCounts.add(lanterns);
                }
            }
        }
        assertTrue(lanternCounts.size() > 2, "the mask must vary between sections");
    }

    @Test
    @DisplayName("the spawn chamber of chunk (0,0) section 6 is open and has a floor")
    void spawnIsInsideTheChamber() {
        boolean[] mask = TunnelMask.sectionMask(0, TunnelMask.SPAWN_SECTION, 0);
        int spawnY = TunnelMask.SPAWN_Y;
        int localY = spawnY - TunnelMask.SPAWN_SECTION * TunnelMask.SIZE;
        assertEquals(5, localY);
        assertTrue(mask[TunnelMask.index(8, localY, 8)], "spawn block must be air");
        assertTrue(mask[TunnelMask.index(8, localY + 1, 8)], "head room");
        // the floor (one block below the chamber) is a sea lantern
        assertFalse(mask[TunnelMask.index(8, localY - 1, 8)]);
        assertEquals(5, TunnelMask.CHAMBER_MIN);
        assertEquals(101, spawnY);
        assertEquals(101, G32Dimension.SPAWN.getY());
        assertEquals(8, G32Dimension.SPAWN.getX());
        assertEquals(8, G32Dimension.SPAWN.getZ());
    }

    @Test
    @DisplayName("G32 registers as 'tunnels' after the framework bootstrap")
    void registersAsTunnels() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
        SpecialDimensions.bootstrap();

        SpecialDimension tunnels = SpecialDimensions.forId(SpecialDimensionIds.G32);
        assertNotNull(tunnels, "g32.G32Dimension must be found by the bootstrap");
        assertEquals("tunnels", tunnels.name());
        assertFalse(tunnels.usesGeneratedBiomes());
    }
}
