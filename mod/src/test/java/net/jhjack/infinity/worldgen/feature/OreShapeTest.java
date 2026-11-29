package net.jhjack.infinity.worldgen.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The geometry of the vanilla {@code OreFeature} port ({@link OreShape}).
 *
 * <p>This is the regression that pins the user-reported shape fix: the old pass rasterised a
 * <b>squashed sphere centred on the origin</b>, so every vein was the same 3×3×3 / 3×3 plane / cube
 * with missing corners. The vanilla algorithm is a string of ellipsoids with a
 * {@code sin(pi*step)} radius curve; the assertions below pin its defining properties rather than
 * any golden numbers (so a future MC version bump that touches {@code OreFeature} fails here instead
 * of silently producing a different shape):
 *
 * <ul>
 *   <li>the preamble formulas of {@code OreFeature#place:40-54};</li>
 *   <li>{@code size} nodes, radii bounded by the {@code ss = nextDouble()*size/16} draw, the
 *       centre-distance dedupe;</li>
 *   <li>the centred-sphere raster test ({@code (x+0.5-cx)²} …}, every returned block inside a node,
 *       every block inside the bounding box, no duplicates, writes ≤ node volumes;</li>
 *   <li>the shape is <b>not a flat plane</b> (sizes 12/17/20 in particular) and the middle nodes are
 *       fatter than the ends.</li>
 * </ul>
 */
class OreShapeTest {

    private static final List<Integer> VANILLA_SIZES = List.of(4, 8, 9, 10, 12, 17, 20);
    private static final List<Long> SEEDS = List.of(1L, 2L, 3L, 42L);
    private static final BlockPos ORIGIN = new BlockPos(123, 64, -77);

    @BeforeAll
    static void bootstrap() {
        OreTestSupport.bootstrap();
    }

    @Test
    @DisplayName("the preamble reproduces OreFeature#place:40-54 exactly")
    void thePreambleReproducesTheVanillaFormulas() {
        double midX = ORIGIN.getX();
        double midZ = ORIGIN.getZ();
        for (int size : VANILLA_SIZES) {
            for (long seed : SEEDS) {
                OreShape.VeinShape shape = OreShape.shape(ORIGIN, size, RandomSource.create(seed));
                float spread = size / 8.0F;
                int maxRadius = Mth.ceil((size / 16.0F * 2.0F + 1.0F) / 2.0F);
                assertEquals(size, shape.size());
                assertEquals(spread, shape.spreadXY(), 0.0f,
                        "spreadXY = size/8 for size " + size);
                assertEquals(maxRadius, shape.maxRadius(),
                        "maxRadius = ceil((size/16*2+1)/2) for size " + size);
                assertEquals(ORIGIN.getX() - Mth.ceil(spread) - maxRadius, shape.xStart());
                assertEquals(ORIGIN.getY() - 2 - maxRadius, shape.yStart());
                assertEquals(ORIGIN.getZ() - Mth.ceil(spread) - maxRadius, shape.zStart());
                assertEquals(2 * (Mth.ceil(spread) + maxRadius), shape.sizeXZ());
                assertEquals(2 * (2 + maxRadius), shape.sizeY());
                // The two end points sit on the line through the origin: their midpoint is the origin.
                assertEquals(midX, (shape.x0() + shape.x1()) / 2.0, 1.0E-6);
                assertEquals(midZ, (shape.z0() + shape.z1()) / 2.0, 1.0E-6);
                // The vanilla vertical drift is origin.y + nextInt(3) - 2, i.e. -2..0.
                for (double y : List.of(shape.y0(), shape.y1())) {
                    assertTrue(y >= ORIGIN.getY() - 2.0 && y <= ORIGIN.getY(),
                            "y end point " + y + " outside origin.y-2..origin.y");
                }
                assertTrue(originClamp(shape, size),
                        "the end points must stay within spreadXY of the origin");
            }
        }
    }

    /** The two end points are at most {@code spreadXY} away from the origin in x and z. */
    private static boolean originClamp(OreShape.VeinShape shape, int size) {
        float spread = size / 8.0F;
        double dx = Math.abs(shape.x0() - ORIGIN.getX());
        double dz = Math.abs(shape.z0() - ORIGIN.getZ());
        return dx <= spread + 1.0E-9 && dz <= spread + 1.0E-9;
    }

    @Test
    @DisplayName("a vein has exactly `size` nodes, radii follow ss = nextDouble()*size/16 and the dedupe")
    void theNodesRepresentTheVanillaSample() {
        for (int size : VANILLA_SIZES) {
            boolean anyDeduped = false;
            for (long seed : SEEDS) {
                OreShape.VeinShape shape = OreShape.shape(ORIGIN, size,
                        RandomSource.create(seed));
                List<OreShape.Node> nodes = OreShape.nodes(shape, RandomSource.create(seed + 1_000));
                assertEquals(size, nodes.size(),
                        "the node array is always `size` entries, dead ones marked -1");
                int alive = 0;
                double upperBound = size / 16.0 + 0.5;
                for (OreShape.Node node : nodes) {
                    assertTrue(node.radius() >= -1.0, "radius sentinel is -1 or a real radius");
                    if (node.alive()) {
                        alive++;
                        assertTrue(node.radius() > 0.0, "an alive node has a positive radius");
                        assertTrue(node.radius() <= upperBound + 1.0E-9,
                                "radius " + node.radius() + " exceeds (size/16 + 0.5) = "
                                        + upperBound);
                        // The centre of a node is a lerp between the two end points, so it stays in
                        // the box spanned by them.
                        assertTrue(node.x() >= shape.x1() - 1.0E-6
                                && node.x() <= shape.x0() + 1.0E-6
                                        || node.x() >= shape.x0() - 1.0E-6
                                        && node.x() <= shape.x1() + 1.0E-6,
                                "node x " + node.x() + " is not between the end points");
                    }
                }
                assertTrue(alive >= 1, "at least one node survives dedupe");
                if (alive < size) {
                    anyDeduped = true;
                }
            }
            // The whole point of the dedupe pass is that it *does* remove swallowed spheres.
            assertTrue(anyDeduped || size == 4,
                    "the dedupe pass must remove at least one swallowed node for size " + size);
        }
    }

    @Test
    @DisplayName("every rasterised block is inside a node sphere and inside the bounding box, once")
    void theRasterisedBlocksAreTheVanillaSphereUnion() {
        for (int size : VANILLA_SIZES) {
            for (long seed : SEEDS) {
                OreShape.VeinShape shape = OreShape.shape(ORIGIN, size,
                        RandomSource.create(seed));
                List<OreShape.Node> nodes = OreShape.nodes(shape, RandomSource.create(seed + 7_777));
                List<BlockPos> blocks = OreShape.rasterize(shape, nodes);
                Set<BlockPos> unique = new HashSet<>(blocks);
                assertEquals(blocks.size(), unique.size(),
                        "a block crossed by two nodes is written once (BitSet de-duplication)");
                int volume = 0;
                for (OreShape.Node node : nodes) {
                    volume += OreShape.nodeLatticeVolume(node);
                }
                assertTrue(blocks.size() <= volume,
                        "the union cannot be larger than the sum of the node volumes (size " + size
                                + " seed " + seed + ": " + blocks.size() + " > " + volume + ")");
                int insideSomeNode = 0;
                for (BlockPos pos : blocks) {
                    assertTrue(pos.getX() >= shape.xStart()
                                    && pos.getX() <= shape.xStart() + shape.sizeXZ()
                                    && pos.getY() >= shape.yStart()
                                    && pos.getY() <= shape.yStart() + shape.sizeY()
                                    && pos.getZ() >= shape.zStart()
                                    && pos.getZ() <= shape.zStart() + shape.sizeXZ(),
                            "block " + pos + " is outside the vanilla bounding box");
                    for (OreShape.Node node : nodes) {
                        if (OreShape.contains(node, pos)) {
                            insideSomeNode++;
                            break;
                        }
                    }
                }
                assertEquals(blocks.size(), insideSomeNode,
                        "every block must satisfy the centred-sphere test of some node");
            }
        }
    }

    @Test
    @DisplayName("the centred-sphere test is (x+0.5)², so the lattice offsets are vanilla's")
    void theBlockCentredSphereTestIsVanillas() {
        OreShape.Node unit = new OreShape.Node(0.0, 0.0, 0.0, 1.0);
        // With r=1 the block centres at +-0.5 on every axis are the only ones inside: 2^3 = 8.
        assertEquals(8, OreShape.nodeLatticeVolume(unit));
        assertTrue(OreShape.contains(unit, new BlockPos(0, 0, 0)));
        assertTrue(OreShape.contains(unit, new BlockPos(-1, -1, -1)));
        assertFalse(OreShape.contains(unit, new BlockPos(1, 1, 1)),
                "a block whose centre is 1.5 blocks away from the node centre is outside r=1");
        // A node at an integer centre with a radius below sqrt(3)*0.5 = 0.866 hits no block centre:
        // this is exactly why vanilla size=4 veins sometimes place nothing.
        assertEquals(0, OreShape.nodeLatticeVolume(new OreShape.Node(0.0, 0.0, 0.0, 0.6)));
    }

    @Test
    @DisplayName("the vein is not a flat 3x3 plane: it has vertical thickness and fat middle nodes")
    void theVeinIsASausageAndNotAPlane() {
        // 1. The big vanilla sizes are never one layer tall. This is the direct regression against
        //    the old "3x3 plane" (radius 1 squashed sphere) and "3x3x3 cube" claims.
        for (int size : List.of(12, 17, 20)) {
            for (long seed = 0; seed < 20; seed++) {
                List<BlockPos> blocks = blocks(size, seed);
                int minY = Integer.MAX_VALUE;
                int maxY = Integer.MIN_VALUE;
                for (BlockPos pos : blocks) {
                    minY = Math.min(minY, pos.getY());
                    maxY = Math.max(maxY, pos.getY());
                }
                assertTrue(maxY - minY >= 1,
                        "size " + size + " seed " + seed + " is a single layer (y=" + minY + ")");
            }
        }
        // 2. Sizes 8..10 are occasionally flat in vanilla (size 4 legitimately often is), but the
        //    overwhelming majority has thickness: over 64 seeds at least 3/4 are not flat.
        for (int size : List.of(8, 9, 10)) {
            int thick = 0;
            for (long seed = 0; seed < 64; seed++) {
                List<BlockPos> blocks = blocks(size, seed);
                int minY = Integer.MAX_VALUE;
                int maxY = Integer.MIN_VALUE;
                for (BlockPos pos : blocks) {
                    minY = Math.min(minY, pos.getY());
                    maxY = Math.max(maxY, pos.getY());
                }
                if (maxY - minY >= 1) {
                    thick++;
                }
            }
            assertTrue(thick >= 48,
                    "only " + thick + "/64 veins of size " + size + " had vertical thickness");
        }
        // 3. The radius curve sin(pi*step): middle nodes are fatter than the end nodes in most veins.
        for (int size : List.of(12, 17, 20)) {
            int fatterMiddle = 0;
            for (long seed = 0; seed < 64; seed++) {
                OreShape.VeinShape shape = OreShape.shape(ORIGIN, size,
                        RandomSource.create(seed));
                List<OreShape.Node> nodes = OreShape.nodes(shape,
                        RandomSource.create(seed + 1_000));
                double endMax = 0.0;
                double midMax = 0.0;
                for (int i = 0; i < nodes.size(); i++) {
                    OreShape.Node node = nodes.get(i);
                    if (!node.alive()) {
                        continue;
                    }
                    double step = i / (double) size;
                    if (step <= 0.25 || step >= 0.75) {
                        endMax = Math.max(endMax, node.radius());
                    } else {
                        midMax = Math.max(midMax, node.radius());
                    }
                }
                if (midMax > endMax) {
                    fatterMiddle++;
                }
            }
            assertTrue(fatterMiddle >= 45,
                    "only " + fatterMiddle + "/64 veins of size " + size
                            + " had a fatter middle than ends (radius curve broken?)");
        }
    }

    @Test
    @DisplayName("the geometry is deterministic: same seed same vein, different seed a different one")
    void theGeometryIsSeedDeterministic() {
        for (int size : VANILLA_SIZES) {
            RandomSource first = RandomSource.create(424_242L);
            OreShape.VeinShape shapeA = OreShape.shape(ORIGIN, size, first);
            List<OreShape.Node> nodesA = OreShape.nodes(shapeA, first);
            List<BlockPos> blocksA = OreShape.rasterize(shapeA, nodesA);

            RandomSource again = RandomSource.create(424_242L);
            OreShape.VeinShape shapeB = OreShape.shape(ORIGIN, size, again);
            List<OreShape.Node> nodesB = OreShape.nodes(shapeB, again);
            List<BlockPos> blocksB = OreShape.rasterize(shapeB, nodesB);
            assertEquals(shapeA, shapeB, "the preamble must be deterministic for size " + size);
            assertEquals(nodesA, nodesB, "the nodes must be deterministic for size " + size);
            assertEquals(blocksA, blocksB, "the raster must be deterministic for size " + size);
        }
        RandomSource other = RandomSource.create(99L);
        OreShape.VeinShape shapeOther = OreShape.shape(ORIGIN, 12, other);
        List<OreShape.Node> nodesOther = OreShape.nodes(shapeOther, other);
        RandomSource base = RandomSource.create(424_242L);
        OreShape.VeinShape shapeBase = OreShape.shape(ORIGIN, 12, base);
        List<OreShape.Node> nodesBase = OreShape.nodes(shapeBase, base);
        assertNotEquals(nodesBase, nodesOther, "a different seed must produce a different vein");
    }

    private static List<BlockPos> blocks(int size, long nodeSeed) {
        OreShape.VeinShape shape = OreShape.shape(ORIGIN, size, RandomSource.create(nodeSeed));
        List<OreShape.Node> nodes = OreShape.nodes(shape, RandomSource.create(nodeSeed + 1_000));
        return OreShape.rasterize(shape, nodes);
    }

    /** Unused helper kept out of the assertions: counts distinct y layers of one vein. */
    static int yLayers(List<BlockPos> blocks) {
        Set<Integer> layers = new HashSet<>();
        for (BlockPos pos : blocks) {
            layers.add(pos.getY());
        }
        return layers.size();
    }

    /** Unused helper kept for a future per-node dump. */
    static List<String> describe(List<OreShape.Node> nodes) {
        List<String> lines = new ArrayList<>();
        for (OreShape.Node node : nodes) {
            lines.add(node.alive() ? "(" + node.x() + "," + node.y() + "," + node.z() + ") r="
                    + node.radius() : "dead");
        }
        return lines;
    }
}
