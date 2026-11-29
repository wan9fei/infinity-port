package net.jhjack.infinity.worldgen.feature;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * A line-for-line port of the geometry inside 26.3's {@code OreFeature}, as pure functions.
 *
 * <h2>Why this class exists</h2>
 * The 2026-11-24 user report was "the ore clusters are always a 3×3×3 cube, a 3×3 plane or a cube
 * with some corners removed, which is nothing like a vanilla ore vein". The old pass
 * ({@link RandomOreFeature}) rasterised a <b>squashed sphere centred on the origin</b>, so its shape
 * was a function of the vein size alone: radius 1 gave the 5 lattice points of the y=0 plane (the
 * "3×3 plane"), radius 2 gave 31 points out of the y=-1..1 layers (the "3×3×3 cube with missing
 * corners"). Vanilla's {@code OreFeature} has a completely different geometry: a <b>string of
 * overlapping ellipsoids</b> sampled along a line through the origin.
 *
 * <p>The only authority for that geometry is the 26.3 source
 * ({@code net/minecraft/world/level/levelgen/feature/OreFeature.java}), and this class copies it:
 *
 * <ul>
 *   <li>{@code OreFeature#place:40-54} — the preamble: a random horizontal direction, the
 *       {@code size/8} spread of the two end points, the bounding box and the two y end points
 *       ({@code origin.y + nextInt(3) - 2});</li>
 *   <li>{@code OreFeature#doPlace:87-98} — {@code size} nodes, one per {@code step = i / size}, radius
 *       {@code ss = nextDouble() * size / 16} and
 *       {@code r = ((sin(pi*step) + 1) * ss + 1) / 2}, i.e. large in the middle and small at both
 *       ends — the "sausage" shape;</li>
 *   <li>{@code OreFeature#doPlace:100-118} — the node deduplication: a node whose sphere is
 *       completely swallowed by another node's sphere is removed, so the write loop does not
 *       rasterise the same volume twice;</li>
 *   <li>{@code OreFeature#doPlace:120-176} — the rasterisation of each surviving node: an integer
 *       bounding box, the strict {@code (x+0.5-cx)²}
 *       {@code + (y+0.5-cy)²} {@code + (z+0.5-cz)²} {@code < r²} test (so the <b>block centre</b>
 *       must be inside the ellipsoid), and a {@link BitSet} so a block crossed by two nodes is only
 *       considered once.</li>
 * </ul>
 *
 * <h2>What is deliberately different</h2>
 * <b>Nothing numerical.</b> The randomness, the {@code float} arithmetic of {@code spreadXY}/
 * {@code maxRadius}, the {@code i / size} float division, {@code Mth.sin}'s lookup table, the
 * {@code nextInt(3)-2} vertical drift and the loop order are all vanilla's. The two world dependent
 * steps that cannot live in a pure function stay in the feature:
 * {@code level.getHeight(OCEAN_FLOOR_WG, …)} (the "is there ground under this vein" preamble check) and
 * {@code level.isOutsideBuildHeight(y) / ensureCanWrite(pos)}, which the feature applies to each
 * returned position exactly like {@code OreFeature#doPlace} does before it reads a block.
 *
 * <h2>RNG contract</h2>
 * {@link #shape(BlockPos, int, RandomSource)} consumes exactly three draws
 * ({@code nextFloat}, {@code nextInt(3)}, {@code nextInt(3)}), {@link #nodes} consumes exactly
 * {@code size} {@code nextDouble}s, {@link #rasterize} consumes none. A caller can therefore reason
 * about the feature's stream the same way it could about vanilla's.
 */
public final class OreShape {

    private OreShape() {}

    /**
     * The geometric envelope of one vanilla vein, exactly the locals of {@code OreFeature#place:40-54}
     * plus the size.
     *
     * @param size      the configured vanilla {@code size} (4..20 for the port's default profiles)
     * @param x0/x1     the two end points in x (line through the origin)
     * @param y0/y1     the two end points in y ({@code origin.y + nextInt(3) - 2})
     * @param z0/z1     the two end points in z
     * @param xStart    the lower x corner of the vein's bounding box, {@code origin.x - ceil(spread) - maxRadius}
     * @param yStart    the lower y corner, {@code origin.y - 2 - maxRadius}
     * @param zStart    the lower z corner
     * @param sizeXZ    the width of the bounding box in x and z, {@code 2 * (ceil(spread) + maxRadius)}
     * @param sizeY     the height of the bounding box, {@code 2 * (2 + maxRadius)}
     * @param maxRadius the vanilla {@code maxRadius}, {@code ceil((size / 16 * 2 + 1) / 2)}
     * @param spreadXY  the vanilla {@code spreadXY = size / 8}
     */
    public record VeinShape(
            int size,
            double x0,
            double x1,
            double y0,
            double y1,
            double z0,
            double z1,
            int xStart,
            int yStart,
            int zStart,
            int sizeXZ,
            int sizeY,
            int maxRadius,
            float spreadXY) {
    }

    /**
     * One sample node: the ellipsoid sphere centre and radius, exactly the {@code data[i*4+0..3]}
     * entries of {@code OreFeature#doPlace}.
     *
     * <p>{@code radius < 0} means the node was swallowed by another node and is not rasterised (vanilla
     * uses the sentinel {@code -1.0}). The node count of the list is always the vein {@code size}; only
     * the sentinel marks dead nodes, which is what makes the algorithm testable without a world.
     */
    public record Node(double x, double y, double z, double radius) {

        /** True when {@code OreFeature#doPlace} would rasterise this node ({@code !(r < 0)}). */
        public boolean alive() {
            return this.radius >= 0.0;
        }
    }

    /**
     * The preamble of {@code OreFeature#place:40-54}: consumes {@code nextFloat} then two
     * {@code nextInt(3)}.
     *
     * @param origin the placement origin (must not be {@code null})
     * @param size   the vanilla vein size; {@code < 1} is clamped to 1 defensively
     */
    public static VeinShape shape(BlockPos origin, int size, RandomSource random) {
        int veinSize = Math.max(1, size);
        float dir = random.nextFloat() * (float) Math.PI;
        // Vanilla: float arithmetic all the way here (`size / 8.0F`), then widened to double.
        float spreadXY = veinSize / 8.0F;
        int maxRadius = Mth.ceil((veinSize / 16.0F * 2.0F + 1.0F) / 2.0F);
        double x0 = origin.getX() + Math.sin(dir) * spreadXY;
        double x1 = origin.getX() - Math.sin(dir) * spreadXY;
        double z0 = origin.getZ() + Math.cos(dir) * spreadXY;
        double z1 = origin.getZ() - Math.cos(dir) * spreadXY;
        double y0 = origin.getY() + random.nextInt(3) - 2;
        double y1 = origin.getY() + random.nextInt(3) - 2;
        int xStart = origin.getX() - Mth.ceil(spreadXY) - maxRadius;
        int yStart = origin.getY() - 2 - maxRadius;
        int zStart = origin.getZ() - Mth.ceil(spreadXY) - maxRadius;
        int sizeXZ = 2 * (Mth.ceil(spreadXY) + maxRadius);
        int sizeY = 2 * (2 + maxRadius);
        return new VeinShape(veinSize, x0, x1, y0, y1, z0, z1, xStart, yStart, zStart, sizeXZ,
                sizeY, maxRadius, spreadXY);
    }

    /**
     * The nodes of one vein: {@code OreFeature#doPlace:87-118} — {@code size} samples then the
     * "swallowed sphere" elimination pass.
     *
     * <p>Consumes exactly {@code shape.size()} {@code nextDouble()} draws and nothing else.
     *
     * @return an immutable list of exactly {@code size} nodes, dead ones marked with a negative radius
     */
    public static List<Node> nodes(VeinShape shape, RandomSource random) {
        int size = shape.size();
        double x0 = shape.x0();
        double x1 = shape.x1();
        double y0 = shape.y0();
        double y1 = shape.y1();
        double z0 = shape.z0();
        double z1 = shape.z1();

        double[] data = new double[size * 4];
        for (int i = 0; i < size; i++) {
            float step = (float) i / size;
            double xx = Mth.lerp(step, x0, x1);
            double yy = Mth.lerp(step, y0, y1);
            double zz = Mth.lerp(step, z0, z1);
            double ss = random.nextDouble() * size / 16.0;
            // Vanilla: `(Mth.sin((float) Math.PI * step) + 1.0F)` is float arithmetic, the
            // multiplication by the double `ss` then widens to double.
            float sine = Mth.sin((float) Math.PI * step);
            double r = ((double) (sine + 1.0F) * ss + 1.0) / 2.0;
            data[i * 4] = xx;
            data[i * 4 + 1] = yy;
            data[i * 4 + 2] = zz;
            data[i * 4 + 3] = r;
        }

        // OreFeature#doPlace:100-118, verbatim: the smaller sphere of an overlapping pair is removed
        // when the radius difference exceeds the centre distance.
        for (int i1 = 0; i1 < size - 1; i1++) {
            if (data[i1 * 4 + 3] <= 0.0) {
                continue;
            }
            for (int i2 = i1 + 1; i2 < size; i2++) {
                if (data[i2 * 4 + 3] <= 0.0) {
                    continue;
                }
                double dx = data[i1 * 4] - data[i2 * 4];
                double dy = data[i1 * 4 + 1] - data[i2 * 4 + 1];
                double dz = data[i1 * 4 + 2] - data[i2 * 4 + 2];
                double dr = data[i1 * 4 + 3] - data[i2 * 4 + 3];
                if (dr * dr > dx * dx + dy * dy + dz * dz) {
                    if (dr > 0.0) {
                        data[i2 * 4 + 3] = -1.0;
                    } else {
                        data[i1 * 4 + 3] = -1.0;
                    }
                }
            }
        }

        List<Node> nodes = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            nodes.add(new Node(data[i * 4], data[i * 4 + 1], data[i * 4 + 2], data[i * 4 + 3]));
        }
        return List.copyOf(nodes);
    }

    /**
     * The blocks one vein covers: {@code OreFeature#doPlace:120-176} without the world dependent
     * skips.
     *
     * <p>Iteration order is vanilla's (node order, then x, y, z), which matters because the {@link BitSet}
     * de-duplication keeps the <b>first</b> node that reaches a block. Positions outside the world's
     * build height are <b>not</b> filtered here (a pure function has no level); the feature skips them
     * with {@code level.isOutsideBuildHeight(y)} before writing, which is observationally identical to
     * vanilla checking the same condition before it sets the {@link BitSet} bit.
     *
     * @return an immutable list of unique positions, in vanilla write order
     */
    public static List<BlockPos> rasterize(VeinShape shape, List<Node> nodes) {
        int sizeXZ = shape.sizeXZ();
        int sizeY = shape.sizeY();
        int xStart = shape.xStart();
        int yStart = shape.yStart();
        int zStart = shape.zStart();
        BitSet tested = new BitSet(sizeXZ * sizeY * sizeXZ);
        List<BlockPos> blocks = new ArrayList<>();
        for (Node node : nodes) {
            double r = node.radius();
            if (r < 0.0) {
                continue;
            }
            double xx = node.x();
            double yy = node.y();
            double zz = node.z();
            int xMin = Math.max(Mth.floor(xx - r), xStart);
            int yMin = Math.max(Mth.floor(yy - r), yStart);
            int zMin = Math.max(Mth.floor(zz - r), zStart);
            int xMax = Math.max(Mth.floor(xx + r), xMin);
            int yMax = Math.max(Mth.floor(yy + r), yMin);
            int zMax = Math.max(Mth.floor(zz + r), zMin);
            for (int x = xMin; x <= xMax; x++) {
                double xd = (x + 0.5 - xx) / r;
                if (xd * xd >= 1.0) {
                    continue;
                }
                for (int y = yMin; y <= yMax; y++) {
                    double yd = (y + 0.5 - yy) / r;
                    if (xd * xd + yd * yd >= 1.0) {
                        continue;
                    }
                    for (int z = zMin; z <= zMax; z++) {
                        double zd = (z + 0.5 - zz) / r;
                        if (xd * xd + yd * yd + zd * zd >= 1.0) {
                            continue;
                        }
                        int bitSetIndex = x - xStart + (y - yStart) * sizeXZ
                                + (z - zStart) * sizeXZ * sizeY;
                        if (tested.get(bitSetIndex)) {
                            continue;
                        }
                        tested.set(bitSetIndex);
                        blocks.add(new BlockPos(x, y, z));
                    }
                }
            }
        }
        return List.copyOf(blocks);
    }

    /**
     * The number of integer lattice points one node can contribute, i.e. a bound for
     * {@link #rasterize}.
     *
     * <p>Used by the tests: the union of the nodes can never contain more blocks than the sum of the
     * individual node lattices, so {@code blocks.size() <= Σ nodeLatticeVolume} must hold for every
     * seed. Computed with the same {@code floor(centre - r) .. floor(centre + r)} bounds and the same
     * centred block test as {@link #rasterize} (the vein-box clamp can only remove points, never add
     * them).
     */
    public static int nodeLatticeVolume(Node node) {
        double r = node.radius();
        if (!(r >= 0.0) || !Double.isFinite(r)) {
            return 0;
        }
        int count = 0;
        int xMin = Mth.floor(node.x() - r);
        int yMin = Mth.floor(node.y() - r);
        int zMin = Mth.floor(node.z() - r);
        int xMax = Mth.floor(node.x() + r);
        int yMax = Mth.floor(node.y() + r);
        int zMax = Mth.floor(node.z() + r);
        for (int x = xMin; x <= xMax; x++) {
            double xd = (x + 0.5 - node.x()) / r;
            if (xd * xd >= 1.0) {
                continue;
            }
            for (int y = yMin; y <= yMax; y++) {
                double yd = (y + 0.5 - node.y()) / r;
                if (xd * xd + yd * yd >= 1.0) {
                    continue;
                }
                for (int z = zMin; z <= zMax; z++) {
                    double zd = (z + 0.5 - node.z()) / r;
                    if (xd * xd + yd * yd + zd * zd < 1.0) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /** True when {@code pos} is inside {@code node}'s centred sphere (the vanilla raster test). */
    public static boolean contains(Node node, BlockPos pos) {
        double r = node.radius();
        if (!(r > 0.0)) {
            return false;
        }
        double xd = (pos.getX() + 0.5 - node.x()) / r;
        double yd = (pos.getY() + 0.5 - node.y()) / r;
        double zd = (pos.getZ() + 0.5 - node.z()) / r;
        return xd * xd + yd * yd + zd * zd < 1.0;
    }
}
