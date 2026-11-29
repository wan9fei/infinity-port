package net.jhjack.infinity.world.special.g40;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.HolesPass;
import net.jhjack.infinity.worldgen.shape.ShapeMetric;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 20w14inf's {@code G40} ({@code /warp holes}) after the hole pass moved from the generator to
 * {@code SpecialDimension#decorate}.
 *
 * <p>What is pinned here without a level: the {@code NormalDimension} terrain flags (real vanilla
 * overworld generator, no {@code _generated} biomes), the {@code decorate}/{@code holes} wiring
 * contract as far as it can be observed from outside, and the original's "0..3 holes per chunk"
 * lottery that {@code decorate} runs through {@link HolesPass}.
 *
 * <p>The carving itself needs a {@code WorldGenLevel} and is verified on a real server: see
 * {@code OVERWORLD-A-REPORT.md} for the manual check (fly through the world, count the spheres).
 */
class G40DimensionTest {

    @Test
    @DisplayName("G40 is 'holes (894945615)' and is rooted in the real overworld generator")
    void overworldContract() {
        G40Dimension holes = G40Dimension.instance();
        assertEquals(894945615, holes.id());
        assertEquals(SpecialDimensionIds.G40_HOLES, holes.id());
        assertEquals("holes", holes.name());
        assertEquals("holes (894945615)", holes.describe());

        // A NormalDimension: the real overworld generator supplies its own biome source, so the id's
        // random _generated biomes must not be registered any more.
        assertFalse(holes.usesGeneratedBiomes(),
                "G40 must use the overworld generator's own vanilla biomes");

        assertNull(holes.spawn(), "G40 uses SpawnFinder");
        assertFalse(holes.platformAtSpawn());
        assertEquals(0.0F, G40Dimension.AMBIENT_LIGHT, 0.0F, "NormalDimension ambient light");

        // holes() is now a diagnostic flag only: DimensionManager logs it, the generator ignores it.
        assertTrue(holes.holes(), "the [create] log keeps advertising the hole pass");
        // The original's WorldgenRandom.setBaseChunkSeed uses chunk coordinates only: no world salt.
        assertEquals(0L, G40Dimension.HOLE_SEED, "1.16 behaviour: holes depend on the chunk only");
    }

    @Test
    @DisplayName("every chunk gets nextInt(4) = 0..3 holes, all four outcomes reachable")
    void perChunkHoleCount() {
        boolean[] seen = new boolean[HolesPass.MAX_HOLES + 1];
        for (int chunkX = -32; chunkX < 32; chunkX++) {
            for (int chunkZ = -32; chunkZ < 32; chunkZ++) {
                int count = HolesPass.holeCount(
                        RandomSource.create(HolesPass.chunkSeed(chunkX, chunkZ)));
                assertTrue(count >= 0 && count <= HolesPass.MAX_HOLES,
                        "chunk " + chunkX + "," + chunkZ + " got " + count + " holes");
                // Same chunk coordinates -> same count (the pass is deterministic).
                assertEquals(count, HolesPass.holeCount(
                        RandomSource.create(HolesPass.chunkSeed(chunkX, chunkZ))));
                seen[count] = true;
            }
        }
        for (int count = 0; count <= HolesPass.MAX_HOLES; count++) {
            assertTrue(seen[count], "hole count " + count + " never occurred");
        }
    }

    @Test
    @DisplayName("the hole geometry draws the original parameters in order")
    void holeGeometryMatchesTheOriginal() {
        // y = ceil(height * (1 + gaussian / 2)), the original's l1.
        assertEquals(63, HolesPass.holeY(63, 0.0));
        assertEquals(0, HolesPass.holeY(0, 0.0));

        // f = 2 + nextFloat * 5, f1 = min(f + nextFloat * 10, 15): the exact window the shape uses.
        assertEquals(2.0F, HolesPass.holeRadii(0.0F, 0.0F).min(), 1.0e-6F);
        assertEquals(7.0F, HolesPass.holeRadii(1.0F, 0.0F).min(), 1.0e-6F);
        assertEquals(15.0F, HolesPass.holeRadii(1.0F, 1.0F).max(), 1.0e-6F,
                "min() caps the maximum radius at 15");

        // Util.randomObject(random, Metric.values()): exactly the three 1.16 solids.
        assertEquals(3, ShapeMetric.values().length, "sphere / octahedron / cube");
        assertNotNull(HolesPass.randomMetric(RandomSource.create(HolesPass.chunkSeed(1, 2))));
    }
}
