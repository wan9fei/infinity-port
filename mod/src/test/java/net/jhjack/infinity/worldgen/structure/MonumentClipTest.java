package net.jhjack.infinity.worldgen.structure;

import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MonumentClipTest {
    @BeforeAll
    static void initialize() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // Use the actual game transform as the independent oracle.
    private static final class TestPiece extends StructurePiece {
        TestPiece(BoundingBox box, Direction facing) {
            super(StructurePieceType.OCEAN_MONUMENT_BUILDING, 0, box);
            setOrientation(facing);
        }
        boolean within(int x, int z, BoundingBox target) {
            return target.isInside(getWorldPos(x, 0, z));
        }
        protected void addAdditionalSaveData(StructurePieceSerializationContext ctx, CompoundTag tag) {}
        public void postProcess(WorldGenLevel world, StructureManager manager, ChunkGenerator generator,
                                RandomSource random, BoundingBox region, ChunkPos pos, BlockPos pivot) {}
    }

    @Test
    void inclusiveBoundsAreEquivalentEvenForWaterExtendingPastThePiece() {
        var random = new Random(12345);
        for (var facing : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            for (int k = 0; k < 128; k++) {
                int x = random.nextInt(-1000, 1000), z = random.nextInt(-1000, 1000);
                int wx = x + random.nextInt(3, 62), wz = z + random.nextInt(3, 62);
                var piece = new BoundingBox(x, -18, z, wx, 39, wz);
                var real = new TestPiece(piece, facing);
                int cx = (x + random.nextInt(-16, 80)) & ~15;
                int cz = (z + random.nextInt(-16, 80)) & ~15;
                var limit = new BoundingBox(cx, -64, cz, cx + 15, 959, cz + 15);
                var local = MonumentClip.local(piece, facing, limit);
                for (int i = -12; i <= 72; i++) for (int j = -12; j <= 72; j++) {
                    boolean accepted = i >= local.minX() && i <= local.maxX()
                            && j >= local.minZ() && j <= local.maxZ();
                    assertEquals(real.within(i, j, limit), accepted);
                }
            }
        }
    }
}
