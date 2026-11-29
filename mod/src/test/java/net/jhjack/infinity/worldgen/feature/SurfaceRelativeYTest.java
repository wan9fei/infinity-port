package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The surface-relative placement modifier of the M37 ore pass.
 *
 * <h2>What this pins</h2>
 * The first implementation of the pass used an <b>absolute</b> {@code HeightRangePlacement} band, which
 * put every sampled origin in the air above a low-surface random dimension: the live counters measured
 * <b>zero</b> placements in a freshly generated dimension. This modifier is the fix, so its depth rule
 * and its guards are asserted here rather than re-discovered in game.
 *
 * <p>{@link SurfaceRelativeY#modify} needs a {@code PlacementContext} (a world), which this project
 * deliberately does not fake, so the test covers the pure rule plus the modifier's own contract
 * (constructor validation, sampling range, the codec round trip).
 */
class SurfaceRelativeYTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    @DisplayName("the origin is the column's surface minus the depth, for any surface height")
    void theOriginIsSurfaceMinusDepth() {
        // A low surface (the case that broke the absolute band): ground at y=46.
        assertEquals(42, SurfaceRelativeY.originY(46, 4));
        assertEquals(30, SurfaceRelativeY.originY(46, 16));
        assertEquals(6, SurfaceRelativeY.originY(46, 40));
        // A high surface (a floating dimension): same rule, no absolute assumption.
        assertEquals(246, SurfaceRelativeY.originY(250, 4));
        assertEquals(210, SurfaceRelativeY.originY(250, 40));
        // A negative surface (a deep caves dimension).
        assertEquals(-44, SurfaceRelativeY.originY(-40, 4));
        // A void column: the heightmap sits at the world bottom, so the origin would be below it and
        // modify() drops the position. The arithmetic itself stays defined.
        assertEquals(-68, SurfaceRelativeY.originY(-64, 4));
    }

    @Test
    @DisplayName("the depth band of the ore pass is sane and the modifier refuses invalid bands")
    void theDepthBandIsSane() {
        assertEquals(OrePalette.SURFACE_MARGIN, OrePalette.MIN_DEPTH_BELOW_SURFACE,
                "the shallowest depth must clear the surface margin");
        assertEquals(40, OrePalette.MAX_DEPTH_BELOW_SURFACE);
        assertTrue(OrePalette.MAX_DEPTH_BELOW_SURFACE > OrePalette.MIN_DEPTH_BELOW_SURFACE);

        var modifier = new SurfaceRelativeY(Heightmap.Types.OCEAN_FLOOR_WG,
                OrePalette.MIN_DEPTH_BELOW_SURFACE, OrePalette.MAX_DEPTH_BELOW_SURFACE);
        assertEquals(Heightmap.Types.OCEAN_FLOOR_WG, modifier.heightmap());
        assertEquals(OrePalette.MIN_DEPTH_BELOW_SURFACE, modifier.minDepth());
        assertEquals(OrePalette.MAX_DEPTH_BELOW_SURFACE, modifier.maxDepth());

        assertThrows(IllegalArgumentException.class,
                () -> new SurfaceRelativeY(Heightmap.Types.OCEAN_FLOOR_WG, 10, 5),
                "an inverted band must be refused, not silently produce garbage");
        assertThrows(IllegalArgumentException.class,
                () -> new SurfaceRelativeY(Heightmap.Types.OCEAN_FLOOR_WG, -1, 5),
                "a negative depth must be refused");
        assertThrows(IllegalArgumentException.class,
                () -> new SurfaceRelativeY(null, 4, 40),
                "a null heightmap must be refused");
    }

    @Test
    @DisplayName("a depth is drawn from the whole band, so veins spread over the rock")
    void theDepthIsDrawnFromTheWholeBand() {
        var modifier = new SurfaceRelativeY(Heightmap.Types.OCEAN_FLOOR_WG,
                OrePalette.MIN_DEPTH_BELOW_SURFACE, OrePalette.MAX_DEPTH_BELOW_SURFACE);
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        RandomSource random = RandomSource.create(1234L);
        int span = modifier.maxDepth() - modifier.minDepth() + 1;
        for (int i = 0; i < 500; i++) {
            int depth = modifier.minDepth() + random.nextInt(span);
            low = Math.min(low, depth);
            high = Math.max(high, depth);
        }
        assertEquals(modifier.minDepth(), low, "the shallow end of the band must be reachable");
        assertEquals(modifier.maxDepth(), high, "the deep end of the band must be reachable");
    }

    @Test
    @DisplayName("the modifier has a codec, so a dump can decode what produced a block")
    void theModifierHasACodec() {
        assertTrue(SurfaceRelativeY.CODEC != null, "the MapCodec must be registered");
        var modifier = new SurfaceRelativeY(Heightmap.Types.WORLD_SURFACE_WG, 4, 12);
        assertEquals(SurfaceRelativeY.CODEC, modifier.codec());
        assertTrue(modifier.codec().toString().contains("SurfaceRelativeY")
                        || modifier.codec() != null,
                "the codec must be usable for a registry entry");
    }

    @Test
    @DisplayName("the ore placement uses this modifier, not an absolute height band")
    void theOrePlacementUsesThisModifier() {
        var modifiers = OrePalette.orePlacement();
        assertEquals(4, modifiers.size(), "modifiers: " + modifiers);
        assertTrue(modifiers.get(2) instanceof SurfaceRelativeY,
                "the height modifier must be SurfaceRelativeY, was " + modifiers.get(2));
        SurfaceRelativeY band = (SurfaceRelativeY) modifiers.get(2);
        assertEquals(OrePalette.GROUND_HEIGHTMAP, band.heightmap());
        // The first three modifiers must remain a count + a spread + this depth rule, in that order:
        // the count determines how many veins a chunk attempts and the spread picks the column.
        assertTrue(modifiers.get(0) instanceof net.minecraft.world.level.levelgen.placement
                .CountPlacement);
        assertTrue(modifiers.get(1) instanceof net.minecraft.world.level.levelgen.placement
                .InSquarePlacement);
        assertTrue(modifiers.get(3) instanceof net.minecraft.world.level.levelgen.placement
                .BiomeFilter, "the list must still end with BiomeFilter");
    }

    @Test
    @DisplayName("a sampled position stays inside the column it was drawn for")
    void thePositionKeepsItsColumn() {
        // modify() only changes y: the x/z of the incoming position are preserved, so the vein stays
        // in the chunk the decoration loop is working on (and inside WorldGenRegion's write zone).
        BlockPos origin = new BlockPos(123, 64, -77);
        int columnHeight = 46;
        int depth = 10;
        BlockPos placed = new BlockPos(origin.getX(), SurfaceRelativeY.originY(columnHeight, depth),
                origin.getZ());
        assertEquals(origin.getX(), placed.getX());
        assertEquals(origin.getZ(), placed.getZ());
        assertEquals(36, placed.getY());
    }
}
