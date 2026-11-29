package net.jhjack.infinity.world.special.g13;

/**
 * Geometry and constants of 20w14inf's {@code G13} — {@code /warp llama}
 * (id {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G13}), as pure Java.
 *
 * <h2>Original (1.16, deobfuscated {@code G13.Generator})</h2>
 * <pre>
 * fillFromNoise(..)        : the whole 0..255 column of every chunk becomes BEDROCK
 * applyBiomeDecoration(..) : the {@code llama} structure template is placed at
 *                            (16 * chunkX + 8, 64, 16 * chunkZ + 8) — one room per chunk
 * getSpawnHeight()         : 30
 * createStructures(..)     : eagerly loads the {@code llama} template
 * </pre>
 * So the world is a solid bedrock matrix with one identical 8x5x10 "peace room" carved out of every
 * chunk, the rooms separated by several layers of bedrock. The template
 * ({@code data/infinity/structure/llama.nbt}, 8x5x10, data version 2519) already contains the whole
 * room: quartz shell, light-blue concrete, glowstone, white carpet, birch fences, a llama wearing a
 * lime carpet, a {@code sunset} painting, the signs {@code RELAX!}/{@code ENJOY!}, a lit nether
 * portal (obsidian frame + {@code nether_portal} blocks) and, behind the wall, a chest holding the
 * written book <i>A Book</i> by <i>Developer</i> with the page <i>Nothing to solve</i>.
 *
 * <h2>Coordinates of the port</h2>
 * The template is 8 wide (x) and 10 deep (z) but the original origin is {@code x=8, z=8}, i.e. the
 * room's last two z rows stick out into the next chunk. 26.3 grades chunks through a write region
 * whose neighbours may still be written to, but a room that is partly owned by a chunk generated
 * later can be overwritten by that chunk's bedrock fill. The port therefore keeps the original
 * <b>x</b> offset and moves the <b>z</b> origin from 8 to {@link #ROOM_LOCAL_Z} = 6, so a room fits
 * inside a single 16x16 chunk: {@code x 8..15}, {@code z 6..15}. The bedrock gaps stay
 * {@link #GAP_X} blocks in x and {@link #GAP_Z} blocks in z, and every room stays identical.
 *
 * <p>The room's interior (see the template slices) is: quartz floor at {@code y = 64}, carpet and
 * furniture at {@code y = 65}, two blocks of air at {@code y = 66..67}, quartz ceiling at
 * {@code y = 68}. The arrival point is a standable air cell of the room at
 * {@code (10, 66, 11)} for chunk (0, 0).
 *
 * <p>No Minecraft types are imported: {@code G13RoomsTest} checks the constants, the chunk fit, and
 * — by reading the shipped {@code llama.nbt} — that the spawn cell really is air over carpet and
 * that the room contains the documented contents.
 */
public final class G13Rooms {

    /** Structure template id ({@code data/infinity/structure/llama.nbt}). */
    public static final String TEMPLATE_NAMESPACE = "infinity";
    public static final String TEMPLATE_PATH = "llama";

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height of this dimension. */
    public static final int GEN_DEPTH = 256;
    /** Last y of the original's full-height bedrock fill. */
    public static final int BEDROCK_MAX_Y = MIN_Y + GEN_DEPTH - 1;

    /** {@code new BlockPos(16 * i + 8, 64, 16 * j + 8)}: the template origin y. */
    public static final int ROOM_ORIGIN_Y = 64;
    /** Chunk-local x of the template origin (unchanged from the original). */
    public static final int ROOM_LOCAL_X = 8;
    /** Chunk-local z of the template origin (original 8, moved to 6 — see the class note). */
    public static final int ROOM_LOCAL_Z = 6;

    /** {@code size} of {@code llama.nbt}: {@code [8, 5, 10]}. */
    public static final int TEMPLATE_SIZE_X = 8;
    public static final int TEMPLATE_SIZE_Y = 5;
    public static final int TEMPLATE_SIZE_Z = 10;

    /** Bedrock gap between two neighbouring rooms along x. */
    public static final int GAP_X = 16 - TEMPLATE_SIZE_X;
    /** Bedrock gap between two neighbouring rooms along z. */
    public static final int GAP_Z = 16 - TEMPLATE_SIZE_Z;

    /** Chunk-local spawn cell (air, over the carpet row of the room). */
    public static final int SPAWN_LOCAL_X = 2;
    public static final int SPAWN_LOCAL_Y = 2;
    public static final int SPAWN_LOCAL_Z = 5;

    /** The original {@code getSpawnHeight()} (not used as the port's spawn, see the class note). */
    public static final int SPAWN_HEIGHT = 30;

    /** Blocks written per chunk by the full-height bedrock fill. */
    public static final int BEDROCK_BLOCKS_PER_CHUNK = 16 * 16 * GEN_DEPTH;

    private G13Rooms() {}

    /** World x of a room origin for a chunk ({@code 16 * chunkX + 8}). */
    public static int originX(int chunkX) {
        return chunkX * 16 + ROOM_LOCAL_X;
    }

    /** World z of a room origin for a chunk ({@code 16 * chunkZ + 6}). */
    public static int originZ(int chunkZ) {
        return chunkZ * 16 + ROOM_LOCAL_Z;
    }

    /** World x of the spawn cell (always in chunk (0, 0), where the port spawns). */
    public static int spawnX() {
        return originX(0) + SPAWN_LOCAL_X;
    }

    /** World y of the spawn cell (the room's first air layer). */
    public static int spawnY() {
        return ROOM_ORIGIN_Y + SPAWN_LOCAL_Y;
    }

    /** World z of the spawn cell. */
    public static int spawnZ() {
        return originZ(0) + SPAWN_LOCAL_Z;
    }

    /** True when a chunk-local coordinate is inside the room's footprint (x/z, any y). */
    public static boolean isInsideRoom(int chunkLocalX, int chunkLocalZ) {
        return chunkLocalX >= ROOM_LOCAL_X && chunkLocalX < ROOM_LOCAL_X + TEMPLATE_SIZE_X
                && chunkLocalZ >= ROOM_LOCAL_Z && chunkLocalZ < ROOM_LOCAL_Z + TEMPLATE_SIZE_Z;
    }

    /** True when the room fits inside one 16x16 chunk (the port's chunk-fit contract). */
    public static boolean fitsInOneChunk() {
        return ROOM_LOCAL_X >= 0 && ROOM_LOCAL_X + TEMPLATE_SIZE_X <= 16
                && ROOM_LOCAL_Z >= 0 && ROOM_LOCAL_Z + TEMPLATE_SIZE_Z <= 16;
    }

    /** True for y levels that the bedrock fill writes. */
    public static boolean isBedrockY(int y) {
        return y >= MIN_Y && y <= BEDROCK_MAX_Y;
    }

    /** True for the room's floor level (quartz/carpet rows start here). */
    public static boolean isRoomFloorY(int y) {
        return y >= ROOM_ORIGIN_Y && y < ROOM_ORIGIN_Y + TEMPLATE_SIZE_Y;
    }

    /** {@code "llama room 8x5x10 at (16*cx+8, 64, 16*cz+6)"}, for logs and the report. */
    public static String describe() {
        return "llama room " + TEMPLATE_SIZE_X + "x" + TEMPLATE_SIZE_Y + "x" + TEMPLATE_SIZE_Z
                + " at (16*cx+" + ROOM_LOCAL_X + ", " + ROOM_ORIGIN_Y + ", 16*cz+" + ROOM_LOCAL_Z
                + "), bedrock gaps " + GAP_X + "/" + GAP_Z;
    }
}
