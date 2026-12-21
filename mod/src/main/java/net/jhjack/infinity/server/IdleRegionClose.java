package net.jhjack.infinity.server;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.world.level.storage.SavedDataStorage;

/**
 * The level, entity manager, save and chunk queues stay on the server thread. Only waiting
 * for the final chunk and metadata writes and closing the detached I/O workers are deferred.
 * The preceding pre-flush is checked on the main thread before starting retirement. A nested
 * save of another level retains its usual synchronous behaviour. Only one detached level can
 * be closing, even on a very slow disk.
 */
public final class IdleRegionClose {
    private record Retirement(int id, SavedDataStorage metadata, List<Runnable> work) {}
    private static final ScopedValue<Retirement> CLOSERS = ScopedValue.newInstance();
    private CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
    private int closingId;
    private volatile Exception failure;

    @FunctionalInterface
    public interface CloseLevel {
        void run() throws IOException;
    }

    /** Returns false for every storage operation outside an idle retirement. */
    public static boolean defer(int id, Runnable closeWorker) {
        if (!CLOSERS.isBound() || id != CLOSERS.get().id()) return false;
        CLOSERS.get().work().add(closeWorker);
        return true;
    }

    /** Metadata has no dimension key. Match the storage itself, including for nested saves. */
    public static boolean deferMetadata(SavedDataStorage storage, CompletableFuture<?> latest,
                                        CompletableFuture<?> pending) {
        if (storage == null || !CLOSERS.isBound() || CLOSERS.get().metadata() != storage) return false;
        // With no new dirty tags, vanilla returns a completed future even if the previous
        // write is still in flight. Always cover both before permitting a reopen.
        CLOSERS.get().work().add(CompletableFuture.allOf(latest, pending)::join);
        return true;
    }

    public boolean ready() { return pending.isDone() && failure == null; }

    public void close(int id, SavedDataStorage metadata, CloseLevel detach) throws IOException {
        if (!ready()) throw new IllegalStateException("Storage close still pending or failed");
        List<Runnable> work = new ArrayList<>(3);
        try {
            ScopedValue.where(CLOSERS, new Retirement(id, metadata, work)).call(() -> {
                detach.run();
                return null;
            });
        } finally {
            if (!work.isEmpty()) {
                closingId = id;
                pending = CompletableFuture.runAsync(() -> {
                    for (var close : work) {
                        try {
                            close.run();
                        } catch (Exception ex) {
                            if (failure == null) failure = ex;
                            InfinityMod.LOGGER.error("[idle] flush/close failed for id {}. Suspending retirement", id, ex);
                        }
                    }
                }, task -> Thread.ofVirtual().name("Infinity region close " + id).start(task));
            }
        }
    }

    public void awaitReopen(int id) {
        if (id != closingId) return;
        pending.join();
        if (failure != null) throw new IllegalStateException("Storage close failed for dimension " + id, failure);
    }

    public void awaitShutdown() { pending.join(); }
}
