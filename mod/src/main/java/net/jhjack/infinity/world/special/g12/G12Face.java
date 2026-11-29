package net.jhjack.infinity.world.special.g12;

import java.util.Random;

/**
 * The pure logic of 20w14inf's {@code G12} ({@code /warp brand}, id {@code 344885676}): a giant
 * creeper face made of randomly coloured blocks.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * // G12.Generator fields
 * PerlinSimplexNoise face       = new PerlinSimplexNoise(this.random, IntStream.rangeClosed(-5, 0));
 * PerlinSimplexNoise background = new PerlinSimplexNoise(this.random, IntStream.rangeClosed(-5, 0));
 *
 * // G12.Generator#placeFace(chunk, i, j) for (i, j) in {(0,0), (0,8), (8,0), (8,8)}  -> 8x8 cells
 * double d0 = (1.0 + face.getValue(       chunkPos.x, chunkPos.z, false)) * 16.0;
 * double d1 = (1.0 + background.getValue( chunkPos.x, chunkPos.z, false)) * 16.0;
 * this.random.setBaseChunkSeed(2 * chunkPos.x + i, 2 * chunkPos.z + j);
 * Block[] family = Util.randomObject(this.random, ColoredBlocks.COLORED_BLOCKS);
 * BlockState faceBlock = Util.randomObject(this.random, family).defaultBlockState();
 * BlockState ground    = Util.randomObject(this.random, family).defaultBlockState();
 * for (k = 0..7) for (l = 0..7) {
 *     boolean isFace = G12.FACE[k * 8 + l];
 *     BlockState state = isFace ? faceBlock : ground;
 *     double height = isFace ? d0 : d1;
 *     for (y = 1; y &lt; height; y++) setBlockState(k + i, y, l + j, state);
 * }
 * </pre>
 *
 * <p>So each <b>8×8×height</b> cell is a solid pillar of one dyed block family, either a "face"
 * pixel ({@link #FACE_BITS}) whose height comes from the first noise field, or a background pixel
 * whose height comes from the second. Face and background use two different colours of that family,
 * and a whole cell shares one height.
 *
 * <h2>Port notes</h2>
 * <ul>
 *   <li>{@link #FACE_BITS} is the original {@code G12.FACE[64]} literal ({@code G12.java:28-93})
 *       packed with {@code index = k * 8 + l} (k = x offset, l = z offset), the same index the
 *       original uses. It renders as the creeper face (eyes, mouth, two fangs).</li>
 *   <li>The noise fields and the per-cell RNG are reproduced structurally (two six-octave simplex
 *       stacks and {@code setBaseChunkSeed}'s multiplier), but 26.3's {@code SimplexNoise} consumes a
 *       {@code RandomSource} differently than 1.16's {@code SimplexNoise(Random)}, so the absolute
 *       heights are not bit-identical. See {@code G12Generator}.</li>
 *   <li>The original loops {@code for (y = 1; y < height; y++)} with a {@code double} height, so the
 *       fill is {@code y in 1..ceil(height)-1}; {@link #fills(int, double)} keeps that exact
 *       comparison instead of truncating.</li>
 * </ul>
 */
public final class G12Face {

    /** One cell is 8×8 blocks in XZ ({@code for (k = 0; k < 8; k++) for (l = 0; l < 8; l++)}). */
    public static final int CELL_BLOCKS = 8;
    /** Two cells per chunk axis, i.e. four per chunk. */
    public static final int CELLS_PER_CHUNK = 2;
    /** {@code (1.0 + noise) * 16.0}: the tallest possible pillar is 32 blocks. */
    public static final double HEIGHT_FACTOR = 16.0;
    /** {@code for (int y = 1; ...)}: the floor layer y=0 stays air. */
    public static final int MIN_FILL_Y = 1;
    /** {@code d in (0, 32]} for a clamped noise value, so the face lives in Y 1..31. */
    public static final int MAX_HEIGHT = (int) (2.0 * HEIGHT_FACTOR);
    /** The noise range the port clamps to, so the documented Y 0..31 always holds. */
    public static final double NOISE_MIN = -1.0;
    public static final double NOISE_MAX = 1.0;

    /** {@code ColoredBlocks.COLORED_BLOCKS.length}. */
    public static final int FAMILY_COUNT = 8;
    /** {@code family.length}: the sixteen dye colours. */
    public static final int COLOUR_COUNT = 16;

    /** 1.16 {@code WorldgenRandom#setBaseChunkSeed}: {@code x * 341873128712 + z * 132897987541}. */
    public static final long CHUNK_SEED_X = 341873128712L;
    public static final long CHUNK_SEED_Z = 132897987541L;

    /**
     * The original {@code G12.FACE[64]} booleans, packed as {@code bit (k * 8 + l)}.
     *
     * <p>Rendered as a grid (rows = k = x, columns = l = z) it is the creeper face:
     * <pre>
     * ........
     * .##..##.
     * .##..##.
     * ...##...
     * ...##...
     * ..####..
     * ..#..#..
     * ........
     * </pre>
     */
    public static final long FACE_BITS = 0x00243C1818666600L;

    private G12Face() {}

    /** True when {@code (k, l)} is a face pixel ({@code G12.FACE[k * 8 + l]}). */
    public static boolean isFacePixel(int k, int l) {
        if (k < 0 || k >= CELL_BLOCKS || l < 0 || l >= CELL_BLOCKS) {
            return false;
        }
        return ((FACE_BITS >>> (k * CELL_BLOCKS + l)) & 1L) != 0L;
    }

    /** Number of face pixels of the mask (18 in the original). */
    public static int facePixelCount() {
        return Long.bitCount(FACE_BITS);
    }

    /** The noise value clamped into {@link #NOISE_MIN}..{@link #NOISE_MAX}. */
    public static double clampNoise(double noise) {
        if (Double.isNaN(noise)) {
            return 0.0;
        }
        return Math.max(NOISE_MIN, Math.min(NOISE_MAX, noise));
    }

    /** {@code (1.0 + clamp(noise)) * 16.0}: the pillar height of a cell (0..32). */
    public static double columnHeight(double noise) {
        return (1.0 + clampNoise(noise)) * HEIGHT_FACTOR;
    }

    /** The original fill test: {@code for (int y = 1; y < height; y++)}. */
    public static boolean fills(int y, double height) {
        return y >= MIN_FILL_Y && y < height;
    }

    /** The per-cell RNG seed: {@code setBaseChunkSeed(cellX, cellZ)}. */
    public static long cellSeed(int cellX, int cellZ) {
        return cellX * CHUNK_SEED_X + cellZ * CHUNK_SEED_Z;
    }

    /**
     * One 8×8 cell: its block family, the two colours and the two pillar heights.
     *
     * @param family        index into {@code ColoredBlocks.GROUPS} (0..7)
     * @param faceColour    colour index (0..15) of the face pixels
     * @param groundColour  colour index (0..15) of the background pixels
     * @param faceHeight    pillar height of a face pixel {@code (k, l)} with {@link #isFacePixel}
     * @param groundHeight  pillar height of a background pixel
     */
    public record Cell(int family, int faceColour, int groundColour,
                       double faceHeight, double groundHeight) {

        /** The pillar height at this pixel. */
        public double heightAt(boolean face) {
            return face ? faceHeight : groundHeight;
        }

        /** The colour index at this pixel. */
        public int colourAt(boolean face) {
            return face ? faceColour : groundColour;
        }
    }

    /**
     * The cell at {@code (cellX, cellZ)}.
     *
     * <p>The draw order is the original's: one {@code nextInt(8)} for the family, then one
     * {@code nextInt(16)} for the face block and one for the background block.
     *
     * @param faceNoise   {@code face.getValue(chunkX, chunkZ, false)}
     * @param groundNoise {@code background.getValue(chunkX, chunkZ, false)}
     */
    public static Cell cell(int cellX, int cellZ, double faceNoise, double groundNoise) {
        Random random = new Random(cellSeed(cellX, cellZ));
        int family = random.nextInt(FAMILY_COUNT);
        int faceColour = random.nextInt(COLOUR_COUNT);
        int groundColour = random.nextInt(COLOUR_COUNT);
        return new Cell(family, faceColour, groundColour,
                columnHeight(faceNoise), columnHeight(groundNoise));
    }

    /** The highest Y a cell can reach (exclusive): 32. */
    public static int topExclusive() {
        return MAX_HEIGHT;
    }
}
