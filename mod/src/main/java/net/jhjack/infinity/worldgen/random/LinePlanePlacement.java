package net.jhjack.infinity.worldgen.random;

import java.util.List;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

/**
 * The placement pipeline of a line/plane dimension's single feature (M37).
 *
 * <h2>Why the pipeline is almost empty</h2>
 *
 * <p>{@link net.jhjack.infinity.worldgen.feature.LinePlaneFeature} writes the geometry of <b>the
 * chunk it is called for</b>: it derives the chunk from the feature's origin and emits only positions
 * inside that chunk ({@link LinePlaneGeometry#writeChunk}'s contract). The placement therefore only
 * has to make sure the feature runs <b>once per chunk, at the chunk's corner</b>:
 *
 * <ul>
 *   <li>no {@code CountPlacement}: one call per chunk is exactly one geometry pass. A count above one
 *       would write the same deterministic blocks again (idempotent but wasteful);</li>
 *   <li>no {@code InSquarePlacement}/{@code HeightmapPlacement}: the feature does not care about its
 *       y and reads the chunk from its x/z, so the position must be a fixed chunk-local one. The
 *       caller passes the chunk origin (see the placed-feature origin contract in
 *       {@link net.jhjack.infinity.worldgen.feature.LinePlaneFeature#place}) — with a {@code
 *       HeightmapPlacement} the y would depend on the (empty) terrain and the origin would stop being
 *       the chunk corner;</li>
 *   <li>{@link BiomeFilter} last, like every placed feature this port attaches to a biome: the
 *       geometry must run only in a biome that actually carries it, so a neighbouring vanilla biome
 *       can never execute it.</li>
 * </ul>
 *
 * <p>The list is deliberately a fresh object on every call (it is built once per dimension, so this
 * costs nothing) and never shared with another placed feature instance: 26.3's
 * {@code FeatureSorter} keys nodes by instance identity.
 */
public final class LinePlanePlacement {

    private LinePlanePlacement() {}

    /**
     * The placement of a line/plane dimension's geometry feature: biome filter only.
     *
     * <p>The feature is called once per chunk at the position 26.3's decoration loop hands it. For a
     * single-modifier list that position is the chunk's origin column, which is exactly what
     * {@link LinePlaneGeometry#writeChunk} needs (it only reads {@code origin.getX() >> 4} and
     * {@code origin.getZ() >> 4}).
     */
    public static List<PlacementModifier> placement() {
        return List.of(BiomeFilter.biome());
    }
}
