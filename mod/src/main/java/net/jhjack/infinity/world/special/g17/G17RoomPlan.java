package net.jhjack.infinity.world.special.g17;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * Layout of 20w14inf's {@code G17} — {@code /warp perfection} (the repeating cobblestone room).
 *
 * <h2>Original ({@code G17.Generator})</h2>
 * <pre>
 * void fillFromNoise(chunk) {
 *     for (x = 0..15) for (z = 0..15) for (y = 0..63)
 *         chunk.setBlockState(pos, COBBLESTONE, false);       // solid cobblestone to y = 63
 * }
 * void applyBiomeDecoration(region) {
 *     for (k = 0..15) {
 *         int x = 16 * chunkX + k;
 *         if (x % 10 != 0) continue;
 *         for (l = 0..15) {
 *             int z = 16 * chunkZ + l;
 *             if (z % 10 != 0) continue;
 *             box.placeInWorld(region, new BlockPos(x, 64, z), ...);   // 9x9.nbt
 *         }
 *     }
 * }
 * </pre>
 * {@code 9x9.nbt} is 10×5×10: cobblestone walls, a glass ceiling, four wall torches and an air
 * interior. Placed at {@code y = 64} it occupies {@code y 64..68}, so the walkable floor is the top of
 * the cobblestone fill at {@code y = 63} and the glass ceiling is at {@code y = 68} — exactly the
 * "floor Y=63, ceiling Y=68" of the research notes. The 10-block spacing makes neighbouring rooms
 * share their walls, i.e. an unbounded grid of identical rooms.
 *
 * <p>This class holds no Minecraft registry state; {@code G17RoomPlanTest} checks the grid, the fill
 * bounds and the floor/ceiling constants.
 */
public final class G17RoomPlan {

    /** {@code if (x % 10 == 0)}: rooms start on every 10th block. */
    public static final int SPACING = 10;

    /** {@code 9x9.nbt} size: 10 × 5 × 10. */
    public static final int SIZE_X = 10;
    public static final int SIZE_Y = 5;
    public static final int SIZE_Z = 10;

    /** The cobblestone fill: {@code for (k = 0; k &lt; 64; k++)}, i.e. y 0..63. */
    public static final int FILL_HEIGHT = 64;
    /** The topmost filled layer; also the walkable floor of every room. */
    public static final int FLOOR_Y = FILL_HEIGHT - 1;
    /** The placement y of {@code 9x9.nbt} ({@code new BlockPos(x, 64, z)}). */
    public static final int ROOM_Y = 64;
    /** {@code ROOM_Y + SIZE_Y - 1}: the glass ceiling layer. */
    public static final int CEILING_Y = ROOM_Y + SIZE_Y - 1;

    /** {@code G17.Generator#getSpawnHeight()} of the original. */
    public static final int SPAWN_HEIGHT = 30;

    private G17RoomPlan() {}

    /** True for {@code x % 10 == 0} (negative coordinates included, as in the original's {@code %}). */
    public static boolean isRoomColumn(int x) {
        return Math.floorMod(x, SPACING) == 0;
    }

    /** True when a room is placed at {@code (x, z)}. */
    public static boolean hasRoomAt(int x, int z) {
        return isRoomColumn(x) && isRoomColumn(z);
    }

    /**
     * The placement positions of one chunk, in the original's loop order (x outer, z inner).
     *
     * @param chunkX chunk x; the candidate columns are {@code 16 * chunkX .. 16 * chunkX + 15}
     * @param chunkZ chunk z
     */
    public static List<BlockPos> rooms(int chunkX, int chunkZ) {
        List<BlockPos> positions = new ArrayList<>(4);
        for (int dx = 0; dx < 16; dx++) {
            int x = chunkX * 16 + dx;
            if (!isRoomColumn(x)) {
                continue;
            }
            for (int dz = 0; dz < 16; dz++) {
                int z = chunkZ * 16 + dz;
                if (!isRoomColumn(z)) {
                    continue;
                }
                positions.add(new BlockPos(x, ROOM_Y, z));
            }
        }
        return List.copyOf(positions);
    }

    /** The room grid of a chunk spans at most 4 rooms ({@code x = 0, 10} × {@code z = 0, 10}). */
    public static int maxRoomsPerChunk() {
        return 4;
    }

    /** True when {@code y} is inside the cobblestone fill. */
    public static boolean isFilled(int y) {
        return y >= 0 && y < FILL_HEIGHT;
    }

    /** True when {@code y} is inside a placed room's template. */
    public static boolean isRoomLayer(int y) {
        return y >= ROOM_Y && y <= CEILING_Y;
    }

    /** The fill top used for {@code getBaseHeight} (the original returned 0; see the generator). */
    public static int baseHeight() {
        return FILL_HEIGHT;
    }

    @Override
    public String toString() {
        return "G17RoomPlan[spacing=" + SPACING + ", floor=" + FLOOR_Y + ", ceiling=" + CEILING_Y
                + ", fill=0.." + FLOOR_Y + "]";
    }
}
