package net.jhjack.infinity.world.special;

import net.jhjack.infinity.core.DimensionIds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * The single post-decoration hook of the G series.
 *
 * <p>20w14 implements the overworld-shaped easter eggs (G25 wall, G30 slime, G35 rooms, G37 pillars,
 * G38 decay, G39 zones, G40 holes) as {@code OverworldLevelSource} subclasses that call
 * {@code super.applyBiomeDecoration(region)} and then paint their gimmick <b>after</b> the vanilla
 * decoration. 26.3's {@code NoiseBasedChunkGenerator} is {@code final}, so the port cannot subclass
 * it; instead {@link net.jhjack.infinity.mixin.ChunkGeneratorDecorationMixin} injects at the tail of
 * {@code ChunkGenerator#applyBiomeDecoration} and forwards to {@link SpecialDimension#decorate}.
 *
 * <p>Every other dimension (vanilla and random) has no id, so this is a key parse plus a nullable
 * lookup per decorated chunk.
 */
public final class SpecialDecoration {

    private SpecialDecoration() {}

    /** Called at the tail of {@code ChunkGenerator#applyBiomeDecoration}. */
    public static void afterDecoration(WorldGenLevel level, ChunkAccess chunk) {
        ServerLevel serverLevel = level.getLevel();
        if (serverLevel == null) {
            return;
        }
        Integer id = DimensionIds.of(serverLevel.dimension());
        if (id == null) {
            return;
        }
        SpecialDimension dimension = SpecialDimensions.forId(id);
        if (dimension != null) {
            dimension.decorate(level, chunk);
        }
    }
}
