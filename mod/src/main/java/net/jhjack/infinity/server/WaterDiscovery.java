package net.jhjack.infinity.server;

import com.mojang.serialization.Codec;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Springs, flooded structures and waterlogged features can supply water even in a lava world.
 * Remember that fact per level across unloads and restarts. Only inspect palettes of still-dry
 * candidate levels on chunk load. No block walk or player-radius scan is needed at bucket use.
 */
public final class WaterDiscovery extends SavedData {
    private static final SavedDataType<WaterDiscovery> DATA = new SavedDataType<>(
            InfinityMod.id("water_found"), WaterDiscovery::new, Codec.BOOL.fieldOf("found")
                    .xmap(ignored -> new WaterDiscovery(), found -> true).codec(),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private static final Set<Identifier> CLIENT_WET = new HashSet<>();

    public record Notice(Identifier dimension) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = new Type<>(InfinityMod.id("water_found"));
        static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC =
                StreamCodec.composite(Identifier.STREAM_CODEC, Notice::dimension, Notice::new);
        @Override public Type<Notice> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Notice.TYPE, Notice.CODEC);
        ServerChunkEvents.CHUNK_LOAD.register(WaterDiscovery::observe);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> sync(handler.getPlayer()));
    }

    public static void accept(Notice notice) { CLIENT_WET.add(notice.dimension()); }
    public static void disconnect() { CLIENT_WET.clear(); }

    public static boolean wet(Level level) {
        if (!RandomDimensions.isInfinityNamespace(level.dimension().identifier().getNamespace())) return false;
        return level instanceof ServerLevel server
                ? server.getDataStorage().get(DATA) != null
                : CLIENT_WET.contains(level.dimension().identifier());
    }

    public static void sync(ServerPlayer player) {
        if (wet(player.level()) && ServerPlayNetworking.canSend(player, Notice.TYPE)) {
            ServerPlayNetworking.send(player, new Notice(player.level().dimension().identifier()));
        }
    }

    private static void observe(ServerLevel level, LevelChunk chunk, boolean newlyGenerated) {
        if (!RandomDimensions.isRandomDimension(level)
                || !level.environmentAttributes().getDimensionValue(EnvironmentAttributes.WATER_EVAPORATES)
                || wet(level)) return;
        for (var section : chunk.getSections()) {
            if (!section.hasOnlyAir() && section.maybeHas(state -> state.getFluidState().is(FluidTags.WATER))) {
                level.getDataStorage().computeIfAbsent(DATA).setDirty();
                level.players().forEach(WaterDiscovery::sync);
                return;
            }
        }
    }
}
