package net.jhjack.infinity.world.special.g32;

import java.util.BitSet;
import net.minecraft.util.RandomSource;

/**
 * The pure tunnel geometry of 20w14inf's {@code G32} ({@code /warp tunnels}): a sea-lantern world
 * with a 6³ chamber in the middle of every 16³ section and 4 × 4 × 10 tunnels to the six neighbours.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * static {                                     // the six tunnel prisms and the chamber
 *     for (int i = 6; i &lt; 10; i++)
 *         for (int j = 6; j &lt; 10; j++)
 *             for (int k = 0; k &lt;= 8; k++) {
 *                 TUNNEL_N.set(pos(i, j, k));
 *                 TUNNEL_S.set(pos(i, j, 15 - k));
 *                 TUNNEL_W.set(pos(k, j, i));
 *                 TUNNEL_E.set(pos(15 - k, j, i));
 *                 TUNNEL_U.set(pos(i, 15 - k, j));
 *                 TUNNEL_D.set(pos(i, k, j));
 *             }
 *     for (int l = 5; l &lt; 11; l++) for (i1 = 5; i1 &lt; 11; i1++) for (j1 = 5; j1 &lt; 11; j1++)
 *         CHAMBER.set(pos(l, i1, j1));
 * }
 * static int sectionPosToInt(int i, int j, int k) { return i &lt;&lt; 8 | j &lt;&lt; 4 | k; }
 * </pre>
 *
 * <p>Per section {@code i} (0..15, one 16³ cube of a chunk) the original ORs in the tunnel mask of
 * each neighbour that "connects", decided by
 * {@code appendSide(random, x, y, z, mask, bitset)}:
 *
 * <pre>
 * if (y &lt; 0) return mask;                          // below the world: no connection
 * random.setBaseChunkSeed(x, z);                   // 1.16 WorldgenRandom
 * random.setBaseChunkSeed(random.nextInt(), y);
 * return random.nextBoolean() ? mask | bitset : mask;
 * </pre>
 *
 * with {@code x/z/y} being {@code 2*chunkX / 2*chunkZ / 2*sectionIndex}, so the connection between two
 * neighbouring sections is drawn from the same pair on both sides. If the section centre
 * {@code (8, 8, 8)} ends up open, the 6³ chamber is added as well; otherwise the section is solid
 * sea lanterns. Blocks <b>outside</b> the open mask are the ones the generator fills.
 *
 * <p>{@link #sectionMask(int, int, int)} ports that logic exactly, replacing
 * {@code WorldgenRandom.setBaseChunkSeed} by its one-line definition
 * ({@code seed = x*341873128712 + z*132897987541}) and 1.16's {@code java.util.Random} stream by
 * {@code RandomSource.create(seed)} (a {@code LegacyRandomSource}, i.e. the same LCG).
 */
public final class TunnelMask {

    /** One section is 16³ blocks. */
    public static final int SIZE = 16;
    /** {@code SIZE³}. */
    public static final int VOLUME = SIZE * SIZE * SIZE;
    /** Number of sections a 256-high chunk has ({@code for (int i = 0; i < 16; i++)}). */
    public static final int SECTIONS = 16;

    /** {@code CHAMBER}: 6³ in the middle of a section. */
    public static final int CHAMBER_MIN = 5;
    public static final int CHAMBER_MAX = 10;

    /**
     * The section the dimension spawns in: section 6 of chunk (0, 0) draws the E/W/S connections, so
     * its chamber is carved (section 14 of the same chunk draws nothing and stays solid).
     */
    public static final int SPAWN_SECTION = 6;
    /** First chamber layer of {@link #SPAWN_SECTION} ({@code 6 * 16 + 5 = 101}). */
    public static final int SPAWN_Y = SPAWN_SECTION * SIZE + CHAMBER_MIN;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    private static final BitSet TUNNEL_N = new BitSet(VOLUME);
    private static final BitSet TUNNEL_S = new BitSet(VOLUME);
    private static final BitSet TUNNEL_W = new BitSet(VOLUME);
    private static final BitSet TUNNEL_E = new BitSet(VOLUME);
    private static final BitSet TUNNEL_U = new BitSet(VOLUME);
    private static final BitSet TUNNEL_D = new BitSet(VOLUME);
    private static final BitSet CHAMBER = new BitSet(VOLUME);

    static {
        for (int i = 6; i < 10; i++) {
            for (int j = 6; j < 10; j++) {
                for (int k = 0; k <= 8; k++) {
                    TUNNEL_N.set(index(i, j, k));
                    TUNNEL_S.set(index(i, j, 15 - k));
                    TUNNEL_W.set(index(k, j, i));
                    TUNNEL_E.set(index(15 - k, j, i));
                    TUNNEL_U.set(index(i, 15 - k, j));
                    TUNNEL_D.set(index(i, k, j));
                }
            }
        }
        for (int x = CHAMBER_MIN; x < CHAMBER_MAX + 1; x++) {
            for (int y = CHAMBER_MIN; y < CHAMBER_MAX + 1; y++) {
                for (int z = CHAMBER_MIN; z < CHAMBER_MAX + 1; z++) {
                    CHAMBER.set(index(x, y, z));
                }
            }
        }
    }

    private TunnelMask() {}

    /** {@code sectionPosToInt(i, j, k) = i << 8 | j << 4 | k} (x, y, z order). */
    public static int index(int x, int y, int z) {
        return x << 8 | y << 4 | z;
    }

    /** {@code TUNNEL_N}: the north (−Z) prism (x 6..9, y 6..9, z 0..8). */
    public static boolean north(int x, int y, int z) {
        return TUNNEL_N.get(index(x, y, z));
    }

    /** {@code TUNNEL_S}: the south (+Z) prism. */
    public static boolean south(int x, int y, int z) {
        return TUNNEL_S.get(index(x, y, z));
    }

    /** {@code TUNNEL_W}: the west (−X) prism. */
    public static boolean west(int x, int y, int z) {
        return TUNNEL_W.get(index(x, y, z));
    }

    /** {@code TUNNEL_E}: the east (+X) prism. */
    public static boolean east(int x, int y, int z) {
        return TUNNEL_E.get(index(x, y, z));
    }

    /** {@code TUNNEL_U}: the up (+Y) prism. */
    public static boolean up(int x, int y, int z) {
        return TUNNEL_U.get(index(x, y, z));
    }

    /** {@code TUNNEL_D}: the down (−Y) prism. */
    public static boolean down(int x, int y, int z) {
        return TUNNEL_D.get(index(x, y, z));
    }

    /** {@code CHAMBER}: the 6³ node of a section. */
    public static boolean chamber(int x, int y, int z) {
        return CHAMBER.get(index(x, y, z));
    }

    /** 1.16 {@code WorldgenRandom#setBaseChunkSeed(int, int)}. */
    public static long baseSeed(int x, int z) {
        return (long) x * CHUNK_SEED_X + (long) z * CHUNK_SEED_Z;
    }

    /**
     * The open mask of one 16³ section.
     *
     * @param chunkX   the chunk's x
     * @param sectionY the section index along y (0 = blocks y 0..15)
     * @param chunkZ   the chunk's z
     * @return {@code true} = air (tunnel/chamber), {@code false} = sea lantern
     */
    public static boolean[] sectionMask(int chunkX, int sectionY, int chunkZ) {
        boolean[] mask = new boolean[VOLUME];
        int j = 2 * chunkX;
        int k = 2 * sectionY;
        int l = 2 * chunkZ;
        RandomSource random = RandomSource.create(0L);

        appendSide(random, j + 1, k, l, mask, TUNNEL_E);
        appendSide(random, j - 1, k, l, mask, TUNNEL_W);
        appendSide(random, j, k, l + 1, mask, TUNNEL_S);
        appendSide(random, j, k, l - 1, mask, TUNNEL_N);
        appendSide(random, j, k + 1, l, mask, TUNNEL_U);
        appendSide(random, j, k - 1, l, mask, TUNNEL_D);

        if (mask[index(8, 8, 8)]) {
            or(mask, CHAMBER);
        }
        return mask;
    }

    /** The exact {@code G32.Generator#appendSide} of the original. */
    private static void appendSide(RandomSource random, int x, int y, int z, boolean[] mask,
                                   BitSet bitset) {
        if (y < 0) {
            return;
        }
        random.setSeed(baseSeed(x, z));
        random.setSeed(baseSeed(random.nextInt(), y));
        if (random.nextBoolean()) {
            or(mask, bitset);
        }
    }

    private static void or(boolean[] mask, BitSet bitset) {
        for (int bit = bitset.nextSetBit(0); bit >= 0; bit = bitset.nextSetBit(bit + 1)) {
            mask[bit] = true;
        }
    }

    /** {@code !pred.test(sectionPosToInt(x, y, z))}: the generator writes a sea lantern here. */
    public static boolean isLantern(boolean[] mask, int x, int y, int z) {
        return !mask[index(x, y, z)];
    }

    /** How many of the 4096 blocks of the section the generator writes (diagnostics / tests). */
    public static int lanternCount(boolean[] mask) {
        int open = 0;
        for (boolean value : mask) {
            if (value) {
                open++;
            }
        }
        return VOLUME - open;
    }
}
