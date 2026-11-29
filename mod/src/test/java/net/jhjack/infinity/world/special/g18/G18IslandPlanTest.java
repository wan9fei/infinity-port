package net.jhjack.infinity.world.special.g18;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for G18 ({@code content}): the "one island every 32 chunks" rule, the island
 * origin, the fixed tree-top spawn and the chest position of {@code content.nbt}.
 */
class G18IslandPlanTest {

    @Test
    @DisplayName("only multiples of 32 (in both axes) place an island")
    void islandChunks() {
        assertTrue(G18IslandPlan.isIslandChunk(0, 0));
        assertTrue(G18IslandPlan.isIslandChunk(32, 32));
        assertTrue(G18IslandPlan.isIslandChunk(-32, 64));
        assertFalse(G18IslandPlan.isIslandChunk(1, 0));
        assertFalse(G18IslandPlan.isIslandChunk(0, 1));
        assertFalse(G18IslandPlan.isIslandChunk(31, 32));
        assertFalse(G18IslandPlan.isIslandChunk(-31, -32));
    }

    @Test
    @DisplayName("the island of chunk (0,0) is at (8, 64, 8)")
    void origin() {
        assertEquals(new BlockPos(8, 64, 8), G18IslandPlan.origin(0, 0));
        assertEquals(new BlockPos(8, 64, 8), G18IslandPlan.spawnIslandOrigin());
        assertEquals(new BlockPos(520, 64, 1032), G18IslandPlan.origin(32, 64));
        assertEquals(new BlockPos(-504, 64, -504), G18IslandPlan.origin(-32, -32));
        assertEquals(512, G18IslandPlan.spacingBlocks());
        assertEquals(6, G18IslandPlan.SIZE_X);
        assertEquals(12, G18IslandPlan.SIZE_Y);
        assertEquals(7, G18IslandPlan.SIZE_Z);
    }

    @Test
    @DisplayName("the spawn (9, 75, 11) sits over the island of chunk (0,0)")
    void spawn() {
        BlockPos spawn = G18IslandPlan.spawn();
        assertEquals(9, spawn.getX());
        assertEquals(75, spawn.getY());
        assertEquals(11, spawn.getZ());
        assertTrue(G18IslandPlan.spawnIsOverIsland());
        assertEquals(74, spawn.getY() - 1, "the tree canopy top is at world y=74/75");
    }

    @Test
    @DisplayName("the chest of the spawn island is at (10, 69, 14)")
    void chest() {
        // content.nbt's chest block entity is at template (2, 5, 6).
        assertEquals(new BlockPos(10, 69, 14), G18IslandPlan.chest());
        assertEquals(new BlockPos(10, 69, 14), G18IslandPlan.world(2, 5, 6));
        assertEquals(new BlockPos(10, 69, 14),
                G18IslandPlan.world(G18IslandPlan.CHEST_X, G18IslandPlan.CHEST_Y,
                        G18IslandPlan.CHEST_Z));
    }

    @Test
    @DisplayName("spawn() and origin() return fresh positions")
    void positionsAreFresh() {
        assertNotSame(G18IslandPlan.spawn(), G18IslandPlan.spawn());
        assertNotSame(G18IslandPlan.origin(0, 0), G18IslandPlan.spawnIslandOrigin());
    }

    @Test
    @DisplayName("the dimension exposes the original's constants")
    void dimensionConstants() {
        assertEquals(SpecialDimensionIds.G18, G18Dimension.instance().id());
        assertEquals("content", G18Dimension.instance().name());
        assertEquals(0, G18Dimension.MIN_Y);
        assertEquals(256, G18Dimension.HEIGHT);
        assertEquals(1.0F, G18Dimension.AMBIENT_LIGHT);
        assertFalse(G18Dimension.instance().usesGeneratedBiomes(),
                "content uses a fixed plains biome");
        assertTrue(G18Dimension.instance().platformAtSpawn(),
                "the oak-leaf platform keeps the fixed spawn safe");
        assertEquals(30, G18IslandPlan.SPAWN_HEIGHT);
    }
}
