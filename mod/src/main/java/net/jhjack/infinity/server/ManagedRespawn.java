package net.jhjack.infinity.server;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayer.RespawnConfig;
import org.jspecify.annotations.Nullable;

/**
 * Provenance of an automatic Infinity entry. Vanilla /spawnpoint creates a new forced config
 * even when the exact same coordinates and angles are supplied. During play only the original
 * object is ours. Value equality is used exclusively when reconstructing it from player data.
 */
public record ManagedRespawn(RespawnConfig entry, Optional<RespawnConfig> previous, boolean repaired) {
    public static final String KEY = "infinity:managed_respawn";
    public static final Codec<ManagedRespawn> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            RespawnConfig.CODEC.fieldOf("entry").forGetter(ManagedRespawn::entry),
            RespawnConfig.CODEC.optionalFieldOf("previous").forGetter(ManagedRespawn::previous),
            Codec.BOOL.optionalFieldOf("repaired", false).forGetter(ManagedRespawn::repaired)
    ).apply(instance, ManagedRespawn::new));

    public interface Access {
        @Nullable ManagedRespawn infinity$getManagedRespawn();
        void infinity$setManagedRespawn(@Nullable ManagedRespawn state);
    }

    public boolean owns(@Nullable RespawnConfig current) {
        return current == entry && entry.forced();
    }

    public @Nullable ManagedRespawn rebindAfterLoad(@Nullable RespawnConfig current) {
        return entry.forced() && entry.equals(current)
                ? new ManagedRespawn(current, previous, repaired) : null;
    }

    /** A command, bed, anchor, relay handover or other mod can replace the point between ticks. */
    public static @Nullable ManagedRespawn get(ServerPlayer player) {
        var access = (Access) player;
        ManagedRespawn state = access.infinity$getManagedRespawn();
        if (state != null && !state.owns(player.getRespawnConfig())) {
            access.infinity$setManagedRespawn(null);
            return null;
        }
        return state;
    }

    static void set(ServerPlayer player, @Nullable ManagedRespawn state) {
        ((Access) player).infinity$setManagedRespawn(state);
    }
}
