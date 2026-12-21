package net.jhjack.infinity.worldgen.random.palette;

import net.jhjack.infinity.worldgen.feature.ChunkAnchoredFeature;
import net.jhjack.infinity.worldgen.feature.OncePerChunkFeature;
import net.jhjack.infinity.worldgen.feature.OncePerChunkFeature.Kind;
import net.jhjack.infinity.worldgen.feature.end.PortEndSpikeFeature;
import net.jhjack.infinity.worldgen.feature.end.RandomEndIslandFeature;
import net.jhjack.infinity.worldgen.random.DrawContext;
import net.jhjack.infinity.worldgen.random.PaletteGroup;
import net.minecraft.world.level.levelgen.feature.BonusChestFeature;
import net.minecraft.world.level.levelgen.feature.EndGatewayFeature;
import net.minecraft.world.level.levelgen.feature.FillLayerFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Indices 48–50 and 63–65: the end set and the "flat platform" set.
 *
 * <p>Two of these need a port-specific feature because 26.3's class is not configurable enough:
 * {@link RandomEndIslandFeature} (26.3 hard-codes end stone) and {@link PortEndSpikeFeature}
 * (26.3 stores a spike list, the original resolves the world's ring at placement time).
 *
 * <p>{@code fill_layer} is used unchanged: 26.3's {@code FillLayerFeature#height} is
 * {@code level.getMinY() + height}, and 20w14's was {@code height} in a world whose minimum is 0,
 * so both put the 16×16 plate in the bottom five layers of the world — which is exactly the
 * "flat platform floating in the void" seen in floating dimensions.
 */
public final class EndGroup implements PaletteGroup {

    @Override
    public PlacedFeature create(int index, DrawContext ctx) {
        return switch (index) {
            // 48 end_spike: the world-seeded ring of ten pillars.
            case 48 -> ctx.of(new PortEndSpikeFeature());

            // 49 end_island: a small island of one random state.
            case 49 -> ctx.of(new RandomEndIslandFeature(ctx.bulkState()));

            // 50 end_gateway: a gateway whose exit is searched later (the original's fixed false).
            case 50 -> ctx.of(new OncePerChunkFeature(Kind.GATEWAY, EndGatewayFeature.delayedExitSearch()));

            // 63 fill_layer: a 16x16 plate at the bottom of the world (height 0..4).
            // Anchored to the generating chunk for the same reason as freeze_top_layer: the plate
            // scans 16x16 from its position and the decorator may have moved it a chunk away.
            case 63 -> ctx.of(new ChunkAnchoredFeature(
                    new FillLayerFeature(ctx.random().nextInt(5), ctx.bulkState())));

            // 64 bonus_chest: the spawn chest with its four torches.
            case 64 -> ctx.of(new OncePerChunkFeature(Kind.BONUS_CHEST, new BonusChestFeature()));

            // 65 basalt_pillar: 20w14 grows a short column out of the surface. The observed columns
            // are not basalt: they can be glass panes, vines or any random state, and are only about
            // two blocks tall while being dense. The material is therefore the draw's safeState and
            // the height is 2..4 (not the old 2..10), built through the shared RandomColumns helper
            // so index 65 gets the same no-kelp/no-fluid guarantees as the other column entries.
            case 65 -> ctx.of(RandomColumns.column(ctx, 2, 4));

            default -> null;
        };
    }
}
