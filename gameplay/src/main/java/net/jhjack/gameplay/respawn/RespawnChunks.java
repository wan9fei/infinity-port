package net.jhjack.gameplay.respawn;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;

/**
 * A death in the same dimension retains the ClientLevel and its chunks. Vanilla
 * does not forget chunks for a dead player but queues the entire view again on
 * the replacement. Pending chunks block entity tracking and the local channel
 * can put the entire view ahead of interactions in a single batch.
 */
public final class RespawnChunks {
    // Only the integrated client can publish this one-shot receipt. Never share
    // client chunk objects with the server or keep an exited world alive.
    private record Receipt(WeakReference<MinecraftServer> server, UUID player, ResourceKey<Level> level,
                           long time, LongSet present) {}
    private static final AtomicReference<Receipt> LOCAL = new AtomicReference<>();

    private final ServerPlayer previous;
    private final Long2ObjectOpenHashMap<LevelChunk> delivered;

    private RespawnChunks(ServerPlayer previous, Long2ObjectOpenHashMap<LevelChunk> delivered) {
        this.previous = previous;
        this.delivered = delivered;
    }

    public static void remember(MinecraftServer server, UUID player, ResourceKey<Level> level, ChunkPos center,
                                int distance, Predicate<ChunkPos> loaded) {
        LongSet present = new LongOpenHashSet();
        ChunkTrackingView.of(center, Math.clamp(distance, 2, 32)).forEach(pos -> {
            if (loaded.test(pos)) present.add(pos.pack());
        });
        LOCAL.set(new Receipt(new WeakReference<>(server), player, level, System.nanoTime(), present));
    }

    public static @Nullable RespawnChunks before(ServerPlayer player) {
        Receipt receipt = LOCAL.get();
        if (receipt == null || !receipt.player.equals(player.getUUID())
                || receipt.server.get() != player.level().getServer() || !LOCAL.compareAndSet(receipt, null)
                || receipt.level != player.level().dimension() || System.nanoTime() - receipt.time > 2_000_000_000L)
            return null;
        var seen = snapshot(receipt.present, player.getChunkTrackingView(), player.connection.chunkSender::isPending,
                player.level().getChunkSource().chunkMap::getChunkToSend);
        return seen.isEmpty() ? null : new RespawnChunks(player, seen);
    }

    public void resume(ServerPlayer player) {
        if (player == previous || player.level() != previous.level() || player.connection != previous.connection
                || !player.getUUID().equals(previous.getUUID()) || !player.isAlive() || player.isSpectator()) return;
        var sender = player.connection.chunkSender;
        var map = player.level().getChunkSource().chunkMap;
        int reused = reuse(delivered, player.getChunkTrackingView(), player.chunkPosition(), sender::isPending,
                map::getChunkToSend, pos -> sender.dropChunk(previous, pos));
        if (reused == 0) return;
        // Keep vanilla batch sizing, acknowledgements, lighting and the client
        // loaded handshake. Recheck entity pairing even for a stationary player.
        if (sender.isPending(player.chunkPosition().pack())) sender.sendNextChunks(player);
        map.move(player);
    }

    static <T> Long2ObjectOpenHashMap<T> snapshot(LongSet present, ChunkTrackingView view,
            LongPredicate pending, LongFunction<T> ready) {
        var seen = new Long2ObjectOpenHashMap<T>(present.size());
        view.forEach(pos -> {
            long key = pos.pack();
            if (!present.contains(key) || pending.test(key)) return;
            T chunk = ready.apply(key);
            if (chunk != null) seen.put(key, chunk);
        });
        return seen;
    }

    static <T> int reuse(Long2ObjectOpenHashMap<T> seen, ChunkTrackingView view, ChunkPos center,
            LongPredicate pending, LongFunction<T> ready, Consumer<ChunkPos> unqueue) {
        int reused = 0;
        for (var entry : seen.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            ChunkPos pos = ChunkPos.unpack(key);
            // Refresh the landing area including support blocks, beds and anchors.
            if (Math.abs(pos.x() - center.x()) <= 1 && Math.abs(pos.z() - center.z()) <= 1) continue;
            // dropChunk removes a pending entry without sending a forget packet.
            if (view.contains(pos) && pending.test(key) && ready.apply(key) == entry.getValue()) {
                unqueue.accept(pos);
                reused++;
            }
        }
        return reused;
    }
}
