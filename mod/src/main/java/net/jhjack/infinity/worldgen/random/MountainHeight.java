package net.jhjack.infinity.worldgen.random;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/** One height value per horizontal position, shared by terrain fill and surface estimation. */
public record MountainHeight(long seed, int bottom, int height, int sea, boolean randomized) implements DensityFunction {
    public static final MapCodec<MountainHeight> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.LONG.fieldOf("seed").forGetter(MountainHeight::seed),
            Codec.intRange(-2032, 2031).fieldOf("bottom").forGetter(MountainHeight::bottom),
            Codec.intRange(16, 4064).fieldOf("height").forGetter(MountainHeight::height),
            Codec.INT.fieldOf("sea").forGetter(MountainHeight::sea),
            Codec.BOOL.optionalFieldOf("randomized_districts", false).forGetter(MountainHeight::randomized)
    ).apply(instance, MountainHeight::new));

    public static NoiseRouter router(RegistryAccess registries, NoiseRouter base, long seed, ResolvedPlan plan) {
        int bottom = plan.minY(), top = bottom + plan.height();
        DensityFunction height = DensityFunctions.cache(
                new MountainHeight(seed, bottom, plan.height(), plan.surfaceSeaLevel(), plan.randomizedDistricts()));
        DensityFunction y = DensityFunctions.yClampedGradient(bottom, top, bottom, top);
        DensityFunction depth = height.sub(y).add(.5F);
        DensityFunction rock = depth.mul(.055F).clamp(-1.0F, 1.0F);
        var noises = registries.lookupOrThrow(Registries.NOISE);
        DensityFunction cavern = DensityFunctions.interpolated(
                DensityFunctions.noise(noises.getOrThrow(Noises.CAVE_CHEESE), 1.0, 1.75), 4, 4);
        // Keep the top 14 blocks intact. Deeper galleries open without punching holes in the plains.
        DensityFunction shield = DensityFunctions.max(depth.negate().add(14), y.negate().add(bottom + 6));
        DensityFunction caves = DensityFunctions.max(cavern.add(.39F), shield.mul(.1F));
        return new NoiseRouter(base.temperature(), base.vegetation(), base.continents(), base.erosion(),
                base.depth(), base.ridges(), height, DensityFunctions.min(rock, caves));
    }

    @Override public DensitySampler compileSampler(CompileContext context) {
        MountainField field = new MountainField(seed, bottom, height, sea, randomized);
        return new DensitySampler() {
            @Override public float sampleValue(SamplerContext context, int x, int y, int z) {
                return (float) field.elevation(x, z);
            }
            @Override public void sampleVolume(SamplerContext context, DensityBuffer output, DensityVolume volume) {
                // Y is the contiguous axis of a 26.3 DensityVolume. No per-section recomputation.
                for (int z = 0; z < volume.sizeZ(); z++) for (int x = 0; x < volume.sizeX(); x++) {
                    float value = sampleValue(context, volume.blockX(x), 0, volume.blockZ(z));
                    output.setRange(volume.indexUnchecked(x, 0, z), volume.sizeY(), value);
                }
            }
        };
    }

    @Override public DensityFunction rewriteChildren(DfRewriteRule rule) { return this; }
    @Override public Interval range() { return Interval.of(bottom, bottom + height); }
    @Override public int domainAxes() { return AXIS_X | AXIS_Z; }
    @Override public MapCodec<MountainHeight> codec() { return CODEC; }
}
