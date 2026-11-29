package net.jhjack.infinity.world.special.g22;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * Layout of 20w14inf's {@code G22} — {@code /warp isolation} (Bob's house).
 *
 * <h2>Original ({@code G22.Generator})</h2>
 * <pre>
 * void fillFromNoise(chunk) {
 *     for (x = 0..15) for (z = 0..15) for (y = 0..63)
 *         chunk.setBlockState(pos, DIRT, false);      // a flat dirt plain to y = 63
 * }
 * void applyBiomeDecoration(region) {
 *     if (region.getCenterX() == 0 &amp;&amp; region.getCenterZ() == 0)
 *         house_of_bob.placeInWorld(region, new BlockPos(0, 60, 0), ...);
 * }
 * </pre>
 * The template is 11×14×12 and contains the whole scene, so nothing has to be spawned by hand:
 *
 * <ul>
 *   <li>the house itself (oak planks/logs, cobblestone, glass pane, door, torches, jukebox, bed);</li>
 *   <li>the basement: 10 {@code book_box} blocks and 3 <b>empty</b> trapped chests;</li>
 *   <li>the two hidden chests with rotten flesh, bones and the named iron sword
 *       {@code Stabby McStabface};</li>
 *   <li>villager {@code Bob} (jungle) and the three wolves {@code Bob's dog} /
 *       {@code Bob's Other Dog} / {@code ... their cousin Jim} (collar colours 11/14/13);</li>
 *   <li>an item frame holding {@code infinity:fine_item} above the bed, and a {@code kebab}
 *       painting;</li>
 *   <li>the signs {@code GO AWAY!} and {@code INGEN REKLAM TACK!}.</li>
 * </ul>
 *
 * <p>With the origin at {@code (0, 60, 0)} the basement chests are at world {@code (3, 60, 3)} /
 * {@code (3, 60, 4)}, the three empty trapped chests at {@code (6, 61, 4..6)}, the bed at
 * {@code (6, 68, 2..3)}, the item frame at {@code (6, 69, 2)}, Bob at {@code (8, 64, 2)} and the
 * wolves at {@code (6..8, 64, 8)}.
 *
 * <p>No Minecraft registry state: {@code G22HousePlanTest} checks the origin, the fill bounds, the
 * chest/entity coordinates and the "3 empty + 2 hidden chests" layout.
 */
public final class G22HousePlan {

    /** The dirt plain: {@code for (k = 0; k &lt; 64; k++)}, i.e. y 0..63. */
    public static final int FILL_HEIGHT = 64;
    /** The topmost dirt layer (the house's ground floor sits here). */
    public static final int FILL_TOP = FILL_HEIGHT - 1;

    /** {@code new BlockPos(0, 60, 0)}: the house origin. */
    public static final int HOUSE_X = 0;
    public static final int HOUSE_Y = 60;
    public static final int HOUSE_Z = 0;

    /** {@code house_of_bob.nbt} {@code size}: 11 × 14 × 12. */
    public static final int SIZE_X = 11;
    public static final int SIZE_Y = 14;
    public static final int SIZE_Z = 12;

    /** The only chunk that places the house ({@code region.getCenterX() == 0}). */
    public static final int HOUSE_CHUNK_X = 0;
    public static final int HOUSE_CHUNK_Z = 0;

    /** {@code G22.Generator#getSpawnHeight()} of the original. */
    public static final int SPAWN_HEIGHT = 30;

    /** The two hidden basement chests, template-relative (rotten flesh / bones / Stabby McStabface). */
    public static final int[][] HIDDEN_CHESTS = {{3, 0, 3}, {3, 0, 4}};

    /** The three empty trapped chests of the basement, template-relative. */
    public static final int[][] EMPTY_CHESTS = {{6, 1, 4}, {6, 1, 5}, {6, 1, 6}};

    /** The bed (head and foot), template-relative; the item frame hangs above it. */
    public static final int[][] BED = {{6, 8, 2}, {6, 8, 3}};

    /** The item frame with {@code infinity:fine_item}, template-relative (entity position). */
    public static final int[] ITEM_FRAME = {6, 9, 2};

    /** Villager {@code Bob}, template-relative. */
    public static final int[] VILLAGER = {8, 4, 2};

    /** The three wolves, template-relative. */
    public static final int[][] WOLVES = {{6, 4, 8}, {7, 4, 8}, {8, 4, 8}};

    /** The {@code GO AWAY!} sign, template-relative. */
    public static final int[] SIGN_GO_AWAY = {0, 5, 1};
    /** The {@code INGEN REKLAM TACK!} sign, template-relative. */
    public static final int[] SIGN_INGEN_REKLAM = {0, 5, 9};

    /** Number of {@code book_box} blocks in the basement (5 at template y=1, 5 at y=2). */
    public static final int BOOK_BOXES = 10;

    private G22HousePlan() {}

    /** True for the one chunk that places the house: {@code (0, 0)}. */
    public static boolean isHouseChunk(int chunkX, int chunkZ) {
        return chunkX == HOUSE_CHUNK_X && chunkZ == HOUSE_CHUNK_Z;
    }

    /** The house origin (a fresh position). */
    public static BlockPos houseOrigin() {
        return new BlockPos(HOUSE_X, HOUSE_Y, HOUSE_Z);
    }

    /** The world position of a template-relative block. */
    public static BlockPos world(int localX, int localY, int localZ) {
        return new BlockPos(HOUSE_X + localX, HOUSE_Y + localY, HOUSE_Z + localZ);
    }

    /** The two hidden chests as world positions. */
    public static List<BlockPos> hiddenChests() {
        return toWorld(HIDDEN_CHESTS);
    }

    /** The three empty trapped chests as world positions. */
    public static List<BlockPos> emptyChests() {
        return toWorld(EMPTY_CHESTS);
    }

    /** The bed as world positions (head, foot). */
    public static List<BlockPos> bed() {
        return toWorld(BED);
    }

    /** The item frame position (the block the entity hangs in front of). */
    public static BlockPos itemFrame() {
        return world(ITEM_FRAME[0], ITEM_FRAME[1], ITEM_FRAME[2]);
    }

    /** Villager Bob's position. */
    public static BlockPos villager() {
        return world(VILLAGER[0], VILLAGER[1], VILLAGER[2]);
    }

    /** The three wolves' positions. */
    public static List<BlockPos> wolves() {
        return toWorld(WOLVES);
    }

    /** The {@code GO AWAY!} sign position. */
    public static BlockPos signGoAway() {
        return world(SIGN_GO_AWAY[0], SIGN_GO_AWAY[1], SIGN_GO_AWAY[2]);
    }

    /** The {@code INGEN REKLAM TACK!} sign position. */
    public static BlockPos signIngenReklam() {
        return world(SIGN_INGEN_REKLAM[0], SIGN_INGEN_REKLAM[1], SIGN_INGEN_REKLAM[2]);
    }

    /** True when {@code y} is inside the dirt fill. */
    public static boolean isFilled(int y) {
        return y >= 0 && y < FILL_HEIGHT;
    }

    /** True when {@code x}/{@code z} are inside the placed house's footprint. */
    public static boolean coversX(int x) {
        return x >= HOUSE_X && x < HOUSE_X + SIZE_X;
    }

    /** True when {@code z} is inside the placed house's footprint. */
    public static boolean coversZ(int z) {
        return z >= HOUSE_Z && z < HOUSE_Z + SIZE_Z;
    }

    /** The fill top used for {@code getBaseHeight} (the original returned 0; see the generator). */
    public static int baseHeight() {
        return FILL_HEIGHT;
    }

    private static List<BlockPos> toWorld(int[][] locals) {
        List<BlockPos> out = new ArrayList<>(locals.length);
        for (int[] local : locals) {
            out.add(world(local[0], local[1], local[2]));
        }
        return List.copyOf(out);
    }

    @Override
    public String toString() {
        return "G22HousePlan[origin=(" + HOUSE_X + "," + HOUSE_Y + "," + HOUSE_Z + "), size="
                + SIZE_X + "x" + SIZE_Y + "x" + SIZE_Z + ", bookBoxes=" + BOOK_BOXES
                + ", fill=0.." + FILL_TOP + "]";
    }
}
