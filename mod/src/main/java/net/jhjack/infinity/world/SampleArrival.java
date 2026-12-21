package net.jhjack.infinity.world;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.SpawnFinder;
import net.jhjack.infinity.worldgen.random.CityDistrict;
import net.jhjack.infinity.worldgen.random.InvertedSamplePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Keep players in their current dimension until the entire sample landing area is ready. */
public final class SampleArrival {
    public enum Stop {
        AVENUE("avenue", "中央长街", 0, 0, 0, -8, -32),
        BRIDGE("bridge", "高架廊桥", 0, 64, 80, 74, -8),
        ATRIUM("atrium", "中庭", 102, 64, 128, -16, -46),
        ROOF("roof", "天台", 33, 64, 744, 114, 34),
        TOWERS("towers", "塔楼街区", 336, 0, 0, 12, -48),
        FOUNDRY("foundry", "铸造厂", CityDistrict.PITCH, 34, 0, -11, -35),
        WORKS("works", "管线栈道", CityDistrict.PITCH + 78, 34, 321, -13, -14),
        LATTICE("lattice", "镂空方城", -CityDistrict.PITCH + 464, 0, 320, 90, -10),
        SKY("sky", "悬城遗址", 0, -CityDistrict.PITCH, 0, -19, -54),
        SKYWAY("skyway", "悬城连廊", 0, -CityDistrict.PITCH, 224, -15, -20),
        RING("ring", "环城广场", CityDistrict.PITCH, CityDistrict.PITCH, 0, -20, -43),
        GALLERY("gallery", "环城回廊", CityDistrict.PITCH + 114, CityDistrict.PITCH + 5, 384, 125, -30),
        RIDGE("ridge", "山脊", -15, 1578, -1, 0, -28);

        public final String command;
        final String name;
        final int x, z, elevation;
        final float yaw, pitch;
        Stop(String command, String name, int x, int z, int elevation, float yaw, float pitch) {
            this.command = command;
            this.name = name;
            this.x = x;
            this.z = z;
            this.elevation = elevation;
            this.yaw = yaw;
            this.pitch = pitch;
        }

        public static @Nullable Stop parse(String argument) {
            for (Stop stop : values()) if (stop.command.equalsIgnoreCase(argument)) return stop;
            return null;
        }
    }

    private record Trip(ResourceKey<Level> from, ResourceKey<Level> target,
                        @Nullable Stop stop, ChunkPos chunk, int requested) {}
    private static final Map<UUID, Trip> TRIPS = new LinkedHashMap<>();

    private SampleArrival() {}

    // A null city stop selects the inverted sample's only destination.
    static void request(@Nullable ServerPlayer player, ResourceKey<Level> target, @Nullable Stop stop) {
        if (player == null) return;
        ChunkPos center = stop == null ? new ChunkPos(0, 0) : new ChunkPos(stop.x >> 4, stop.z >> 4);
        TRIPS.put(player.getUUID(), new Trip(player.level().dimension(), target, stop,
                center, player.level().getServer().getTickCount()));
        player.sendSystemMessage(Component.literal(stop == null ? "正在准备倒置世界" : "正在准备巨构世界 · " + stop.name), true);
    }

    static void reset() { TRIPS.clear(); }

    static void tick(MinecraftServer server) {
        if (TRIPS.isEmpty()) return;
        for (UUID id : new ArrayList<>(TRIPS.keySet())) {
            Trip trip = TRIPS.get(id);
            if (trip == null) continue;
            ServerLevel level = server.getLevel(trip.target);
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || !player.level().dimension().equals(trip.from)) {
                TRIPS.remove(id);
                continue;
            }
            int age = server.getTickCount() - trip.requested;
            if (age > 1200 || level == null && age > 4) {
                TRIPS.remove(id);
                player.sendSystemMessage(Component.literal("试游区域准备超时，已留在原处。"));
                continue;
            }
            if (level == null) continue;
            var chunks = level.getChunkSource();
            if (age <= 2 || (age & 7) == 0) {
                chunks.addTicketWithRadius(TicketType.PLAYER_SPAWN, trip.chunk, 2);
            }
            if (!ready(level, trip.chunk)) continue;
            TRIPS.remove(id);
            Stop stop = trip.stop;
            BlockPos feet;
            try {
                feet = stop == null ? InvertedSamplePlacement.arrival(level, 0, 0) : arrival(level, stop);
            } catch (IllegalStateException ex) {
                InfinityMod.LOGGER.warn("[test] no safe arrival for {}", level.dimension().identifier(), ex);
                feet = null;
            }
            if (feet == null) {
                player.sendSystemMessage(Component.literal("该位置没有安全落点，请改选其他区域。"));
                continue;
            }
            // Refresh even if the previous ticket is about to expire. Spectators with
            // spectators_generate_chunks=false cannot hold chunks by themselves.
            chunks.addTicketWithRadius(TicketType.PLAYER_SPAWN, trip.chunk, 2);
            player.teleport(new TeleportTransition(level, Vec3.atBottomCenterOf(feet), Vec3.ZERO,
                    stop == null ? -16 : stop.yaw, stop == null ? -30 : stop.pitch, TeleportTransition.PLAY_PORTAL_SOUND));
            if (stop == null) {
                InfinityMod.LOGGER.info("[test] inverted foothold {} at {} ready in {} ticks",
                        level.getBlockState(feet.below()), feet, age);
            } else {
                InfinityMod.LOGGER.info("[test] city {} at {} ready in {} ticks", stop.command, feet, age);
            }
        }
    }

    private static boolean ready(ServerLevel level, ChunkPos center) {
        for (int x = center.x() - 2; x <= center.x() + 2; x++) {
            for (int z = center.z() - 2; z <= center.z() + 2; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    private static @Nullable BlockPos arrival(ServerLevel level, Stop stop) {
        int deck = level.getSeaLevel() + CityDistrict.DECK;
        for (int r = 0; r <= 6; r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
            int x = stop.x + dx, z = stop.z + dz;
            int y = stop.elevation < 0 ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                    : deck + stop.elevation + 1;
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos pos = new BlockPos(x, y - dy, z);
                var floor = level.getBlockState(pos.below());
                if (SpawnFinder.isSafeStand(level, pos) && !SpawnFinder.isHazard(floor)
                        && SpawnFinder.isRealFloor(floor, level, pos.below())) return pos;
            }
        }
        return null;
    }
}
