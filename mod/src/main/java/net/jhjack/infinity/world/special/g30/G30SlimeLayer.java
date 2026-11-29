package net.jhjack.infinity.world.special.g30;

/**
 * The pure arithmetic of 20w14inf's {@code G30} ({@code /warp slime}, id {@code 1059552697}): the
 * ten-block slime layer that covers the whole overworld-shaped terrain.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G30.Generator extends OverworldLevelSource {
 *     void applyBiomeDecoration(WorldGenRegion region) {
 *         super.applyBiomeDecoration(region);                       // normal overworld decoration
 *         BlockState slime = Blocks.SLIME_BLOCK.defaultBlockState();
 *         for (int i = 0; i &lt; 16; i++) {
 *             for (int j = 0; j &lt; 16; j++) {
 *                 int x = region.getCenterX() * 16 + i;
 *                 int z = region.getCenterZ() * 16 + j;
 *                 int h = region.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
 *                 for (int k = 0; k &lt; 10; k++) {
 *                     region.setBlock(pos.set(x, h + k, z), slime, 4);
 *                 }
 *             }
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>{@code getHeight(MOTION_BLOCKING, x, z)} is the 1.16 "first air above the topmost motion-blocking
 * block", so the layer is <b>ten blocks starting one above the surface</b> - it does not replace the
 * grass block, and it also covers water and (motion-blocking) leaves. Because it runs
 * <i>after</i> {@code super.applyBiomeDecoration}, trees that were placed by the normal decoration are
 * buried under it as well.
 *
 * <p>{@link #THICKNESS} is the whole story: the y range of a column is
 * {@code [h, h + THICKNESS - 1]}. The helpers below keep that formula (and its world-bound clamping)
 * unit testable without a level.
 */
public final class G30SlimeLayer {

    /** {@code for (int k = 0; k < 10; k++)}: the 20w14 slime layer is ten blocks thick. */
    public static final int THICKNESS = 10;

    /** {@code region.getHeight(MOTION_BLOCKING, x, z)}: the first air y above the topmost blocking block. */
    public static final String HEIGHTMAP = "MOTION_BLOCKING";

    private G30SlimeLayer() {}

    /** The lowest slime y of a column whose motion-blocking height is {@code height}. */
    public static int bottomY(int height) {
        return height;
    }

    /** The highest slime y of a column whose motion-blocking height is {@code height}. */
    public static int topY(int height) {
        return height + THICKNESS - 1;
    }

    /** True when {@code y} of a column with motion-blocking height {@code height} is slime. */
    public static boolean covers(int height, int y) {
        return y >= bottomY(height) && y <= topY(height);
    }

    /** The number of slime layers of a column that fit into the inclusive world range. */
    public static int layersWithinWorld(int height, int minY, int maxY) {
        int bottom = Math.max(bottomY(height), minY);
        int top = Math.min(topY(height), maxY);
        return Math.max(0, top - bottom + 1);
    }
}
