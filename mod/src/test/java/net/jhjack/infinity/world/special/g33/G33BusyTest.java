package net.jhjack.infinity.world.special.g33;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for 20w14inf's {@code G33} ({@code /warp busy}): the twelve-entry ore table, the y &lt; 128
 * decorator band and the 1.16 {@code OreFeature} geometry (prologue box, nodes, cluster blocks).
 *
 * <p>The write itself needs a {@code WorldGenLevel}; the geometry is what decides whether the veins
 * look like vanilla ores, so it is verified here without a level.
 */
class G33BusyTest {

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
    @DisplayName("the twelve busy ores match G33.BusyBiome exactly, in order")
    void oreTable() {
        G33OreVeins.Kind[] kinds = G33OreVeins.Kind.values();
        assertEquals(12, kinds.length);
        String[] blocks = {"coal_block", "iron_block", "gold_block", "redstone_block", "diamond_block",
                "lapis_block", "piston", "sticky_piston", "dispenser", "dropper", "observer", "hopper"};
        int[] sizes = {17, 9, 9, 8, 8, 7, 17, 9, 9, 8, 8, 7};
        for (int i = 0; i < kinds.length; i++) {
            assertEquals(blocks[i], kinds[i].blockName(), "block #" + i);
            assertEquals(sizes[i], kinds[i].size(), "size #" + i);
        }
        // The order is load bearing: all twelve features share one decoration RNG per chunk.
        assertSame(G33OreVeins.Kind.COAL, kinds[0]);
        assertSame(G33OreVeins.Kind.HOPPER, kinds[11]);
    }

    @Test
    @DisplayName("20 attempts per kind = 240 vein attempts per chunk")
    void attemptsPerChunk() {
        assertEquals(20, G33OreVeins.ATTEMPTS_PER_KIND);
        assertEquals(240, G33OreVeins.attemptsPerChunk());
        assertEquals(12 * G33OreVeins.ATTEMPTS_PER_KIND, G33OreVeins.attemptsPerChunk());
    }

    @Test
    @DisplayName("the COUNT_RANGE(20, 0, 0, 128) decorator keeps every vein below y = 128")
    void oreBandIsBelow128() {
        assertEquals(0, G33OreVeins.MIN_Y);
        assertEquals(128, G33OreVeins.MAX_Y_EXCLUSIVE);
        assertTrue(G33OreVeins.isOreY(0));
        assertTrue(G33OreVeins.isOreY(127));
        assertFalse(G33OreVeins.isOreY(128));
        assertFalse(G33OreVeins.isOreY(255));
        assertFalse(G33OreVeins.isOreY(-1));

        RandomSource random = RandomSource.create(424242L);
        Set<Integer> seen = new HashSet<>();
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int i = 0; i < 2000; i++) {
            int y = G33OreVeins.oreY(random);
            assertTrue(G33OreVeins.isOreY(y), "y out of band: " + y);
            min = Math.min(min, y);
            max = Math.max(max, y);
            seen.add(y / 16);
        }
        assertTrue(min <= 1, "the bottom of the band must be reachable, lowest was " + min);
        assertTrue(max >= 126, "the top of the band must be reachable, highest was " + max);
        assertEquals(8, seen.size(), "the whole 0..127 band must be reachable (8 sixteen-block slices)");
    }

    @Test
    @DisplayName("the vein RNG is setBaseChunkSeed: chunk coordinates only")
    void chunkSeedIsChunkSpecific() {
        assertEquals(0L, G33OreVeins.chunkSeed(0, 0));
        assertEquals(341873128712L, G33OreVeins.chunkSeed(1, 0));
        assertEquals(132897987541L, G33OreVeins.chunkSeed(0, 1));
        assertEquals(2 * 341873128712L - 132897987541L, G33OreVeins.chunkSeed(2, -1));
        assertNotEquals(G33OreVeins.chunkSeed(1, 1), G33OreVeins.chunkSeed(-1, -1));
    }

    @Test
    @DisplayName("the 1.16 prologue box matches ceil(size/8) + ceil((size/8+1)/2)")
    void prologueBoxGeometry() {
        BlockPos origin = new BlockPos(8, 60, 8);

        // size 17 (coal / piston): half = 2.125 -> ceil 3; padding = ceil((2.125 + 1)/2) = 2.
        G33OreVeins.Prologue coal = G33OreVeins.begin(RandomSource.create(1L),
                G33OreVeins.Kind.COAL, origin);
        assertEquals(3, coal.minX());
        assertEquals(56, coal.minY());
        assertEquals(3, coal.minZ());
        assertEquals(10, coal.spanXZ());
        assertEquals(8, coal.spanY());
        assertEquals(13, coal.maxX());
        assertEquals(64, coal.maxY());
        assertEquals(13, coal.maxZ());

        // size 7 (lapis / hopper): half = 0.875 -> ceil 1; padding = ceil((0.875 + 1)/2) = 1.
        G33OreVeins.Prologue hopper = G33OreVeins.begin(RandomSource.create(1L),
                G33OreVeins.Kind.HOPPER, origin);
        assertEquals(6, hopper.minX());
        assertEquals(57, hopper.minY());
        assertEquals(4, hopper.spanXZ());
        assertEquals(6, hopper.spanY());

        // The axis endpoints are within size/8 of the origin in x/z and within +-2 in y.
        assertTrue(Math.abs(coal.startX() - origin.getX()) <= 3.0);
        assertTrue(Math.abs(coal.startZ() - origin.getZ()) <= 3.0);
        assertTrue(Math.abs(coal.startY() - origin.getY()) <= 2.0);
        assertEquals(origin.getX() * 2.0, coal.startX() + coal.endX(), 1.0e-9);
        assertEquals(origin.getZ() * 2.0, coal.startZ() + coal.endZ(), 1.0e-9);
    }

    @Test
    @DisplayName("the prologue consumes the RNG in the original order and is deterministic")
    void prologueIsDeterministic() {
        BlockPos origin = new BlockPos(100, 40, -50);
        G33OreVeins.Prologue first = G33OreVeins.begin(RandomSource.create(7L),
                G33OreVeins.Kind.IRON, origin);
        G33OreVeins.Prologue second = G33OreVeins.begin(RandomSource.create(7L),
                G33OreVeins.Kind.IRON, origin);
        assertEquals(first, second, "the same seed must reproduce the same vein box");
        assertEquals(first.startX(), second.startX(), 0.0);
        assertEquals(first.endY(), second.endY(), 0.0);

        G33OreVeins.Prologue other = G33OreVeins.begin(RandomSource.create(8L),
                G33OreVeins.Kind.IRON, origin);
        assertNotEquals(first.startX(), other.startX(), "a different seed must move the vein");
    }

    @Test
    @DisplayName("the nodes are size ellipsoids along the axis, with radius in (0, size/16 + 1)")
    void nodes() {
        G33OreVeins.Prologue prologue = G33OreVeins.begin(RandomSource.create(11L),
                G33OreVeins.Kind.DIAMOND, new BlockPos(0, 40, 0));
        double[] nodes = G33OreVeins.nodes(RandomSource.create(12L), prologue);
        assertEquals(G33OreVeins.Kind.DIAMOND.size() * 4, nodes.length);

        int alive = 0;
        for (int i = 0; i < G33OreVeins.Kind.DIAMOND.size(); i++) {
            double radius = nodes[i * 4 + 3];
            if (radius > 0.0) {
                alive++;
                assertTrue(radius <= G33OreVeins.Kind.DIAMOND.size() / 16.0 + 1.0,
                        "radius " + radius + " is larger than the 1.16 formula allows");
            } else {
                assertEquals(-1.0, radius, 0.0, "a culled node is marked with radius -1");
            }
        }
        assertTrue(alive > 0, "at least one node must survive");
    }

    @Test
    @DisplayName("the cluster blocks are distinct, deterministic and inside the prologue box")
    void positions() {
        BlockPos origin = new BlockPos(30, 50, 70);
        G33OreVeins.Prologue prologue = G33OreVeins.begin(RandomSource.create(99L),
                G33OreVeins.Kind.COAL, origin);
        List<BlockPos> first = G33OreVeins.positions(prologue,
                G33OreVeins.nodes(RandomSource.create(100L), prologue));
        List<BlockPos> second = G33OreVeins.positions(prologue,
                G33OreVeins.nodes(RandomSource.create(100L), prologue));
        assertEquals(first, second, "the cluster must be deterministic");
        assertFalse(first.isEmpty(), "a coal vein must place some blocks");

        Set<BlockPos> distinct = new HashSet<>(first);
        assertEquals(first.size(), distinct.size(), "the 1.16 bitset must deduplicate blocks");
        for (BlockPos pos : first) {
            assertTrue(pos.getX() >= prologue.minX() && pos.getX() <= prologue.maxX(),
                    "x outside the box: " + pos);
            assertTrue(pos.getY() >= prologue.minY() && pos.getY() <= prologue.maxY(),
                    "y outside the box: " + pos);
            assertTrue(pos.getZ() >= prologue.minZ() && pos.getZ() <= prologue.maxZ(),
                    "z outside the box: " + pos);
        }
        // A size-17 vein is an ellipsoid chain, not the whole box.
        assertTrue(first.size() < prologue.boxVolume(), "the cluster must be sparse inside its box");
        assertTrue(first.size() >= 17, "a size-17 vein must be able to place at least its size");
    }

    @Test
    @DisplayName("G33 registers as 'busy' with a fixed vanilla biome and the generic terrain disabled")
    void registersThroughTheFrameworkTable() {
        assertEquals("net.jhjack.infinity.world.special.g33.G33Dimension",
                SpecialDimensions.className(SpecialDimensionIds.G33));
        assertEquals("busy", SpecialDimensionIds.name(SpecialDimensionIds.G33));
        assertEquals(1028465021, SpecialDimensionIds.G33);

        G33Dimension.register();
        SpecialDimension dimension = SpecialDimensions.forId(SpecialDimensionIds.G33);
        assertNotNull(dimension, "G33 must be registered by G33Dimension.register()");
        assertSame(G33Dimension.instance(), dimension);
        assertEquals("busy", dimension.name());
        // A terrain dimension: SpawnFinder picks the arrival point.
        assertNull(dimension.spawn());
        assertFalse(dimension.platformAtSpawn());
        // The busy biome is a fixed vanilla biome, not a _generated one (ADR-013).
        assertFalse(dimension.usesGeneratedBiomes());
        assertEquals(Biomes.SNOWY_TAIGA, G33Dimension.BIOME);
        assertEquals(0.0F, G33Dimension.AMBIENT_LIGHT, 0.0F);
        assertEquals("busy (1028465021)", dimension.describe());
        // The veins are appended by the post-decoration hook, not by a wrapper generator.
        assertOverridesDecorate(G33Dimension.class);
    }

    /** True when the class itself (not the {@code SpecialDimension} default) implements decorate(). */
    private static void assertOverridesDecorate(Class<?> dimensionClass) {
        for (java.lang.reflect.Method method : dimensionClass.getDeclaredMethods()) {
            if (method.getName().equals("decorate") && method.getParameterCount() == 2) {
                return;
            }
        }
        fail(dimensionClass.getName() + " does not override decorate(WorldGenLevel, ChunkAccess)");
    }
}
