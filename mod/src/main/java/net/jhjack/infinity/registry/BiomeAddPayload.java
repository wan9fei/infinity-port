package net.jhjack.infinity.registry;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload that teaches clients about a server-side generated {@code _generated:<id>} biome.
 *
 * <h2>Why not ship the biome itself</h2>
 * A 26.3 biome serialises to a large {@code CompoundTag} (climate, effects, attributes, carvers,
 * features), and the mod already knows the only input that matters: the 1.16 biome id. Because
 * {@code RandomBiomeFactory.create(oldId)} is a pure function of that id, the client rebuilds the
 * exact same {@code Biome} locally. That keeps the packet tiny ({@code Identifier + int + int}) and
 * — more importantly — keeps the two sides from ever disagreeing about a serialised form.
 *
 * <h2>What the id check protects</h2>
 * Chunk biome palettes are raw registry ids ({@code PalettedContainer<Holder<Biome>>}), so the
 * client must end up with the <b>same numeric id</b> the server assigned. {@link #expectedId} is that
 * server id; the receiver compares it with the id its own registry assigned and reports a mismatch
 * loudly instead of letting the next chunk packet read the wrong biome.
 *
 * <h2>Ordering</h2>
 * The server sends one payload per newly created biome, in registration order, <b>before</b> the
 * dimension becomes reachable (a player is teleported into a level only after its creation, and the
 * respawn/level packets follow the payload on the same connection). Joining players do not need it
 * at all: {@code BIOME} is one of vanilla's synchronised registries, so the login-time sync already
 * contains every generated biome that existed when they connected.
 */
public record BiomeAddPayload(Identifier key, int oldId, int expectedId)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<BiomeAddPayload> TYPE =
            new CustomPacketPayload.Type<>(InfinityMod.id("biome_add"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BiomeAddPayload> CODEC =
            StreamCodec.composite(
                    Identifier.STREAM_CODEC, BiomeAddPayload::key,
                    ByteBufCodecs.VAR_INT, BiomeAddPayload::oldId,
                    ByteBufCodecs.VAR_INT, BiomeAddPayload::expectedId,
                    BiomeAddPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
