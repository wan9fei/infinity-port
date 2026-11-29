package net.jhjack.infinity.portal;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.content.InfinityPortalBlock;
import net.jhjack.infinity.content.InfinityPortalEntity;
import net.jhjack.infinity.content.ModBlocks;
import net.jhjack.infinity.core.DimHash;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.server.network.Filterable;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;

/**
 * The book-to-dimension core shared by {@code NetherPortalBlock#entityInside} (via
 * {@code PortalBlockMixin}) and {@link InfinityPortalBlock}.
 *
 * <h2>Original semantics (20w14✗, source-confirmed)</h2>
 * <pre>
 * pages.stream().map(Component::getString).collect(joining("\n"))
 * text.isEmpty() -&gt; do nothing
 * id = DimHash.getHash(text)
 * four-neighbour BFS in the portal plane, replace every block of the *same portal block* and
 * *same axis* with NEITHER_PORTAL, write the id into each new block entity, remove the book
 * </pre>
 *
 * <p>The pure helpers ({@link #joinPageTexts(List)} and {@link #collectPlane}) deliberately use no
 * Minecraft runtime types so they can be unit-tested on a bare JVM.
 */
public final class PortalLogic {

    /** Guard against a malformed / gigantic portal eating the server tick. */
    public static final int MAX_PORTAL_BLOCKS = 512;

    private PortalLogic() {}

    // ---------------------------------------------------------------------------------------
    // Book text
    // ---------------------------------------------------------------------------------------

    /** True for the two item types the original consumed. */
    public static boolean isBook(ItemStack stack) {
        return stack.is(Items.WRITTEN_BOOK) || stack.is(Items.WRITABLE_BOOK);
    }

    /**
     * The raw page text of a Written Book / Book and Quill, joined with {@code "\n"} exactly like
     * {@code Collectors.joining("\n")} in 20w14.
     *
     * <p>An empty page list gives {@code ""} (no conversion); two blank pages still give
     * {@code "\n"}, which is a non-empty string and therefore valid input, matching the original.
     */
    public static String joinPages(ItemStack stack) {
        WrittenBookContent written = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (written != null) {
            List<String> pages = new ArrayList<>(written.pages().size());
            for (Filterable<Component> page : written.pages()) {
                pages.add(page.raw().getString());
            }
            return joinPageTexts(pages);
        }
        WritableBookContent writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (writable != null) {
            List<String> pages = new ArrayList<>(writable.pages().size());
            for (Filterable<String> page : writable.pages()) {
                pages.add(page.raw());
            }
            return joinPageTexts(pages);
        }
        return "";
    }

    /** Pure version of {@link #joinPages(ItemStack)} for unit tests. */
    public static String joinPageTexts(List<String> pages) {
        if (pages == null || pages.isEmpty()) {
            return "";
        }
        return String.join("\n", pages);
    }

    /**
     * Book entity handler shared by the Nether Portal mixin and the Funky Portal block.
     *
     * @return true when the book was consumed and the portal was rewritten
     */
    public static boolean tryConvert(ItemEntity item, ServerLevel level, BlockPos pos,
                                     BlockState sourceState) {
        ItemStack stack = item.getItem();
        if (!isBook(stack)) {
            return false;
        }
        String text = joinPages(stack);
        if (text.isEmpty()) {
            return false;
        }
        int id = DimHash.hash(text);
        int blocks = floodFill(level, pos, sourceState, id);
        item.discard();
        InfinityMod.LOGGER.info("[portal] book text='{}' -> id={} ({} block(s) converted at {})",
                text, id, blocks, pos);
        return true;
    }

    // ---------------------------------------------------------------------------------------
    // Flood fill
    // ---------------------------------------------------------------------------------------

    /**
     * Replaces the connected portal plane with Funky Portal blocks carrying {@code id}.
     *
     * <p>Only blocks of the same block type as {@code sourceState} (the Nether Portal when called
     * from the mixin) and the same {@code AXIS} are replaced, so a book thrown into one portal can
     * never leak into a differently oriented one next to it.
     *
     * <p>{@code UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE} (18) is the flag the original used: neighbours
     * are notified but their shape is not re-evaluated, otherwise the first replaced block would
     * make {@code NetherPortalBlock#updateShape} turn the rest of the frame into air before the BFS
     * reaches it.
     *
     * @return number of block positions written (or refreshed, when already Funky Portal)
     */
    public static int floodFill(ServerLevel level, BlockPos origin, BlockState sourceState, int id) {
        EnumProperty<Direction.Axis> axisProperty = BlockStateProperties.HORIZONTAL_AXIS;
        if (!sourceState.hasProperty(axisProperty)) {
            return 0;
        }
        Direction.Axis axis = sourceState.getValue(axisProperty);
        Block sourceBlock = sourceState.getBlock();
        if (sourceBlock != Blocks.NETHER_PORTAL && sourceBlock != ModBlocks.NEITHER_PORTAL) {
            return 0;
        }

        List<int[]> plane = collectPlane(MAX_PORTAL_BLOCKS, axis == Direction.Axis.X, offset -> {
            BlockState state = level.getBlockState(
                    origin.offset(offset[0], offset[1], offset[2]));
            return state.getBlock() == sourceBlock
                    && state.hasProperty(axisProperty)
                    && state.getValue(axisProperty) == axis;
        });

        BlockState target = ModBlocks.NEITHER_PORTAL.defaultBlockState()
                .setValue(InfinityPortalBlock.AXIS, axis);
        int changed = 0;
        for (int[] offset : plane) {
            BlockPos pos = origin.offset(offset[0], offset[1], offset[2]);
            if (level.getBlockState(pos) != target) {
                level.setBlock(pos, target, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof InfinityPortalEntity portal) {
                portal.setDimensionId(id);
            }
            changed++;
        }
        return changed;
    }

    /**
     * Four-neighbour breadth-first search inside one portal plane.
     *
     * @param limit maximum number of positions to collect (including the origin)
     * @param xAxis true for {@code axis=x} portals (plane X/Y), false for {@code axis=z} (plane Z/Y)
     * @param exists predicate on the absolute offsets {@code {dx, dy, dz}}
     * @return the reachable in-plane offsets, origin first, at most {@code limit} entries
     */
    public static List<int[]> collectPlane(int limit, boolean xAxis, Predicate<int[]> exists) {
        List<int[]> result = new ArrayList<>(Math.min(limit, 64));
        if (limit <= 0 || !exists.test(new int[] {0, 0, 0})) {
            return result;
        }

        int[][] steps = xAxis
                ? new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}}
                : new int[][] {{0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

        Set<Long> visited = new HashSet<>();
        List<int[]> queue = new ArrayList<>();
        queue.add(new int[] {0, 0, 0});
        visited.add(key(0, 0, 0));

        for (int head = 0; head < queue.size() && result.size() < limit; head++) {
            int[] current = queue.get(head);
            result.add(current);
            if (result.size() >= limit) {
                break;
            }
            for (int[] step : steps) {
                int dx = current[0] + step[0];
                int dy = current[1] + step[1];
                int dz = current[2] + step[2];
                if (!visited.add(key(dx, dy, dz))) {
                    continue;
                }
                if (exists.test(new int[] {dx, dy, dz})) {
                    queue.add(new int[] {dx, dy, dz});
                }
            }
        }
        return result;
    }

    /** Offsets stay within a few hundred blocks, so 21 bits per axis are plenty. */
    private static long key(int x, int y, int z) {
        return ((long) (x + (1 << 20)) << 42)
                | ((long) (y + (1 << 20)) << 21)
                | (long) (z + (1 << 20));
    }
}
