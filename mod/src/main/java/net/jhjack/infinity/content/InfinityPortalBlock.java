package net.jhjack.infinity.content;

import java.util.Map;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.portal.PendingTeleports;
import net.jhjack.infinity.portal.PortalLogic;
import net.jhjack.infinity.portal.ReturnPortal;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The 20w14✗ "Funky Portal": a Nether Portal whose blocks were rewritten by a book.
 *
 * <p>The block is a {@link Portal} fed by {@link InfinityPortalEntity#getDimensionId()}. It is
 * deliberately thin (4 px) like {@code NetherPortalBlock}, so walking into the plane triggers
 * {@link #entityInside} instead of the entity standing in a full cube.
 */
public class InfinityPortalBlock extends Block implements EntityBlock, Portal {

    public static final EnumProperty<Direction.Axis> AXIS =
            BlockStateProperties.HORIZONTAL_AXIS;

    private static final Map<Direction.Axis, VoxelShape> SHAPES =
            Shapes.rotateHorizontalAxis(Block.column(4.0, 16.0, 0.0, 16.0));

    public InfinityPortalBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                  CollisionContext context) {
        return SHAPES.get(state.getValue(AXIS));
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new InfinityPortalEntity(pos, state);
    }

    // ---------------------------------------------------------------------------------------
    // Book conversion / entry
    // ---------------------------------------------------------------------------------------

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                InsideBlockEffectApplier effectApplier, boolean isPrecise) {
        if (level.isClientSide()) {
            return;
        }
        // A book (written or writable) thrown into an already-coloured portal re-targets it, exactly
        // like the original PortalBlock did for any portal block it owns.
        if (entity instanceof ItemEntity item && PortalLogic.isBook(item.getItem())) {
            PortalLogic.tryConvert(item, (ServerLevel) level, pos, state);
            return;
        }
        if (entity.canUsePortal(false)) {
            entity.setAsInsidePortal(this, pos);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Teleportation
    // ---------------------------------------------------------------------------------------

    /**
     * Builds the transition to the dimension stored in the block entity.
     *
     * <p>26.3's {@code MinecraftServer.levels} is a {@code LinkedHashMap} iterated by
     * {@code tickChildren}; inserting a freshly built level from inside a level tick would throw
     * {@code ConcurrentModificationException}. When the destination level already exists the
     * transition is returned directly, exactly as before.
     *
     * <p>When the level is still missing, the entity is handed to
     * {@link PendingTeleports#queue(net.minecraft.world.entity.Entity, int, BlockPos)} and this
     * attempt returns {@code null}. 26.3 sets the portal cooldown <i>before</i> asking for the
     * destination, so simply returning {@code null} used to lose the attempt (the player had to
     * leave the portal and enter again — the M6a defect). The queue is drained from
     * {@code END_SERVER_TICK}, where {@link DimensionManager#getOrCreateNow(int)} is safe and the
     * entity can be teleported in the same tick.
     *
     * <p>Both paths end in {@code PendingTeleports.transitionTo} → {@code ReturnPortal.arrive},
     * which finds or builds the portal at the entering x/z in the target dimension, so the player
     * can walk straight back out (20w14's {@code ServerPlayer#changeDimension(DimensionType)}).
     */
    @Override
    public @Nullable TeleportTransition getPortalDestination(ServerLevel currentLevel, Entity entity,
                                                             BlockPos portalEntryPos) {
        BlockEntity be = currentLevel.getBlockEntity(portalEntryPos);
        if (!(be instanceof InfinityPortalEntity portal)) {
            return null;
        }
        int id = portal.getDimensionId();
        if (id == 0) {
            return null;
        }
        DimensionManager manager = InfinityMod.manager();
        if (manager == null) {
            return null;
        }
        ServerLevel target = manager.levelIfPresent(id);
        if (target == null) {
            PendingTeleports.queue(entity, id, portalEntryPos);
            return null;
        }
        return PendingTeleports.transitionTo(manager, target, id, entity, portalEntryPos,
                ReturnPortal.axisAt(currentLevel, portalEntryPos));
    }

    /** Same as the original: players step through immediately (portal time counts from 0). */
    @Override
    public int getPortalTransitionTime(ServerLevel level, Entity entity) {
        return 0;
    }

    @Override
    public Portal.Transition getLocalTransition() {
        return Portal.Transition.CONFUSION;
    }

    // ---------------------------------------------------------------------------------------
    // Client colour
    // ---------------------------------------------------------------------------------------

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(100) == 0) {
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    SoundEvents.PORTAL_AMBIENT, SoundSource.BLOCKS, 0.5F,
                    random.nextFloat() * 0.4F + 0.8F, false);
        }

        BlockEntity be = level.getBlockEntity(pos);
        int id = be instanceof InfinityPortalEntity portal ? portal.getDimensionId() : 0;
        float scale = 1.0F + ((id >> 16) & 0xFF) / 255.0F;
        for (int i = 0; i < 4; i++) {
            double x = pos.getX() + random.nextDouble();
            double y = pos.getY() + random.nextDouble();
            double z = pos.getZ() + random.nextDouble();
            double xa = (random.nextFloat() - 0.5) * 0.5;
            double ya = (random.nextFloat() - 0.5) * 0.5;
            double za = (random.nextFloat() - 0.5) * 0.5;
            int flip = random.nextInt(2) * 2 - 1;
            if (!level.getBlockState(pos.west()).is(this)
                    && !level.getBlockState(pos.east()).is(this)) {
                x = pos.getX() + 0.5 + 0.25 * flip;
                xa = random.nextFloat() * 2.0F * flip;
            } else {
                z = pos.getZ() + 0.5 + 0.25 * flip;
                za = random.nextFloat() * 2.0F * flip;
            }
            if (id == 0) {
                level.addParticle(ParticleTypes.PORTAL, x, y, z, xa, ya, za);
            } else {
                level.addParticle(new DustParticleOptions(id & 0xFFFFFF, scale),
                        x, y, z, xa, ya, za);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Misc block behaviour
    // ---------------------------------------------------------------------------------------

    @Override
    protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state,
                                          boolean includeData) {
        return ItemStack.EMPTY;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return switch (rotation) {
            case COUNTERCLOCKWISE_90, CLOCKWISE_90 -> switch (state.getValue(AXIS)) {
                case X -> state.setValue(AXIS, Direction.Axis.Z);
                case Z -> state.setValue(AXIS, Direction.Axis.X);
                default -> state;
            };
            default -> state;
        };
    }
}
