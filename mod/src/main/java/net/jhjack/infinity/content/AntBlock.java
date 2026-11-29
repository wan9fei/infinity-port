package net.jhjack.infinity.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * {@code infinity:ant} 鈥?20w14infinity's "An Ant" (Langton's Ant).
 *
 * <p>Verbatim port of {@code net.minecraft.world.level.block.AntBlock} from the 20w14 jar:
 *
 * <pre>
 * tick:  below == WHITE_CONCRETE -&gt; turn clockwise,  paint below BLACK, step
 *        below == BLACK_CONCRETE -&gt; turn counter-clockwise, paint below WHITE, step
 *        otherwise: do nothing (the ant waits until it stands on a concrete cell)
 * move:  facing = turned direction; the ant moves one block that way, replacing whatever is there
 * onPlace: scheduleTick(pos, this, 1)   // placing the moved ant schedules the next step
 * </pre>
 *
 * <p>Because the moved ant is placed with {@code setBlock(..., 3)}, vanilla calls {@link #onPlace}
 * again, which schedules the next tick 鈥?that is the whole "moves once per tick" mechanism; there is
 * no block entity and no persistent state beyond {@link #FACING}. Two ants that walk into each other
 * therefore merge into one, exactly like the original.
 *
 * <p>The block itself cannot be obtained or broken in survival ({@code strength(-1, 3600000)},
 * {@code noDrops()}), matching {@code Material.HEAVY_METAL} + {@code WET_GRASS} in 20w14.
 */
public class AntBlock extends Block {

    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;

    public AntBlock(BlockBehaviour.Properties properties) {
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

    /**
     * One Langton step. The rule is read from the block <b>below</b> the ant, as in the original
     * ({@code blockstate1 = level.getBlockState(pos.below())}).
     */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState below = level.getBlockState(pos.below());
        AntRules.Cell cell;
        if (below.is(Blocks.CONCRETE.pick(net.minecraft.world.item.DyeColor.WHITE))) {
            cell = AntRules.Cell.WHITE;
        } else if (below.is(Blocks.CONCRETE.pick(net.minecraft.world.item.DyeColor.BLACK))) {
            cell = AntRules.Cell.BLACK;
        } else {
            return;
        }
        move(state, level, pos, cell);
    }

    /**
     * Turns, repaints the cell the ant is leaving and steps one block.
     *
     * @param cell the colour of the cell below the ant (white turns right, black turns left)
     */
    private void move(BlockState state, ServerLevel level, BlockPos pos, AntRules.Cell cell) {
        Direction turned = AntRules.turned(state.getValue(FACING), cell);
        BlockPos target = pos.relative(turned);
        if (!level.isLoaded(target)) {
            return;
        }
        Block paint = cell == AntRules.Cell.WHITE
                ? Blocks.CONCRETE.pick(net.minecraft.world.item.DyeColor.BLACK)
                : Blocks.CONCRETE.pick(net.minecraft.world.item.DyeColor.WHITE);
        level.setBlock(pos.below(), paint.defaultBlockState(), 3);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(target, state.setValue(FACING, turned), 3);
    }

    /** The original schedules the first step when the ant appears; every later step re-schedules. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState,
                           boolean movedByPiston) {
        level.scheduleTick(pos, this, 1);
    }
}
