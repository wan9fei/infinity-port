package net.jhjack.infinity.worldgen.feature.end;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.jhjack.infinity.worldgen.feature.DecorationTargetTest;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * 20w14's {@code end_island}: a small circular island made of <b>one random block state</b>.
 *
 * <p>26.3's {@code EndIslandFeature} hard-codes end stone, but the original draws its state through
 * {@code BlockStateProvider#random} ({@code BlockStateConfiguration#safeRandom}), which is why random
 * dimensions showed terracotta, planks or purple-glass islands. This feature is the original
 * algorithm ({@code EndIslandFeature.java:20-40}) with the state as a parameter:
 *
 * <pre>
 * f = nextInt(3) + 4
 * for (i = 0; f &gt; 0.5; i--)
 *     fill every (x, z) with x² + z² &lt;= (f + 1)² at y + i
 *     f -= nextInt(2) + 0.5
 * </pre>
 *
 * <p>Blocks are written unconditionally (no air check), exactly like the original, so an island can
 * cut through terrain.
 */
public record RandomEndIslandFeature(BlockState state) implements Feature {

    public static final MapCodec<RandomEndIslandFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BlockState.CODEC.fieldOf("state").forGetter(RandomEndIslandFeature::state)
            ).apply(instance, RandomEndIslandFeature::new));

    @Override
    public MapCodec<RandomEndIslandFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
        float radius = random.nextInt(3) + 4;
        for (int layer = 0; radius > 0.5F; layer--) {
            if (pos.getY() + layer < level.getMinY() || pos.getY() + layer > level.getMaxY()) {
                // Consume the same layer draw so later valid placements remain reproducible.
                radius -= random.nextInt(2) + 0.5F;
                continue;
            }
            int min = Mth.floor(-radius);
            int max = Mth.ceil(radius);
            for (int x = min; x <= max; x++) {
                for (int z = min; z <= max; z++) {
                    if (x * x + z * z <= (radius + 1.0F) * (radius + 1.0F)) {
                        var target = pos.offset(x, layer, z);
                        if (DecorationTargetTest.canReplace(level.getBlockState(target))) {
                            setBlock(level, target, state);
                        }
                    }
                }
            }
            radius -= random.nextInt(2) + 0.5F;
        }
        return true;
    }
}
