package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;
import net.jhjack.infinity.worldgen.random.MegastructureLayout.Kind;
import net.jhjack.infinity.worldgen.random.MegastructureLayout.Site;
import org.junit.jupiter.api.Test;

class MegastructureLayoutTest {
    private static final MountainField FIELD = new MountainField(-80513799L, -64, 384, 43);

    @Test void highReliefWithBroadSlopesAndABuildableValley() {
        int lo = 320, hi = -64, ocean = 0, gentle = 0, total = 0;
        var other = new MountainField(251L, -64, 384, 43);
        int distinct = 0;
        for (int x = -4096; x <= 4096; x += 64) {
            for (int z = -4096; z <= 4096; z += 64) {
                int y = FIELD.groundAt(x, z);
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
                if (y < FIELD.sea()) ocean++;
                if (y != other.groundAt(x, z)) distinct++;
                if (Math.abs(FIELD.elevation(x + 1, z) - FIELD.elevation(x, z)) < .5) gentle++;
                total++;
            }
        }
        assertTrue(lo < 0 && hi > 250);
        assertTrue(ocean > total / 10 && ocean < total * 3 / 4);
        assertTrue(gentle > total * .85 && distinct > total * .8);
        assertTrue(FIELD.groundAt(0, 0) > FIELD.sea());
        assertEquals(Kind.GATE, MegastructureLayout.at(FIELD, 0, 0).kind());
        assertEquals(Kind.ORRERY, MegastructureLayout.at(FIELD, 0, -1).kind());
    }

    @Test void sitesStayInOneCellEvenAtNegativeCoordinates() {
        var shapes = EnumSet.noneOf(Kind.class);
        for (int v = -12; v <= 12; v++) for (int u = -12; u <= 12; u++) {
            var site = MegastructureLayout.site(FIELD, u, v);
            if (site == null) continue;
            shapes.add(site.kind());
            assertTrue(site.base() + site.rise() < FIELD.bottom() + FIELD.height());
            for (int dx : new int[]{-site.radius(), site.radius()}) {
                for (int dz : new int[]{-site.radius(), site.radius()}) {
                    assertEquals(site, MegastructureLayout.at(FIELD, site.x() + dx, site.z() + dz));
                }
            }
        }
        assertEquals(EnumSet.allOf(Kind.class), shapes);
    }

    @Test void newWorldsHaveNoSpecialEntranceMonuments() {
        for (int row : new int[]{-1, 0}) {
            var shapes = EnumSet.noneOf(Kind.class);
            for (long seed = 0; seed < 256; seed++) {
                var field = new MountainField(seed, CityDistrict.BOTTOM, CityDistrict.HEIGHT, 128, true);
                var site = MegastructureLayout.site(field, 0, row);
                if (site != null && CityDistrict.allowsMonument(seed, site, true)) shapes.add(site.kind());
            }
            assertEquals(EnumSet.allOf(Kind.class), shapes);
        }
    }

    @Test void landmarkClearanceMatchesAllNearbyShiftedDistricts() {
        var field = new MountainField(-80513799L, CityDistrict.BOTTOM, CityDistrict.HEIGHT, 128, true);
        int pitch = CityDistrict.PITCH;
        int rejected = 0, allowed = 0;
        for (int u = -32; u <= 32; u++) for (int v = -32; v <= 32; v++) {
            Site site = MegastructureLayout.site(field, u, v);
            if (site == null) continue;
            boolean fits = true;
            for (int dx = -pitch; dx <= pitch; dx += pitch) for (int dz = -pitch; dz <= pitch; dz += pitch) {
                var city = CityDistrict.at(field.seed(), site.x() + dx, site.z() + dz, true);
                if (city.includes(site.x(), site.z(), site.radius() + 96)) fits = false;
            }
            assertEquals(fits, CityDistrict.allowsMonument(field.seed(), site, true));
            if (fits) allowed++;
            else rejected++;
        }
        assertTrue(allowed > 0 && rejected > 0);
    }

    @Test void allSixBuildingsAreFaceConnectedIncludingTheHighestRingsAndSpires() {
        for (var shape : Kind.values()) for (int r : new int[]{43, 59, 71}) {
            int nominal = switch (shape) {
                case GATE -> r * 11 / 4;
                case ORRERY -> r * 12 / 5;
                case ZIGGURAT -> r * 7 / 4;
                case COOLING_TOWER -> r * 16 / 5;
                case BASILICA -> r * 9 / 4;
                case SKYBRIDGE -> r * 3;
            };
            verify(new Site(shape, 0, 0, 0, r, 64, nominal, false));
            verify(new Site(shape, 0, 0, 0, r, 64, r * 7 / 5, true));
        }
    }

    private static void verify(Site site) {
        int r = site.radius(), w = 2 * r + 3, plane = w * w;
        boolean[] filled = new boolean[plane * (site.rise() + 3)];
        int total = 0, root = 0;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            var column = site.column(x, z);
            int offset = (x + r + 1) + w * (z + r + 1) + plane;
            for (int y = 0; y <= site.rise(); y++) {
                if (column.block(y) == MegastructureLayout.EMPTY) continue;
                filled[offset + y * plane] = true;
                if (y == 0) root = offset;
                total++;
            }
        }
        assertTrue(total > 20_000 && root > 0, site::toString);
        int[] offsets = {1, -1, w, -w, plane, -plane};
        int[] queue = new int[total];
        queue[0] = root;
        filled[root] = false;
        int reached = 1;
        for (int i = 0; i < reached; i++) {
            for (int d : offsets) {
                int p = queue[i] + d;
                if (!filled[p]) continue;
                filled[p] = false;
                queue[reached++] = p;
            }
        }
        assertEquals(total, reached, site::toString);
    }
}
