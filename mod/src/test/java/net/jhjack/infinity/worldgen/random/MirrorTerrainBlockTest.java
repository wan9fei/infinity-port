package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Block-level half of the M42-G inverted sample: the swap direction, the fluid-to-air rule and the
 * column mirror used by {@code getBaseColumn}.
 *
 * <p>Needs the vanilla block registry ({@code Blocks}) and therefore bootstraps Minecraft once, like
 * the other registry-touching tests in this project. No server, no chunk, no worldgen state: the swap
 * is exercised through the public {@link MirrorTerrain.BlockView} seam with an in-memory block grid.
 */
class MirrorTerrainBlockTest {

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
    @DisplayName("swapping puts the source bottom at the top, never the source top at the top")
    void swapDirectionIsTheInverse() {
        // 16 x 16 x 16 box at minY=0: source is stone for y=0..7 and air for y=8..15.
        MemoryView view = new MemoryView(16);
        for (int y = 0; y < 8; y++) {
            view.fill(y, Blocks.STONE.defaultBlockState());
        }
        MirrorTerrain.mirrorBlocks(view, 0, 0, 0, 16);
        for (int y = 0; y < 8; y++) {
            assertTrue(view.get(3, y, 3).isAir(), "mirrored air expected at y=" + y);
        }
        for (int y = 8; y < 16; y++) {
            assertEquals(Blocks.STONE.defaultBlockState(), view.get(3, y, 3),
                    "mirrored stone expected at y=" + y);
        }
    }

    @Test
    @DisplayName("fluids become air on both sides of the mirror")
    void fluidsBecomeAir() {
        MemoryView view = new MemoryView(16);
        view.set(0, 15, 0, Blocks.WATER.defaultBlockState());
        view.set(15, 0, 15, Blocks.LAVA.defaultBlockState());
        view.set(7, 8, 7, Blocks.GRASS_BLOCK.defaultBlockState());
        MirrorTerrain.mirrorBlocks(view, 0, 0, 0, 16);
        assertTrue(view.get(0, 0, 0).isAir(), "water must not survive the mirror");
        assertTrue(view.get(15, 15, 15).isAir(), "lava must not survive the mirror");
        // The grass block at source y=8 pairs with y=7 (mirrorY(8,0,16)=7): it moves to y=7 and leaves
        // air behind at y=8. A mirrored grass block means the grass face points down into the open space.
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), view.get(7, 7, 7),
                "grass flips to the other side of its column centre");
        assertTrue(view.get(7, 8, 7).isAir(),
                "the vacated source position must be air after the swap");
        // The states themselves are unchanged by mirroredState for non-fluids.
        assertEquals(Blocks.STONE.defaultBlockState(),
                MirrorTerrain.mirroredState(Blocks.STONE.defaultBlockState()));
        assertEquals(Blocks.BEDROCK.defaultBlockState(),
                MirrorTerrain.mirroredState(Blocks.BEDROCK.defaultBlockState()));
        assertTrue(MirrorTerrain.mirroredState(Blocks.WATER.defaultBlockState()).isAir());
        assertTrue(MirrorTerrain.mirroredState(Blocks.LAVA.defaultBlockState()).isAir());
    }

    @Test
    @DisplayName("the column mirror keeps minY/height and adds the arrival floor")
    void baseColumnMirror() {
        int minY = 0;
        int height = 16;
        BlockState[] source = new BlockState[height];
        for (int y = 0; y < height; y++) {
            source[y] = y < 8 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        NoiseColumn original = new NoiseColumn(minY, source);
        NoiseColumn mirrored = MirrorTerrain.mirrorColumn(original, minY, height);
        assertTrue(mirrored.getBlock(-2).isAir(), "no block below the column minY");
        // The source's stone band (0..7) flips to 8..15; the source's air band is now 0..7 and the
        // bottom two layers are overwritten by the added bedrock floor.
        assertEquals(Blocks.BEDROCK.defaultBlockState(), mirrored.getBlock(0));
        assertEquals(Blocks.BEDROCK.defaultBlockState(), mirrored.getBlock(1));
        assertTrue(mirrored.getBlock(2).isAir());
        assertTrue(mirrored.getBlock(7).isAir());
        assertEquals(Blocks.STONE.defaultBlockState(), mirrored.getBlock(8));
        assertEquals(Blocks.STONE.defaultBlockState(), mirrored.getBlock(15));
    }

    /** In-memory {@link MirrorTerrain.BlockView}: a {@code 16 x height x 16} grid of block states. */
    private static final class MemoryView implements MirrorTerrain.BlockView {
        private final int height;
        private final BlockState[] values;
        private final BlockState air = Blocks.AIR.defaultBlockState();

        MemoryView(int height) {
            this.height = height;
            this.values = new BlockState[16 * height * 16];
            java.util.Arrays.fill(this.values, this.air);
        }

        void fill(int y, BlockState state) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    set(x, y, z, state);
                }
            }
        }

        @Override
        public BlockState get(int x, int y, int z) {
            return this.values[index(x, y, z)];
        }

        @Override
        public void set(int x, int y, int z, BlockState state) {
            this.values[index(x, y, z)] = state;
        }

        private int index(int x, int y, int z) {
            return y + (x + z * 16) * this.height;
        }
    }
}
