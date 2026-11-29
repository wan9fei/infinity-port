package net.jhjack.infinity.content;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.InfinityConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * {@code infinity:book_box} — the 20w14infinity "Box of Infinite Books".
 *
 * <p>Right-clicking (with or without an item) drops a written book whose 16 pages are seeded by the
 * block's position and facing. The block itself is never consumed. The exact algorithm lives in
 * {@link BookBoxContent}; this class only maps Minecraft's {@link Direction} onto it and attaches
 * the result as a 26.3 {@code written_book_content} data component.
 *
 * <p>Reference: {@code BookBoxBlock.java:37-104} in the 1.16 snapshot.
 */
public class BookBoxBlock extends Block {

    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;

    public BookBoxBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    // ---------------------------------------------------------------------------------------
    // Interaction
    // ---------------------------------------------------------------------------------------

    /**
     * Right-click with an item in hand. The original {@code use} handled every hand; 26.3 splits the
     * two paths, so both delegate to the same logic. An item is never consumed, and returning
     * {@code SUCCESS} keeps block placement from happening (same as the original).
     */
    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                          BlockPos pos, Player player, InteractionHand hand,
                                          BlockHitResult hit) {
        return giveBook(state, level, pos, hit);
    }

    /** Right-click with an empty hand. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        return giveBook(state, level, pos, hit);
    }

    /**
     * Shared body of {@code useItemOn}/{@code useWithoutItem}: compute the position-seeded book and
     * pop it out on the clicked face. Called on both logical sides; {@link Block#popResource} is
     * server-only, so the client side just reports success (and plays the arm swing).
     */
    private static InteractionResult giveBook(BlockState state, Level level, BlockPos pos,
                                              BlockHitResult hit) {
        BookBoxContent.Facing facing = facing(state.getValue(FACING));
        int j = BookBoxContent.j(facing, pos.getX(), pos.getZ());
        // 20w14 only produced a book for 0 < j < 15 (the two outer columns of every chunk are dead).
        // That surprises players who place a box on a chunk edge, so the port is lenient by default
        // and -Dinfinity.bookBox.strict=true restores the bit-faithful behaviour.
        if (InfinityConfig.bookBoxStrict() && !BookBoxContent.producesBook(j)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide()) {
            int k = BookBoxContent.k(facing);
            int y = pos.getY();
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;

            List<Filterable<Component>> pages = new ArrayList<>(BookBoxContent.PAGE_COUNT);
            for (String page : BookBoxContent.pages(chunkX, chunkZ, j, y, k)) {
                pages.add(Filterable.passThrough(Component.literal(page)));
            }

            ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
            book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                    Filterable.passThrough(BookBoxContent.title(chunkX, chunkZ, k, j, y)),
                    BookBoxContent.AUTHOR,
                    0,
                    pages,
                    true));
            Block.popResource(level, pos.relative(hit.getDirection()), book);
        }
        return InteractionResult.SUCCESS;
    }

    private static BookBoxContent.Facing facing(Direction direction) {
        return switch (direction) {
            case NORTH -> BookBoxContent.Facing.NORTH;
            case SOUTH -> BookBoxContent.Facing.SOUTH;
            case EAST -> BookBoxContent.Facing.EAST;
            case WEST -> BookBoxContent.Facing.WEST;
            default -> BookBoxContent.Facing.WEST; // FACING is horizontal; keep the original default
        };
    }
}
