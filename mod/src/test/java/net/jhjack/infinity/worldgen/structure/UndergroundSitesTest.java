package net.jhjack.infinity.worldgen.structure;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class UndergroundSitesTest {
    @Test void distinctTypesDensitiesAndWorldSeeds() {
        var types = new HashSet<String>();
        var chances = new HashSet<Integer>();
        for (int i = 0; i < 2000; i++) {
            long key = UndergroundSites.siteSeed(i, 8, 8);
            types.add(UndergroundSites.choose(key));
            int chance = UndergroundSites.chance("_generated:" + i);
            assertTrue(chance >= 24 && chance <= 88);
            chances.add(chance);
            assertEquals(key, UndergroundSites.siteSeed(i, 8, 8));
        }
        assertEquals(new HashSet<>(UndergroundSites.TYPES), types);
        assertEquals(65, chances.size());
        assertTrue((UndergroundSites.SEPARATION + 1) * 16 >= 2 * (80 + 8));
    }

    @Test void avoidsVoidThinIslandsAndOpenLiquid() {
        int none = UndergroundSites.ABSENT;
        assertEquals(none, UndergroundSites.floor(71, -64, 319, 28, y -> false, y -> false));
        assertEquals(none, UndergroundSites.floor(71, -64, 319, 28, y -> y > 90 && y < 110, y -> false));
        assertEquals(none, UndergroundSites.floor(71, 0, 127, 32, y -> y < 28 || y > 118,
                y -> y >= 28 && y <= 85));
        assertEquals(none, UndergroundSites.floor(71, 0, 56, 36, y -> true, y -> false));
    }

    @Test void prefersAnExistingCavernAndLeavesTheCeilingAndTrapRoom() {
        for (int i = 0; i < 300; i++) {
            int y = UndergroundSites.floor(i, 0, 127, 41, h -> h < 50 || h > 96, h -> h < 32);
            assertEquals(50, y);
            int below = UndergroundSites.floor(i, -64, 20, 28, h -> h <= 20, h -> false);
            assertTrue(below >= -64 + 19 && below <= -12);
        }
    }
}
