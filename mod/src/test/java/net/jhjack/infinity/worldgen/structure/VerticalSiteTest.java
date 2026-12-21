package net.jhjack.infinity.worldgen.structure;

import static net.jhjack.infinity.worldgen.structure.LandmarkMode.*;
import static net.jhjack.infinity.worldgen.structure.UndergroundSites.ABSENT;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class VerticalSiteTest {
    @Test void separatePlacementsOnOneColumn() {
        for (int i = 0; i < 256; i++) {
            int surface = VerticalSite.choose(SURFACE, i, -64, 319, 16, 14, -64, y -> y <= 68, y -> false);
            int cave = VerticalSite.choose(UNDERGROUND, i, -64, 319, 16, 14, -64, y -> y <= 68, y -> false);
            int sky = VerticalSite.choose(FLOATING, i, -64, 319, 16, 14, -64, y -> y <= 68, y -> false);
            assertEquals(69, surface);
            assertTrue(cave >= -45 && cave + 14 + 5 <= 64);
            assertTrue(sky - 16 >= 75 && sky + 14 <= 317);
        }
    }

    @Test void aLakeIsNotASurfaceCaveAndAClosedRoofCanHaveAShelf() {
        assertEquals(ABSENT, VerticalSite.choose(SURFACE, 1, -64, 319, 2, 7, -64,
                y -> y <= -30 || y >= 52 && y <= 62, y -> y > 62 && y <= 68));
        assertEquals(60, VerticalSite.choose(SURFACE, 1, 0, 127, 2, 7, 36,
                y -> y < 60 || y > 120, y -> false));
        assertEquals(ABSENT, VerticalSite.choose(SURFACE, 1, -64, 319, 2, 7, -64,
                y -> y == 317 || y < 40, y -> false));
    }

    @Test void neverBreachHeightOrLavaLimits() {
        for (var mode : LandmarkMode.values()) {
            assertEquals(ABSENT, VerticalSite.choose(mode, 5, 0, 31, 20, 20, 0, y -> true, y -> false));
        }
        assertEquals(ABSENT, VerticalSite.choose(UNDERGROUND, 5, 0, 127, 16, 14, 36, y -> y <= 68, y -> false));
        int safe = VerticalSite.choose(UNDERGROUND, 5, 0, 127, 16, 14, 36, y -> y <= 102, y -> false);
        assertTrue(safe >= 52 && safe + 14 <= 93);
    }

    @Test void onlyFloatingCanUseEmptySpaceAndRequiresNoSupport() {
        for (var mode : LandmarkMode.values()) {
            int y = VerticalSite.choose(mode, 2, -128, 255, 19, 32, -128, i -> false, i -> false);
            if (mode == FLOATING) assertTrue(y >= -103 && y + 32 <= 253);
            else assertEquals(ABSENT, y);
        }
        assertEquals(ABSENT, VerticalSite.choose(UNDERGROUND, 2, -128, 255, 19, 32, -128,
                y -> y >= 68 && y <= 70, y -> false));
    }
}
