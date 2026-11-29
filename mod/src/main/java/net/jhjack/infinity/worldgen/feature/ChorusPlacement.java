package net.jhjack.infinity.worldgen.feature;

import java.util.List;
import net.minecraft.core.Vec3i;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.BlockPredicateFilter;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

/**
 * The placement pipeline of the "chorus plants on end stone" pass (M37).
 *
 * <h2>What the pass is for</h2>
 * A random dimension can draw {@code end_stone} as its ground/filler block: the End preset family
 * uses end stone as its material and end stone is in the 1.16 {@code GROUND_BLOCKS} pool. But 26.3's
 * {@code minecraft:chorus_plant} placed feature only runs inside {@code minecraft:the_end}-typed
 * biomes, and a {@code _generated:<id>} biome is never End-typed, so an end-stone random dimension
 * never grows the shattered-End terrain the user expects from it.
 *
 * <p>This pass attaches the vanilla {@code ChorusPlantFeature} to every generated biome with the
 * <b>same</b> pipeline shape vanilla uses for {@code minecraft:chorus_plant} (0–4 attempts, in-square,
 * on the surface), so no custom feature is needed: the vanilla feature itself is the gate.
 * Verified with {@code javap -p -c}: its {@code place} first requires
 * {@code WorldGenLevel#isEmptyBlock(pos)} and then
 * {@code state.below().is(BlockTags.SUPPORTS_CHORUS_PLANT)}, and the 26.3 tag
 * {@code data/minecraft/tags/block/supports_chorus_plant.json} contains only
 * {@code minecraft:end_stone}. A {@link BlockPredicateFilter} that checks the same block below is
 * still added, because it rejects a position before the feature runs (cheaper, and it documents the
 * end-stone contract of the pass in the placement itself).
 *
 * <h2>Height rule</h2>
 * {@link HeightmapPlacement#onHeightmap} places the position at the column's first-free block
 * ({@code WORLD_SURFACE_WG}), so {@code pos.below()} is the column's top block — exactly where
 * {@code ChorusPlantFeature} expects the end stone. A column whose top is not end stone is rejected
 * by the filter, so this pass is a no-op in every non-end-stone dimension.
 *
 * <h2>Cost</h2>
 * At most 4 attempts per chunk, each one in-square position + one heightmap lookup + one block
 * predicate test; only a position above end stone reaches the feature. This is the same budget as
 * vanilla's own chorus pass.
 */
public final class ChorusPlacement {

    /** Vanilla's chorus placed feature draws {@code uniform(0, 4)} attempts per chunk. */
    public static final int MIN_PER_CHUNK = 0;
    /** Vanilla's chorus placed feature draws {@code uniform(0, 4)} attempts per chunk. */
    public static final int MAX_PER_CHUNK = 4;

    /**
     * Offset of the support test relative to the placement position: the chorus plant grows out of the
     * block directly below the (air) position, i.e. {@code pos.below()}.
     */
    public static final Vec3i BELOW = new Vec3i(0, -1, 0);

    private ChorusPlacement() {}

    /**
     * count {@code 0..4} + in-square + surface heightmap + "block below is end stone" + biome filter.
     *
     * <p>The last modifier must be {@link BiomeFilter} for every placed feature the port attaches to
     * a generated biome, so a neighbouring vanilla biome can never run this pass.
     */
    public static List<PlacementModifier> chorusPlacement() {
        return List.of(
                CountPlacement.of(UniformInt.of(MIN_PER_CHUNK, MAX_PER_CHUNK)),
                InSquarePlacement.spread(),
                HeightmapPlacement.onHeightmap(Heightmap.Types.WORLD_SURFACE_WG),
                BlockPredicateFilter.forPredicate(
                        BlockPredicate.matchesBlocks(BELOW, List.of(Blocks.END_STONE))),
                BiomeFilter.biome());
    }
}
