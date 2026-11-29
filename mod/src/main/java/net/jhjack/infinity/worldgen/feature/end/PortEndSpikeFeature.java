package net.jhjack.infinity.worldgen.feature.end;

import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * 20w14's {@code end_spike} behaviour: the feature ignores where it is placed and draws the
 * world-seeded ring of ten obsidian pillars at the origin ({@code SpikeFeature#getSpikesForLevel}).
 *
 * <p>26.3's {@link EndSpikeFeature} stores a fixed spike list, and whether an empty list still
 * triggers the ring is not part of its API. Resolving the list at placement time (which the
 * original does too — {@code SpikeFeature.java:53-56}) makes the port independent of that detail and
 * also gives the correct per-world ring, including its seed-dependent radius/height.
 *
 * <p>Consequence, faithful to the original: the first feature that runs draws the whole ring, and
 * any later {@code end_spike} draw in the same world finds the pillars already there.
 */
public record PortEndSpikeFeature() implements Feature {

    public static final MapCodec<PortEndSpikeFeature> CODEC = MapCodec.unit(new PortEndSpikeFeature());

    @Override
    public MapCodec<PortEndSpikeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
        return new EndSpikeFeature(EndSpikeFeature.getSpikesForLevel(level), false, Optional.empty())
                .place(level, generator, random, pos);
    }
}
