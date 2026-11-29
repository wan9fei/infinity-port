package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A feature that must operate on the <b>chunk being generated</b>, not on the position it was
 * decorated to.
 *
 * <h2>Why this is needed</h2>
 * 20w14 decorates every feature with one of 38 random decorators, many of which move the feature's
 * position inside the chunk ({@code COUNT_HEIGHTMAP}, {@code CHANCE_HEIGHTMAP}, …). 26.3's feature
 * placement, on the other hand, hands a feature a {@code WorldGenRegion} that contains the generating
 * chunk plus <b>one</b> ring of neighbours, and reading a chunk outside that ring throws
 * {@code IllegalStateException: Requested chunk unavailable during world generation}.
 *
 * <p>Vanilla avoids this because the features that touch a whole 16×16 area are only ever placed at
 * the chunk origin (their placed-feature JSON has no {@code in_square} modifier), so their 16×16 scan
 * stays in the generating chunk. A 20w14 biome has no such guarantee: the position can land at the
 * far edge of the neighbour chunk, and then a 16×16 scan reaches two chunks away and crashes.
 *
 * <p>Anchoring the position to the centre chunk of the region restores the vanilla precondition
 * without changing what the feature does: {@code freeze_top_layer} and {@code fill_layer} are
 * defined over the chunk, not over the point they were decorated to.
 *
 * <p>Used for the two 16×16 features of the palette ({@code freeze_top_layer}, {@code fill_layer}).
 */
public record ChunkAnchoredFeature(Feature delegate) implements Feature {

    public static final MapCodec<ChunkAnchoredFeature> CODEC = MapCodec.unit(() -> null);

    @Override
    public MapCodec<ChunkAnchoredFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
        BlockPos anchor = pos;
        if (level instanceof WorldGenRegion region) {
            anchor = new BlockPos(region.getCenter().getMinBlockX(), pos.getY(),
                    region.getCenter().getMinBlockZ());
        }
        return delegate.place(level, generator, random, anchor);
    }
}
