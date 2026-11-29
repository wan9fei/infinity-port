package net.jhjack.infinity.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

/**
 * Places a position a random <b>depth below the column's own surface</b> (M37).
 *
 * <h2>Why this modifier exists</h2>
 * 26.3's {@link net.minecraft.world.level.levelgen.placement.HeightRangePlacement} can only express an
 * absolute band through {@link net.minecraft.world.level.levelgen.VerticalAnchor}
 * ({@code above_bottom} / {@code below_top} / {@code absolute}). That is fine for vanilla ores because
 * vanilla only ever runs in the overworld, where the surface is roughly in the same place for every
 * column. A random dimension has no such guarantee:
 *
 * <ul>
 *   <li>its surface can be at y=-40 (a deep caves dimension) or y=250 (a floating dimension);</li>
 *   <li>the first live check on 2026-11-23 used an absolute band peaking near the middle of the build
 *       box and generated <b>no ore at all</b> in a surface dimension whose ground was at y≈46: every
 *       sampled origin landed in the <b>air above the terrain</b> and was rejected before a block was
 *       read.</li>
 * </ul>
 *
 * <p>So the depth has to be relative: read the column's first-free y from a heightmap and go
 * {@code minDepth..maxDepth} blocks down. That is exactly what this modifier does, and it is correct
 * for every preset without knowing which preset it is.
 *
 * <h2>Codec</h2>
 * The modifier is attached through a direct {@code PlacedFeature} at runtime and is never serialised,
 * so a codec is not needed for gameplay. One is provided anyway (as with {@code ShapeFeature} and
 * {@code PortFossilFeature}) so a level or structure dump stays honest about what produced a block, and
 * {@code InfinityMod} registers it under {@code infinity:surface_relative_y}.
 */
public final class SurfaceRelativeY implements PlacementModifier {

    /** Serialisation codec; the runtime path builds the modifier directly and never uses it. */
    public static final MapCodec<SurfaceRelativeY> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Heightmap.Types.CODEC.fieldOf("heightmap").forGetter(SurfaceRelativeY::heightmap),
                    Codec.intRange(0, 512).fieldOf("min_depth").forGetter(SurfaceRelativeY::minDepth),
                    Codec.intRange(0, 512).fieldOf("max_depth").forGetter(SurfaceRelativeY::maxDepth)
            ).apply(instance, SurfaceRelativeY::new));

    private final Heightmap.Types heightmap;
    private final int minDepth;
    private final int maxDepth;

    public SurfaceRelativeY(Heightmap.Types heightmap, int minDepth, int maxDepth) {
        if (heightmap == null) {
            throw new IllegalArgumentException("heightmap must not be null");
        }
        if (minDepth < 0 || maxDepth < minDepth) {
            throw new IllegalArgumentException("invalid depth range " + minDepth + ".." + maxDepth);
        }
        this.heightmap = heightmap;
        this.minDepth = minDepth;
        this.maxDepth = maxDepth;
    }

    public Heightmap.Types heightmap() {
        return this.heightmap;
    }

    public int minDepth() {
        return this.minDepth;
    }

    public int maxDepth() {
        return this.maxDepth;
    }

    /**
     * Samples a depth in {@code [minDepth, maxDepth]} and moves the position down by it.
     *
     * <p>A column whose origin would fall outside the build box (a pure void dimension: the heightmap
     * sits at the world bottom, so the depth goes below it) emits <b>nothing</b>. Dropping the position
     * here is cheaper than letting the feature run and reject it, and it keeps the pass a no-op in a
     * dimension with no terrain to mine.
     */
    @Override
    public void modify(PlacementContext context, RandomSource random, BlockPos pos,
                       Consumer<BlockPos> output) {
        int depth = this.minDepth + random.nextInt(this.maxDepth - this.minDepth + 1);
        int columnHeight = context.getHeight(this.heightmap, pos.getX(), pos.getZ());
        int y = originY(columnHeight, depth);
        if (y < context.getMinY()) {
            // A void column: the heightmap is at the world bottom, so the depth would go below it.
            // There is nothing to mine, so the position is dropped instead of being handed to the
            // feature (which would reject it on its own isOutsideBuildHeight check).
            return;
        }
        output.accept(new BlockPos(pos.getX(), y, pos.getZ()));
    }

    @Override
    public MapCodec<? extends PlacementModifier> codec() {
        return CODEC;
    }

    /**
     * The pure depth → origin-y rule, so a unit test can pin it without a placement context.
     *
     * @param columnHeight the column's first-free y
     * @param depth        the sampled depth
     * @return the origin y
     */
    public static int originY(int columnHeight, int depth) {
        return columnHeight - depth;
    }
}
