package net.jhjack.infinity.worldgen.random.palette;

import java.util.List;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.minecraft.core.Direction;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.BlockColumnFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;

/**
 * Shared construction of the palette's random-block columns (indices 52, 61, 62 and 65).
 *
 * <p>20w14's column features are not "a fixed block in a vertical line": the user saw glass panes,
 * weeping vines, kelp and arbitrary blocks, two blocks tall, and dense. The port therefore builds
 * every column from the draw's random {@link DrawContext#safeState()} instead of hard-coding
 * {@code BASALT} / {@code WEEPING_VINES_PLANT} / {@code TWISTING_VINES_PLANT} / {@code KELP_PLANT},
 * and keeps the height short (2–4) so it looks like the observed stub rather than a basalt spire.
 *
 * <h2>Why not the other 26.3 helpers</h2>
 * {@link BlockColumnFeature#simple} is close, but it fixes {@link Direction#UP} and
 * {@link BlockPredicate#ONLY_IN_AIR_PREDICATE}. That air-only predicate truncates a column at the
 * first tall grass/snow layer even though the position is perfectly writable, so the palette builds
 * the record directly and uses {@link BlockPredicate#replaceable()}. The predicate is checked for
 * the positions <em>after</em> the origin (the origin itself is always written), which is how the
 * vanilla record behaves — see the {@code javap -c} evidence in
 * {@code docs/research/31-columns.md}.
 *
 * <p><b>No fluids.</b> The safe pool contains {@code water} and {@code lava} (both report
 * {@code canBeReplaced() == true}), so a random material can be a fluid. A column of fluid source
 * blocks would flow once the chunk ticks; {@link #material(DrawContext)} maps every fluid (and every
 * kelp state) to stone.
 */
final class RandomColumns {

    /**
     * The tallest column any palette entry may build.
     *
     * <p>{@code BlockColumnFeature} is strictly vertical ({@code x}/{@code z} never move), so a
     * column can never leave the generating chunk horizontally; 4 blocks also bounds the vertical
     * overshoot if a decorator places the origin close to the build-height limit.
     */
    static final int MAX_HEIGHT = 4;

    private RandomColumns() {}

    /**
     * A one-layer column of one random material, at most {@link #MAX_HEIGHT} blocks tall.
     *
     * <p>The material is drawn while the feature is built and the height when {@code place} runs,
     * so each palette draw consumes exactly one {@link DrawContext#safeState()} — the same stream
     * shape as the old
     * {@code BlockColumnFeature.simple(…, new SimpleStateProvider(ctx.safeState()))}.
     *
     * @param minHeight shortest column, at least 1
     * @param maxHeight tallest column, at most {@link #MAX_HEIGHT}
     */
    static BlockColumnFeature column(DrawContext ctx, int minHeight, int maxHeight) {
        if (minHeight < 1 || maxHeight < minHeight || maxHeight > MAX_HEIGHT) {
            throw new IllegalArgumentException("column height must be 1.." + MAX_HEIGHT
                    + " with min <= max, got " + minHeight + ".." + maxHeight);
        }
        BlockState material = material(ctx);
        return new BlockColumnFeature(
                List.of(BlockColumnFeature.layer(
                        UniformInt.of(minHeight, maxHeight),
                        new SimpleStateProvider(material))),
                Direction.UP,
                BlockPredicate.replaceable(),
                false);
    }

    /**
     * The single material of a column: the draw's {@link DrawContext#safeState()}, with the states
     * that must never be repeated in a 2–4 block column replaced by stone.
     *
     * <ul>
     *   <li><b>kelp</b> — breaking one kelp plant updates the whole stem; a column of kelp is the
     *       lag source the user asked us to remove, so no column (not only index 52) may place
     *       {@code minecraft:kelp} or {@code minecraft:kelp_plant} even if the safe pool draws it.</li>
     *   <li><b>fluids</b> — a water/lava source column would flow; {@code safeState()} excludes air
     *       but not fluids (both are in the 436-entry safe pool).</li>
     *   <li><b>air</b> — {@code safeState()} normally already maps air to stone; this is a
     *       belt-and-braces check in case that contract changes.</li>
     * </ul>
     */
    static BlockState material(DrawContext ctx) {
        BlockState state = ctx.safeState();
        if (isUnsafeColumnMaterial(state)) {
            return Blocks.STONE.defaultBlockState();
        }
        return state;
    }

    /** True for the states {@link #material(DrawContext)} must replace with stone. */
    static boolean isUnsafeColumnMaterial(BlockState state) {
        return state.isAir() || !state.getFluidState().isEmpty() || isKelp(state);
    }

    /** Kelp is the one plant family the columns must never place (see {@link #material}). */
    private static boolean isKelp(BlockState state) {
        return state.getBlock() == Blocks.KELP || state.getBlock() == Blocks.KELP_PLANT;
    }
}
