package net.jhjack.infinity.registry;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Custom S2C payload that teaches clients about a server-side-only {@code DimensionType}.
 *
 * <p>Fields:
 *
 * <ul>
 *   <li>{@code key} — the {@code ResourceKey<DimensionType>} identifier, e.g.
 *       {@code infinity:dim_7}</li>
 *   <li>{@code typeNbt} — the full {@code DimensionType} serialised with
 *       {@code DimensionType.NETWORK_CODEC} (the syncable-attribute variant)</li>
 *   <li>{@code expectedId} — the <b>server-side registry id</b> this entry got. The client must
 *       end up with the exact same numeric id, because {@code DimensionType.STREAM_CODEC} is
 *       {@code ByteBufCodecs.holderRegistry(Registries.DIMENSION_TYPE)} and only puts a VarInt id
 *       on the wire. The client verifies this instead of trusting insertion order.</li>
 * </ul>
 *
 * <p>Vanilla's login-time registry sync already ships {@code DIMENSION_TYPE} to joining players
 * (26.3 {@code RegistryDataLoader.SYNCHRONIZED_REGISTRIES}). This payload exists for the case the
 * vanilla path cannot cover: a dimension created <i>while a player is already online</i>.
 */
public record DimensionTypeAddPayload(Identifier key, CompoundTag typeNbt, int expectedId)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DimensionTypeAddPayload> TYPE =
            new CustomPacketPayload.Type<>(InfinityMod.id("dimension_type_add"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DimensionTypeAddPayload> CODEC =
            StreamCodec.composite(
                    Identifier.STREAM_CODEC, DimensionTypeAddPayload::key,
                    ByteBufCodecs.COMPOUND_TAG, DimensionTypeAddPayload::typeNbt,
                    ByteBufCodecs.VAR_INT, DimensionTypeAddPayload::expectedId,
                    DimensionTypeAddPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
