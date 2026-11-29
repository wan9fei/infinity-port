package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Block-writer contract of the M42-G rail-corridor sample ({@link RailCorridorGenerator}).
 *
 * <p>Bootstraps Minecraft once for {@code Blocks}. No server and no chunk are constructed: the writer
 * is exercised through the public {@link MirrorTerrain.BlockView} seam with an in-memory grid.
 * Asserts the three things the task asks of the first version: a constant cross-section, a bounded
 * per-chunk write count and deterministic output (the same chunk twice writes the same blocks).
 */
class RailCorridorBlockTest {

    private static final int MIN_Y = RailCorridorGenerator.MIN_Y;

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    @DisplayName("an ordinary chunk writes the tunnel band under the per-chunk cap")
    void ordinaryChunkWriteBudget() {
        MemoryView view = new MemoryView();
        int chunkMinX = 32;
        // The cross-section spans z=-6..6, so two chunks along Z are needed to cover it.
        int writes = RailCorridorGenerator.fillChunk(view, chunkMinX, 0, MIN_Y, MIN_Y + 383);
        int writesNegativeZ = RailCorridorGenerator.fillChunk(view, chunkMinX, -16, MIN_Y,
                MIN_Y + 383);
        assertTrue(writes < RailCorridor.MAX_WRITES_PER_CHUNK,
                "ordinary chunk wrote " + writes + " blocks");
        assertTrue(writesNegativeZ < RailCorridor.MAX_WRITES_PER_CHUNK,
                "ordinary chunk wrote " + writesNegativeZ + " blocks");
        // World-bottom safety floor: one bedrock layer over the whole 16x16 chunk.
        for (int x = chunkMinX; x < chunkMinX + 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(Blocks.BEDROCK.defaultBlockState(), view.get(x, MIN_Y, z));
            }
        }
        // Exactly three rails per X in this break-free chunk.
        int rails = 0;
        for (int x = chunkMinX; x < chunkMinX + 16; x++) {
            for (int z = -RailCorridor.HALF_WIDTH; z <= RailCorridor.HALF_WIDTH; z++) {
                if (view.get(x, RailCorridor.RAIL_Y, z).is(Blocks.RAIL)) {
                    rails++;
                }
            }
        }
        assertEquals(3 * 16, rails, "three parallel rails per block of progress");
        assertEquals(Blocks.COBBLESTONE.defaultBlockState(),
                view.get(chunkMinX + 5, RailCorridor.FLOOR_Y, 1));
        assertEquals(Blocks.COBBLESTONE.defaultBlockState(),
                view.get(chunkMinX + 5, RailCorridor.CEILING_Y, 1));
        // Interior is left as air (not written).
        assertTrue(view.get(chunkMinX + 5, RailCorridor.RAIL_Y, 1).isAir());
        // Outside the band is untouched void.
        assertTrue(view.get(chunkMinX + 5, RailCorridor.FLOOR_Y, 20).isAir());
    }

    @Test
    @DisplayName("the station chunks write brick floor, higher ceiling and four lamps")
    void stationChunk() {
        MemoryView view = new MemoryView();
        // The station is 17 blocks long, so it straddles the x=0 chunk boundary; the room is also
        // 21 blocks wide, so four chunks (x and z on both sides) cover it.
        int writes = RailCorridorGenerator.fillChunk(view, 0, 0, MIN_Y, MIN_Y + 383);
        int writesPrevious = RailCorridorGenerator.fillChunk(view, -16, 0, MIN_Y, MIN_Y + 383);
        int writesNegativeZ = RailCorridorGenerator.fillChunk(view, 0, -16, MIN_Y, MIN_Y + 383);
        int writesBoth = RailCorridorGenerator.fillChunk(view, -16, -16, MIN_Y, MIN_Y + 383);
        assertTrue(writes < RailCorridor.MAX_WRITES_PER_CHUNK,
                "station chunk wrote " + writes + " blocks (cap "
                        + RailCorridor.MAX_WRITES_PER_CHUNK + ")");
        for (int chunkWrites : new int[]{writesPrevious, writesNegativeZ, writesBoth}) {
            assertTrue(chunkWrites < RailCorridor.MAX_WRITES_PER_CHUNK,
                    "station chunk wrote " + chunkWrites + " blocks (cap "
                            + RailCorridor.MAX_WRITES_PER_CHUNK + ")");
        }
        assertEquals(Blocks.STONE_BRICKS.defaultBlockState(),
                view.get(0, RailCorridor.FLOOR_Y, 0), "brick station floor");
        assertEquals(Blocks.STONE_BRICKS.defaultBlockState(),
                view.get(-8, RailCorridor.FLOOR_Y, 0), "brick station floor at the far end");
        assertEquals(Blocks.COBBLESTONE.defaultBlockState(),
                view.get(0, RailCorridor.STATION_CEILING_Y, 0), "station ceiling");
        assertEquals(Blocks.RAIL.defaultBlockState()
                        .setValue(RailBlock.SHAPE, RailShape.EAST_WEST),
                view.get(0, RailCorridor.RAIL_Y, 0), "rail through the station");
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                assertEquals(Blocks.GLOWSTONE.defaultBlockState(),
                        view.get(sx * 6, RailCorridor.STATION_CEILING_Y - 1, sz * 7),
                        "station corner lamp");
            }
        }
        // Beyond the station's 17 blocks the normal cross-section resumes within the same chunk.
        assertEquals(Blocks.COBBLESTONE.defaultBlockState(),
                view.get(9, RailCorridor.FLOOR_Y, 0), "normal floor after the station");
        assertTrue(view.get(9, RailCorridor.STATION_CEILING_Y, 0).isAir(),
                "the higher ceiling only exists inside the station");
    }

    @Test
    @DisplayName("the writer is deterministic: the same chunk twice gives identical blocks")
    void deterministicWrites() {
        MemoryView first = new MemoryView();
        MemoryView second = new MemoryView();
        int writesFirst = RailCorridorGenerator.fillChunk(first, 512, 0, MIN_Y, MIN_Y + 383);
        int writesSecond = RailCorridorGenerator.fillChunk(second, 512, 0, MIN_Y, MIN_Y + 383);
        assertEquals(writesFirst, writesSecond);
        for (int x = 512; x < 528; x++) {
            for (int y = RailCorridor.FLOOR_Y; y <= RailCorridor.STATION_CEILING_Y; y++) {
                for (int z = -RailCorridor.STATION_HALF_WIDTH; z <= RailCorridor.STATION_HALF_WIDTH;
                        z++) {
                    assertEquals(first.get(x, y, z), second.get(x, y, z),
                            "deterministic at " + x + "," + y + "," + z);
                }
            }
        }
    }

    @Test
    @DisplayName("rail block states: east-west shape, air parts are not materialised")
    void railBlockStateAndPartMapping() {
        BlockState rail = RailCorridorGenerator.stateFor(RailCorridor.Part.RAIL);
        assertTrue(rail.is(Blocks.RAIL));
        assertEquals(RailShape.EAST_WEST, rail.getValue(RailBlock.SHAPE),
                "the corridor runs along +X");
        assertNull(RailCorridorGenerator.stateFor(RailCorridor.Part.NONE));
        assertNull(RailCorridorGenerator.stateFor(RailCorridor.Part.AIR));
        assertEquals(Blocks.SEA_LANTERN.defaultBlockState(),
                RailCorridorGenerator.stateFor(RailCorridor.Part.SEA_LANTERN));
        assertEquals(Blocks.GLOWSTONE.defaultBlockState(),
                RailCorridorGenerator.stateFor(RailCorridor.Part.GLOWSTONE));
    }

    /** In-memory block view; anything never written is air, which is exactly the chunk default. */
    private static final class MemoryView implements MirrorTerrain.BlockView {
        private final Map<Long, BlockState> blocks = new HashMap<>();
        private final BlockState air = Blocks.AIR.defaultBlockState();

        @Override
        public BlockState get(int x, int y, int z) {
            return this.blocks.getOrDefault(key(x, y, z), this.air);
        }

        @Override
        public void set(int x, int y, int z, BlockState state) {
            this.blocks.put(key(x, y, z), state);
        }

        private static long key(int x, int y, int z) {
            return ((long) x & 0x3FFFFFFL) << 38
                    | ((long) z & 0x3FFFFFFL) << 12
                    | ((long) y & 0xFFFL);
        }
    }
}
