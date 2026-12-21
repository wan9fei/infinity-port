package net.jhjack.infinity.server;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.jhjack.infinity.InfinityMod;

/**
 * The level, entity manager, save and chunk queues stay on the server thread. Once each
 * SimpleRegionStorage has finished using its IOWorker, its final close can run separately.
 * This includes the slow final force() of the OS file channels. No live world is passed to
 * the worker. Only one detached level can be closing, even on a very slow disk.
 */
public final class IdleRegionClose {
    private static final ScopedValue<List<Runnable>> CLOSERS = ScopedValue.newInstance();
    private CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
    private int closingId;
    private volatile boolean failed;

    @FunctionalInterface
    public interface CloseLevel {
        void run() throws IOException;
    }

    /** Returns false for every storage operation outside an idle retirement. */
    public static boolean defer(Runnable closeWorker) {
        if (!CLOSERS.isBound()) return false;
        CLOSERS.get().add(closeWorker);
        return true;
    }

    public boolean ready() { return pending.isDone() && !failed; }

    public void close(int id, CloseLevel detach) throws IOException {
        if (!ready()) throw new IllegalStateException("Storage close still pending or failed");
        List<Runnable> work = new ArrayList<>(3);
        try {
            ScopedValue.where(CLOSERS, work).call(() -> {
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
                            failed = true;
                            InfinityMod.LOGGER.error("[idle] file close failed for id {}. Suspending retirement", id, ex);
                        }
                    }
                }, task -> Thread.ofVirtual().name("Infinity region close " + id).start(task));
            }
        }
    }

    public void awaitReopen(int id) {
        if (id == closingId) pending.join();
    }

    public void awaitShutdown() { pending.join(); }
}
