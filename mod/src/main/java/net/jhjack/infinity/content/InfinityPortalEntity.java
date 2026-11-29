package net.jhjack.infinity.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.jhjack.infinity.portal.PortalIndex;

/**
 * Stores the 20w14infinity dimension id a Funky Portal leads to.
 *
 * <p>The original {@code NeitherPortalEntity} stored a single int under the key
 * {@code DimensionId}; this port keeps the lower-case {@code dimensionId} so both the
 * {@code /data get block} acceptance probe and NBT dumps stay readable. {@code 0} means "no
 * destination yet", matching {@code Entity.portalDimension}'s default in 20w14.
 */
public final class InfinityPortalEntity extends BlockEntity {

    /** NBT key, exactly the name used by {@code /data get block <pos>}. */
    public static final String TAG_DIMENSION_ID = "dimensionId";

    private int dimensionId;

    public InfinityPortalEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.NEITHER_PORTAL_ENTITY, pos, state);
    }

    public int getDimensionId() {
        return dimensionId;
    }

    public void setDimensionId(int id) {
        if (dimensionId == id) {
            PortalIndex.track(level, worldPosition);
            return;
        }
        dimensionId = id;
        setChanged();
        // M6c-2: the client reads the id for the particle colour and the block tint. setChanged()
        // only marks the chunk for saving; without an explicit block update the client keeps the old
        // colour until the chunk is reloaded (the "re-throwing a book does not recolour the portal"
        // defect).
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        PortalIndex.track(level, worldPosition);
    }

    @Override
    public void setLevel(net.minecraft.world.level.Level level) {
        super.setLevel(level);
        PortalIndex.track(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        PortalIndex.untrack(level, worldPosition);
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt(TAG_DIMENSION_ID, dimensionId);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        dimensionId = input.getIntOr(TAG_DIMENSION_ID, 0);
    }

    /**
     * Sends the dimension id to clients that receive the block update, so the client-side tint
     * source and threshold particles use the same colour as the server.
     */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
