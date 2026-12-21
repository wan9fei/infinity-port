package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.structure.LandmarkPlacement;
import net.jhjack.infinity.worldgen.structure.UndergroundLandmark;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalPiece;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(RuinedPortalPiece.class)
abstract class LandmarkPortalMixin implements LandmarkPlacement.PortalApron {
    @Shadow @Final private RuinedPortalPiece.Properties properties;
    @Shadow private void placeNetherrackOrMagma(RandomSource random, LevelAccessor level, BlockPos pos) {
        throw new AssertionError();
    }
    @Shadow private void maybeAddLeavesAbove(RandomSource random, LevelAccessor level, BlockPos pos) {
        throw new AssertionError();
    }
    @Shadow private void maybeAddVines(RandomSource random, LevelAccessor level, BlockPos pos) {
        throw new AssertionError();
    }

    // Vanilla processes the whole portal from its centre chunk, enlarges the writable clip,
    // then reads the surface height for every off-centre drip. Use the assigned plane instead.
    @Override
    public void infinity$portalApron(WorldGenLevel level, RandomSource random, BoundingBox box, BoundingBox clip) {
        var center = box.getCenter();
        int floor = UndergroundLandmark.FLOOR.get() - 1;
        int low = Math.max(clip.minY(), floor - (LandmarkPlacement.floating() ? 2 : 8));
        var p = new BlockPos.MutableBlockPos();
        for (int z = Math.max(clip.minZ(), center.getZ() - 13); z <= Math.min(clip.maxZ(), center.getZ() + 13); z++) {
            for (int x = Math.max(clip.minX(), center.getX() - 13); x <= Math.min(clip.maxX(), center.getX() + 13); x++) {
                int d = Math.abs(x - center.getX()) + Math.abs(z - center.getZ());
                if (d > 13 || (d > 6 && random.nextInt(10) < d - 6)) continue;
                for (int y = floor; y >= low && y <= clip.maxY(); y--) {
                    var old = level.getBlockState(p.set(x, y, z));
                    if (old.isAir() || old.hasBlockEntity() || old.getDestroySpeed(level, p) < 0) break;
                    placeNetherrackOrMagma(random, level, p);
                    if (y == floor && y < clip.maxY() && properties.overgrown()) maybeAddLeavesAbove(random, level, p);
                    if (!random.nextBoolean()) break;
                }
            }
        }
        if (!properties.overgrown() && !properties.vines()) return;
        for (int z = Math.max(clip.minZ(), box.minZ()); z <= Math.min(clip.maxZ(), box.maxZ()); z++) {
            for (int x = Math.max(clip.minX(), box.minX()); x <= Math.min(clip.maxX(), box.maxX()); x++) {
                // Vine placement checks a random horizontal neighbour. Leave the edge untouched.
                boolean vines = properties.vines() && x > clip.minX() && x < clip.maxX()
                        && z > clip.minZ() && z < clip.maxZ();
                for (int y = Math.max(clip.minY(), box.minY()); y <= Math.min(clip.maxY(), box.maxY()); y++) {
                    p.set(x, y, z);
                    if (vines) maybeAddVines(random, level, p);
                    if (properties.overgrown() && y < clip.maxY()) maybeAddLeavesAbove(random, level, p);
                }
            }
        }
    }
}
