package net.jhjack.infinity.world.special.g25;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link G25WallPlan}: the wall plane, the iron door at {@code (0, surface, 0)} and the
 * red/blue half tints of the original {@code G25}.
 */
class G25WallPlanTest {

    @Test
    @DisplayName("the wall is the x = 0 plane and the door is at (0, surface, 0)")
    void wallGeometry() {
        assertEquals(0, G25WallPlan.WALL_X);
        assertEquals(0, G25WallPlan.DOOR_X);
        assertEquals(0, G25WallPlan.DOOR_Z);

        assertTrue(G25WallPlan.isWall(0));
        assertFalse(G25WallPlan.isWall(1));
        assertFalse(G25WallPlan.isWall(-1));

        assertTrue(G25WallPlan.isWallChunk(0));
        assertFalse(G25WallPlan.isWallChunk(1));
        assertFalse(G25WallPlan.isWallChunk(-1));
        assertTrue(G25WallPlan.isDoorChunk(0, 0));
        assertFalse(G25WallPlan.isDoorChunk(0, 1));
        assertFalse(G25WallPlan.isDoorChunk(1, 0));
    }

    @Test
    @DisplayName("the door halves sit on the first air block above the terrain surface")
    void doorHeight() {
        // G25WallPass.topSolidY is the topmost non-air block; +1 is the first air block.
        assertEquals(64, G25WallPlan.doorLowerY(63));
        assertEquals(65, G25WallPlan.doorUpperY(63));
        assertEquals(G25WallPlan.doorLowerY(63) + 1, G25WallPlan.doorUpperY(63));
        assertEquals(64, G25WallPlan.spawnY(63));
    }

    @Test
    @DisplayName("the wall spans the whole world height of the dimension")
    void wallExtent() {
        // 1.16: l = 0 .. 255. 26.3 overworld: -64 .. 319.
        assertEquals(-64, G25WallPlan.wallMinY(-64));
        assertEquals(319, G25WallPlan.wallMaxY(-64, 384));
        assertEquals(255, G25WallPlan.wallMaxY(0, 256));
        assertTrue(G25WallPlan.isWallBlock(0, -64, 5, -64, 384));
        assertTrue(G25WallPlan.isWallBlock(0, 319, 5, -64, 384));
        assertFalse(G25WallPlan.isWallBlock(0, 320, 5, -64, 384));
        assertFalse(G25WallPlan.isWallBlock(0, -65, 5, -64, 384));
        assertFalse(G25WallPlan.isWallBlock(1, 64, 5, -64, 384));
    }

    @Test
    @DisplayName("the colour halves are red for x > 0, blue for x < 0 and untinted on the wall")
    void halfTints() {
        assertEquals(0xFFFF0000, G25WallPlan.tintFor(1));
        assertEquals(0xFFFF0000, G25WallPlan.tintFor(4096));
        assertEquals(0xFF0000FF, G25WallPlan.tintFor(-1));
        assertEquals(0xFF0000FF, G25WallPlan.tintFor(-4096));
        assertEquals(0xFFFFFFFF, G25WallPlan.tintFor(0));

        assertTrue(G25WallPlan.isRedSide(1));
        assertTrue(G25WallPlan.isBlueSide(-1));
        assertFalse(G25WallPlan.isRedSide(0));
        assertFalse(G25WallPlan.isBlueSide(0));

        assertTrue(G25WallPlan.hasTint(1));
        assertTrue(G25WallPlan.hasTint(-1));
        assertFalse(G25WallPlan.hasTint(0), "the wall itself keeps the inherited tint");
        // Red and blue are the original Vector3f(1,0,0) / Vector3f(0,0,1) as packed ARGB.
        assertEquals(0xFF, (G25WallPlan.RED_TINT >>> 24) & 0xFF, "red is opaque");
        assertEquals(0xFF, (G25WallPlan.RED_TINT >>> 16) & 0xFF, "red channel");
        assertEquals(0x00, (G25WallPlan.RED_TINT >>> 8) & 0xFF, "green channel");
        assertEquals(0x00, G25WallPlan.RED_TINT & 0xFF, "blue channel");
        assertEquals(0xFF, (G25WallPlan.BLUE_TINT >>> 24) & 0xFF, "blue is opaque");
        assertEquals(0x00, (G25WallPlan.BLUE_TINT >>> 16) & 0xFF, "red channel");
        assertEquals(0x00, (G25WallPlan.BLUE_TINT >>> 8) & 0xFF, "green channel");
        assertEquals(0xFF, G25WallPlan.BLUE_TINT & 0xFF, "blue channel");
    }

    @Test
    @DisplayName("the arrival column is next to the door, on the red side")
    void spawnColumn() {
        assertEquals(2, G25WallPlan.SPAWN_X);
        assertEquals(0, G25WallPlan.SPAWN_Z);
        assertTrue(G25WallPlan.isRedSide(G25WallPlan.SPAWN_X));
        assertFalse(G25WallPlan.isWall(G25WallPlan.SPAWN_X));
        assertTrue(G25WallPlan.isDoorChunk(G25WallPlan.SPAWN_X >> 4, G25WallPlan.SPAWN_Z >> 4),
                "the arrival column is in the same chunk as the door");
    }

    @Test
    @DisplayName("every arrival candidate is on the red side, never on the wall")
    void spawnCandidatesStayOffTheWall() {
        List<BlockPos> candidates = G25WallPlan.spawnCandidates();
        assertFalse(candidates.isEmpty(), "there must be at least one arrival candidate");
        assertEquals(G25WallPlan.SPAWN_X, candidates.get(0).getX());
        assertEquals(G25WallPlan.SPAWN_Z, candidates.get(0).getZ());
        for (BlockPos pos : candidates) {
            assertTrue(pos.getX() > G25WallPlan.WALL_X,
                    "candidate " + pos + " is not east of the wall");
            assertFalse(G25WallPlan.isWall(pos.getX()), "candidate " + pos + " is on the wall");
            assertTrue(Math.abs(pos.getZ()) <= 8, "candidate " + pos + " is too far from the door");
        }
    }

    @Test
    @DisplayName("a dry column is more than one block above the sea level")
    void dryColumns() {
        // A flooded column's topmost non-air block is the sea itself: height = seaLevel + 1.
        assertFalse(G25WallPlan.isDryColumn(64, 63), "the water surface is not dry land");
        assertFalse(G25WallPlan.isDryColumn(63, 63));
        assertFalse(G25WallPlan.isDryColumn(-64, 63), "the world floor is not a spawn");
        // One block of ground above the water line already is.
        assertTrue(G25WallPlan.isDryColumn(65, 63), "a block at sea level + 1 is dry");
        assertTrue(G25WallPlan.isDryColumn(120, 63));
        assertEquals(319, G25WallPlan.spawnY(318));
        assertEquals(G25WallPlan.doorLowerY(70), G25WallPlan.spawnY(70),
                "arrival and door sit on the same surface rule");
    }

    @Test
    @DisplayName("G25 is a NormalDimension: real overworld generator, no _generated biomes, wall in decorate()")
    void dimensionUsesTheRealOverworld() {
        G25Dimension dimension = G25Dimension.instance();
        assertEquals("wall", dimension.name());
        assertFalse(dimension.usesGeneratedBiomes(),
                "the overworld generator brings its own multi-noise biomes");
        assertFalse(dimension.holes(), "the wall is not the G40 hole pass");
        // A fixed arrival next to the door: the wall top is not a spawn.
        BlockPos spawn = dimension.spawn();
        assertEquals(G25WallPlan.SPAWN_X, spawn.getX());
        assertEquals(G25WallPlan.SPAWN_Z, spawn.getZ());
        assertTrue(spawn.getY() > -64, "the arrival height falls back to a sane value");
        assertFalse(dimension.platformAtSpawn(), "the terrain is the floor, not a pad");
        assertOverridesDecorate(G25Dimension.class);
    }

    /** True when the class itself (not the {@code SpecialDimension} default) implements decorate(). */
    private static void assertOverridesDecorate(Class<?> dimensionClass) {
        for (java.lang.reflect.Method method : dimensionClass.getDeclaredMethods()) {
            if (method.getName().equals("decorate") && method.getParameterCount() == 2) {
                return;
            }
        }
        fail(dimensionClass.getName() + " does not override decorate(WorldGenLevel, ChunkAccess)");
    }
}
