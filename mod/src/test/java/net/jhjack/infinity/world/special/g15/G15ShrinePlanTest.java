package net.jhjack.infinity.world.special.g15;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for G15 ({@code missing}): the shrine placement coordinates of the original
 * {@code G15.Generator}, the arrival point, and the block-entity/entity positions inside
 * {@code desire.nbt}. No Minecraft bootstrap: {@link BlockPos} is a plain value type.
 */
class G15ShrinePlanTest {

    @Test
    @DisplayName("the shrine is placed by chunk (-1, -1) only")
    void shrineChunk() {
        assertTrue(G15ShrinePlan.isShrineChunk(-1, -1));
        for (int x = -2; x <= 0; x++) {
            for (int z = -2; z <= 0; z++) {
                if (x == -1 && z == -1) {
                    continue;
                }
                assertFalse(G15ShrinePlan.isShrineChunk(x, z),
                        "chunk (" + x + "," + z + ") must not place the shrine");
            }
        }
    }

    @Test
    @DisplayName("the original origin (-6, 64, -26) and size 13x7x28 are kept")
    void shrineOriginAndSize() {
        BlockPos origin = G15ShrinePlan.shrineOrigin();
        assertEquals(-6, origin.getX());
        assertEquals(64, origin.getY());
        assertEquals(-26, origin.getZ());
        assertEquals(13, G15ShrinePlan.SIZE_X);
        assertEquals(7, G15ShrinePlan.SIZE_Y);
        assertEquals(28, G15ShrinePlan.SIZE_Z);

        assertTrue(G15ShrinePlan.coversX(-6));
        assertTrue(G15ShrinePlan.coversX(6));
        assertFalse(G15ShrinePlan.coversX(7));
        assertFalse(G15ShrinePlan.coversX(-7));
        assertTrue(G15ShrinePlan.coversZ(-26));
        assertTrue(G15ShrinePlan.coversZ(1));
        assertFalse(G15ShrinePlan.coversZ(2));
        assertFalse(G15ShrinePlan.coversZ(-27));
    }

    @Test
    @DisplayName("the arrival point (0, 65, 0) stands on the shrine's quartz platform")
    void spawnIsOnThePlatform() {
        BlockPos spawn = G15ShrinePlan.spawn();
        assertEquals(0, spawn.getX());
        assertEquals(65, spawn.getY());
        assertEquals(0, spawn.getZ());
        // The original template's local (6,0,26) is smooth_quartz, i.e. world (0,64,0).
        assertTrue(G15ShrinePlan.coversX(spawn.getX()));
        assertTrue(G15ShrinePlan.coversZ(spawn.getZ()));
        assertTrue(G15ShrinePlan.spawnIsOnPlatform());
        assertEquals(64, spawn.getY() - 1, "the feet block is the platform layer");
    }

    @Test
    @DisplayName("shrineOrigin()/spawn() return fresh positions")
    void positionsAreFresh() {
        assertNotSame(G15ShrinePlan.shrineOrigin(), G15ShrinePlan.shrineOrigin());
        assertNotSame(G15ShrinePlan.spawn(), G15ShrinePlan.spawn());
    }

    @Test
    @DisplayName("template positions become the documented world positions")
    void worldPositions() {
        // beacons: local (6,4,3), (4,4,5), (8,4,5)
        BlockPos[] beacons = G15ShrinePlan.beacons();
        assertEquals(3, beacons.length);
        assertEquals(new BlockPos(0, 68, -23), beacons[0]);
        assertEquals(new BlockPos(-2, 68, -21), beacons[1]);
        assertEquals(new BlockPos(2, 68, -21), beacons[2]);

        // chest with the two footprints: local (6,4,5)
        assertEquals(new BlockPos(0, 68, -21), G15ShrinePlan.chest());
        // "This is not a sign": local (6,0,10)
        assertEquals(new BlockPos(0, 64, -16), G15ShrinePlan.sign());
        // the two NoAI iron golems: local (2,1,18) and (10,1,18)
        BlockPos[] golems = G15ShrinePlan.ironGolems();
        assertEquals(2, golems.length);
        assertEquals(new BlockPos(-4, 65, -8), golems[0]);
        assertEquals(new BlockPos(4, 65, -8), golems[1]);
    }

    @Test
    @DisplayName("the dimension exposes the original's constants")
    void dimensionConstants() {
        assertNotNull(G15Dimension.instance());
        assertEquals(SpecialDimensionIds.G15, G15Dimension.instance().id());
        assertEquals("missing", G15Dimension.instance().name());
        assertEquals(0, G15Dimension.MIN_Y);
        assertEquals(256, G15Dimension.HEIGHT);
        assertEquals(256, G15Dimension.LOGICAL_HEIGHT);
        assertEquals(1.0F, G15Dimension.AMBIENT_LIGHT);
        assertFalse(G15Dimension.instance().usesGeneratedBiomes(),
                "missing uses a fixed the_void biome, not the generated biome stream");
        assertTrue(G15Dimension.instance().platformAtSpawn());
        assertEquals(G15ShrinePlan.SPAWN_HEIGHT, 30);
    }
}
