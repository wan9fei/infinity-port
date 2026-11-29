package net.jhjack.infinity.world.special.g03;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.jhjack.infinity.worldgen.RandomStructureSelection;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pure layout of 20w14inf's {@code G03} fleet: which chunks start a ship structure, where the
 * three ships are, which ships reach into a given chunk (the port's per-chunk slicing), and the port's
 * mapping of 1.16 structure index 16 ({@code ship}).
 *
 * <p>The expected values come from {@code G03.ShipFeature#isFeatureChunk} and
 * {@code G03.ShipStart#generatePieces} ({@code G03.java:138-140, 197-202}).
 */
class G03FleetLayoutTest {

    @Test
    @DisplayName("ship structures start in every even/even chunk")
    void structureChunksAreEvenEven() {
        assertTrue(ShipGrid.isStructureChunk(0, 0));
        assertTrue(ShipGrid.isStructureChunk(2, 4));
        assertTrue(ShipGrid.isStructureChunk(-2, -4));
        assertFalse(ShipGrid.isStructureChunk(1, 0));
        assertFalse(ShipGrid.isStructureChunk(0, 1));
        assertFalse(ShipGrid.isStructureChunk(3, 5));
        // (i & 1) == 0 is true for negative even numbers as well.
        assertTrue(ShipGrid.isStructureChunk(-1 & ~1, 2));
    }

    @Test
    @DisplayName("one start = three ships at y=50/100/150 at i*16+9 / j*16+9")
    void threeShipsPerStructureChunk() {
        List<BlockPos> ships = ShipGrid.shipsIn(2, 4);
        assertEquals(3, ships.size(), "G03.ShipStart adds exactly three pieces");
        assertEquals(List.of(new BlockPos(41, 50, 73), new BlockPos(41, 100, 73),
                new BlockPos(41, 150, 73)), ships);
        assertEquals(List.of(50, 100, 150), List.of(ShipGrid.LAYERS[0], ShipGrid.LAYERS[1],
                ShipGrid.LAYERS[2]));
        assertEquals(9, ShipGrid.ANCHOR_OFFSET);
        assertEquals(List.of(), ShipGrid.shipsIn(3, 4), "odd chunks start no structure");
        assertEquals(List.of(new BlockPos(9, 50, 9), new BlockPos(9, 100, 9),
                new BlockPos(9, 150, 9)), ShipGrid.shipsIn(0, 0));
    }

    @Test
    @DisplayName("the per-chunk slicing covers exactly the ships whose template reaches into it")
    void overlappingShipsMatchesBruteForce() {
        int sizeX = ShipGrid.TEMPLATE_SIZE_X;
        int sizeZ = ShipGrid.TEMPLATE_SIZE_Z;

        for (int chunkX = -5; chunkX <= 5; chunkX++) {
            for (int chunkZ = -5; chunkZ <= 5; chunkZ++) {
                List<BlockPos> expected = bruteForce(chunkX, chunkZ, sizeX, sizeZ);
                List<BlockPos> actual =
                        ShipGrid.overlappingShips(chunkX, chunkZ, sizeX, sizeZ);
                assertEquals(expected, actual, "chunk [" + chunkX + ", " + chunkZ + "]");
            }
        }
    }

    @Test
    @DisplayName("chunk (0,0) sees six ship slices (its own and the ones from the -Z neighbour)")
    void chunkZeroSlices() {
        List<BlockPos> ships = ShipGrid.overlappingShips(0, 0,
                ShipGrid.TEMPLATE_SIZE_X, ShipGrid.TEMPLATE_SIZE_Z);
        // x: only i = 0 (anchor 9, template 13 wide -> 9..21 reaches chunk 0..15)
        // z: j = -2 (anchor -23, template 29 long -> -23..5 reaches chunk 0..15) and j = 0 (9..37)
        List<BlockPos> expected = new ArrayList<>();
        for (int j : new int[] {-2, 0}) {
            expected.addAll(ShipGrid.shipsIn(0, j));
        }
        assertEquals(expected, ships);
        assertEquals(6, ships.size());
        for (BlockPos ship : ships) {
            assertTrue(ship.getX() <= 15 && ship.getX() + ShipGrid.TEMPLATE_SIZE_X - 1 >= 0
                            && ship.getZ() <= 15 && ship.getZ() + ShipGrid.TEMPLATE_SIZE_Z - 1 >= 0,
                    "ship " + ship + " does not overlap chunk (0,0)");
        }
    }

    @Test
    @DisplayName("the two end-ship chest markers are the template offsets of ship.nbt")
    void chestOffsets() {
        assertEquals(List.of(new BlockPos(5, 4, 7), new BlockPos(7, 4, 7)), ShipGrid.chestOffsets());
        assertEquals("minecraft:end_city/ship", ShipGrid.TEMPLATE.toString());
    }

    @Test
    @DisplayName("1.16 structure index 16 now maps to the port's infinity:ship")
    void shipIndexMapsToThePortStructure() {
        assertEquals(16, RandomStructureSelection.SHIP_INDEX);
        assertEquals("ship", RandomStructureSelection.oldName(RandomStructureSelection.SHIP_INDEX));
        assertNull(RandomStructureSelection.modernId(RandomStructureSelection.SHIP_INDEX),
                "modernId stays 'what vanilla 26.3 ships'");
        assertEquals("infinity:ship",
                RandomStructureSelection.modernOrPortId(RandomStructureSelection.SHIP_INDEX));
        assertEquals("mineshaft", RandomStructureSelection.modernOrPortId(0));
        assertEquals("desert_pyramid", RandomStructureSelection.modernOrPortId(6));
        assertNull(RandomStructureSelection.modernOrPortId(99));
    }

    @Test
    @DisplayName("G03 registers as 'fleet' after the framework bootstrap")
    void registersAsFleet() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
        SpecialDimensions.bootstrap();

        SpecialDimension fleet = SpecialDimensions.forId(SpecialDimensionIds.G03);
        assertNotNull(fleet, "g03.G03Dimension must be found by the bootstrap");
        assertEquals("fleet", fleet.name());
        assertEquals(SpecialDimensionIds.G03, fleet.id());
        assertTrue(SpecialDimensionIds.isSpecial(SpecialDimensionIds.G03));
        assertNotNull(G03Dimension.instance().spawn(), "the fleet spawns on the origin ship deck");
        assertFalse(G03Dimension.instance().usesGeneratedBiomes());
    }

    @Test
    @DisplayName("every anchor is on the 32-block lattice x = 32a + 9, z = 32b + 9")
    void anchorsAreOnTheLattice() {
        for (int i = -3; i <= 3; i++) {
            for (int j = -3; j <= 3; j++) {
                for (BlockPos ship : ShipGrid.shipsIn(2 * i, 2 * j)) {
                    assertEquals(0, Math.floorMod(ship.getX() - 9, 32));
                    assertEquals(0, Math.floorMod(ship.getZ() - 9, 32));
                }
            }
        }
    }

    private static List<BlockPos> bruteForce(int chunkX, int chunkZ, int sizeX, int sizeZ) {
        List<BlockPos> ships = new ArrayList<>();
        int minX = chunkX * 16;
        int maxX = minX + 15;
        int minZ = chunkZ * 16;
        int maxZ = minZ + 15;
        for (int i = -8; i <= 8; i++) {
            for (int j = -8; j <= 8; j++) {
                for (BlockPos ship : ShipGrid.shipsIn(i, j)) {
                    boolean overlaps = ship.getX() <= maxX && ship.getX() + sizeX - 1 >= minX
                            && ship.getZ() <= maxZ && ship.getZ() + sizeZ - 1 >= minZ;
                    if (overlaps) {
                        ships.add(ship);
                    }
                }
            }
        }
        return ships;
    }
}
