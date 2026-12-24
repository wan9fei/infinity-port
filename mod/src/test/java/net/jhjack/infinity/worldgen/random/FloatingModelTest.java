package net.jhjack.infinity.worldgen.random;

import java.util.BitSet;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FloatingModelTest {
    @Test
    void allKindsFitTheirBudgetAtEveryCombinationOfBounds() {
        assertEquals(78, FloatingModel.WILD_COUNT);
        assertEquals(10, FloatingModel.MEGA_COUNT);
        assertEquals(88, FloatingModel.COUNT);
        var names = new HashSet<String>();
        for (int k = 0; k < FloatingModel.COUNT; k++) {
            String name = FloatingModel.name(k);
            assertTrue(names.add(name), name);
            var geometry = new HashSet<BitSet>();
            var radii = new HashSet<Integer>();
            // The 4 radii and 9 heights are coprime. Visit every pair once.
            for (int j = 0; j < 36; j++) {
                int r = 3 + j % 4, h = 8 + j % 9;
                var m = FloatingModel.make(k, 104729L * j, r, h);
                assertTrue(m.size() >= 4, name);
                assertTrue(m.radius() <= r && m.height() <= h, name);
                int min = h, max = -1, actualRadius = 0;
                var occupied = new BitSet(4096);
                for (int i = 0; i < m.size(); i++) {
                    int x = m.dx(i), y = m.dy(i), z = m.dz(i);
                    assertTrue(Math.abs(x) <= r && Math.abs(z) <= r && y >= 0 && y < h, name);
                    assertTrue(m.role(i) >= 1 && m.role(i) <= 4, name);
                    min = Math.min(min, y);
                    max = Math.max(max, y);
                    actualRadius = Math.max(actualRadius, Math.max(Math.abs(x), Math.abs(z)));
                    occupied.set(256 * y + 16 * (z + 8) + x + 8);
                }
                assertEquals(m.size(), occupied.cardinality(), name);
                assertEquals(0, min, name);
                assertEquals(m.height(), max + 1, name);
                assertEquals(m.radius(), actualRadius, name);
                geometry.add(occupied);
                radii.add(actualRadius);
            }
            assertTrue(geometry.size() >= 27, name);
            assertTrue(radii.size() > 1, name);
        }
    }

    @Test
    void sameSeedIsStableButFixedSizeStillAllowsDifferentSilhouettes() {
        for (int k = 0; k < FloatingModel.COUNT; k++) {
            String name = FloatingModel.name(k);
            var shapes = new HashSet<BitSet>();
            for (int j = 0; j < 36; j++) {
                long seed = 104729L * j;
                var m = FloatingModel.make(k, seed, 5, 13);
                var occupied = new BitSet(4096);
                for (int i = 0; i < m.size(); i++)
                    occupied.set(256 * m.dy(i) + 16 * (m.dz(i) + 8) + m.dx(i) + 8);
                shapes.add(occupied);
                if (j != 0)
                    continue;
                var again = FloatingModel.make(k, seed, 5, 13);
                assertEquals(m.size(), again.size(), name);
                for (int i = 0; i < m.size(); i++) {
                    assertEquals(m.dx(i), again.dx(i), name);
                    assertEquals(m.dy(i), again.dy(i), name);
                    assertEquals(m.dz(i), again.dz(i), name);
                    assertEquals(m.role(i), again.role(i), name);
                }
            }
            assertTrue(shapes.size() >= 27, name);
        }
    }

    @Test
    void miniatureGiantsPreserveEveryScaledStrokeAndMaterialRole() {
        for (int k = FloatingModel.WILD_COUNT; k < FloatingModel.COUNT; k++) {
            var type = MegaLandforms.Kind.valueOf(FloatingModel.name(k));
            var model = MegaNature.make(type, 5600263L, 6, 16);
            var small = FloatingModel.make(k, 5600263L, 6, 16);
            int[] n = {0};
            int[] offset = new int[3];
            model.paint(8, 0, 8, 0, 0, (x, y, z, role) -> {
                int i = n[0]++;
                if (i == 0) {
                    offset[0] = x - small.dx(i);
                    offset[1] = y - small.dy(i);
                    offset[2] = z - small.dz(i);
                }
                assertEquals(x, small.dx(i) + offset[0]);
                assertEquals(y, small.dy(i) + offset[1]);
                assertEquals(z, small.dz(i) + offset[2]);
                assertEquals(role, small.role(i));
            });
            assertEquals(n[0], small.size(), type.name());
        }
    }

    @Test
    void invalidBoundsCannotOverflowPackedCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> FloatingModel.make(-1, 0, 3, 8));
        assertThrows(IllegalArgumentException.class, () -> FloatingModel.make(FloatingModel.COUNT, 0, 3, 8));
        assertThrows(IllegalArgumentException.class, () -> FloatingModel.make(0, 0, 2, 8));
        assertThrows(IllegalArgumentException.class, () -> FloatingModel.make(0, 0, 7, 8));
        assertThrows(IllegalArgumentException.class, () -> FloatingModel.make(0, 0, 3, 7));
        assertThrows(IllegalArgumentException.class, () -> FloatingModel.make(0, 0, 3, 17));
    }
}
