package net.jhjack.infinity.world.special.g30;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for 20w14inf's {@code G30} ({@code /warp slime}): the ten-block slime layer arithmetic and the
 * dimension registration.
 *
 * <p>The layer placement itself runs on a {@code WorldGenLevel}; the formula that decides its y range
 * is {@code h .. h + 9} and is locked down here.
 */
class G30SlimeTest {

    @BeforeEach
    void reset() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    @AfterEach
    void clear() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
    }

    @Test
    @DisplayName("the layer is ten blocks starting at the MOTION_BLOCKING height")
    void tenBlocksStartingAtTheHeight() {
        assertEquals(10, G30SlimeLayer.THICKNESS);
        assertEquals("MOTION_BLOCKING", G30SlimeLayer.HEIGHTMAP);

        // A surface at y=63 (the overworld sea level): slime at y=63..72? No - MOTION_BLOCKING is the
        // first air y, so a ground block at y=63 gives height 64 and slime at 64..73.
        assertEquals(64, G30SlimeLayer.bottomY(64));
        assertEquals(73, G30SlimeLayer.topY(64));
        assertEquals(G30SlimeLayer.THICKNESS, G30SlimeLayer.topY(64) - G30SlimeLayer.bottomY(64) + 1);

        assertFalse(G30SlimeLayer.covers(64, 63), "the ground block itself is not slime");
        assertTrue(G30SlimeLayer.covers(64, 64), "the first slime block is one above the surface");
        assertTrue(G30SlimeLayer.covers(64, 73));
        assertFalse(G30SlimeLayer.covers(64, 74));
    }

    @Test
    @DisplayName("every height gives exactly ten layers inside the world (unless clamped)")
    void tenLayersPerColumn() {
        for (int height = 1; height < 200; height++) {
            int layers = 0;
            for (int y = 0; y < 256; y++) {
                if (G30SlimeLayer.covers(height, y)) {
                    layers++;
                }
            }
            assertEquals(G30SlimeLayer.THICKNESS, layers, "height " + height);
        }
    }

    @Test
    @DisplayName("the layer is clamped at the world top instead of crashing")
    void clampedAtWorldBounds() {
        int minY = 0;
        int maxY = 255;
        // A column whose surface is the top of the world can only take a few layers.
        assertEquals(1, G30SlimeLayer.layersWithinWorld(255, minY, maxY));
        assertEquals(10, G30SlimeLayer.layersWithinWorld(246, minY, maxY));
        assertEquals(0, G30SlimeLayer.layersWithinWorld(256, minY, maxY));
        assertEquals(10, G30SlimeLayer.layersWithinWorld(100, minY, maxY));
        // A surface below the world bottom cannot take any layer either.
        assertEquals(0, G30SlimeLayer.layersWithinWorld(-20, minY, maxY));
    }

    @Test
    @DisplayName("G30 registers as 'slime' and runs the overworld terrain plus its own decorate()")
    void registersThroughTheFrameworkTable() {
        assertEquals("net.jhjack.infinity.world.special.g30.G30Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G30));
        assertEquals("slime", SpecialDimensionIds.name(SpecialDimensionIds.G30));
        assertEquals(1059552697, SpecialDimensionIds.G30);

        G30Dimension.register();
        SpecialDimension dimension = SpecialDimensions.forId(SpecialDimensionIds.G30);
        assertNotNull(dimension, "G30 must be registered by G30Dimension.register()");
        assertSame(G30Dimension.instance(), dimension);
        assertEquals("slime", dimension.name());
        // A terrain dimension: SpawnFinder picks the arrival point.
        assertNull(dimension.spawn());
        assertFalse(dimension.platformAtSpawn());
        // A NormalDimension: the real overworld generator brings its own multi-noise biomes, so the
        // _generated biome path stays disabled (the earlier port wrongly used it).
        assertFalse(dimension.usesGeneratedBiomes());
        assertEquals(0.0F, G30Dimension.AMBIENT_LIGHT, 0.0F);
        assertEquals("slime (1059552697)", dimension.describe());
        // The slime layer is applied by the post-decoration hook, not by a wrapper generator.
        assertOverridesDecorate(G30Dimension.class);
    }

    /** True when the class itself (not the {@code SpecialDimension} default) implements decorate(). */
    static void assertOverridesDecorate(Class<?> dimensionClass) {
        for (java.lang.reflect.Method method : dimensionClass.getDeclaredMethods()) {
            if (method.getName().equals("decorate") && method.getParameterCount() == 2) {
                return;
            }
        }
        fail(dimensionClass.getName() + " does not override decorate(WorldGenLevel, ChunkAccess)");
    }
}
