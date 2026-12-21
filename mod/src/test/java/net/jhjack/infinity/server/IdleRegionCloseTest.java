package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class IdleRegionCloseTest {
    @Test @Timeout(10)
    void metadataBarrierIncludesPreviousWritesButOnlyForThisStorage(@TempDir Path root) throws Exception {
        var storage = new SavedDataStorage(root.resolve("a"), null, null);
        var unrelated = new SavedDataStorage(root.resolve("b"), null, null);
        var close = new IdleRegionClose();
        var before = new CompletableFuture<Void>();
        var current = CompletableFuture.completedFuture(null);
        var closed = new AtomicInteger();
        assertFalse(IdleRegionClose.deferMetadata(storage, current, before));
        try {
            close.close(15, storage, () -> {
                assertFalse(IdleRegionClose.deferMetadata(unrelated, current, before));
                assertTrue(IdleRegionClose.deferMetadata(storage, current, before));
                assertTrue(IdleRegionClose.defer(15, closed::incrementAndGet));
            });
            assertFalse(close.ready());
            assertEquals(0, closed.get());
        } finally {
            before.complete(null);
        }
        close.awaitReopen(15);
        assertEquals(1, closed.get());
        assertTrue(close.ready());
    }

    @Test @Timeout(10)
    void staysSynchronousOutsideRetirementAndDrainsExactlyOnceBeforeReopen() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        assertFalse(IdleRegionClose.defer(31, calls::incrementAndGet));
        var close = new IdleRegionClose();
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var owner = Thread.currentThread();
        try {
            close.close(31, null, () -> {
                assertSame(owner, Thread.currentThread());
                assertTrue(IdleRegionClose.defer(31, () -> {
                    started.countDown();
                    try {
                        finish.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    calls.incrementAndGet();
                }));
                assertTrue(IdleRegionClose.defer(31, calls::incrementAndGet));
                assertEquals(0, calls.get());
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertFalse(close.ready());
            assertFalse(IdleRegionClose.defer(31, calls::incrementAndGet));
            assertThrows(IllegalStateException.class, () -> close.close(32, null, () -> {}));
            close.awaitReopen(32);
            assertEquals(0, calls.get());
        } finally {
            finish.countDown();
        }
        close.awaitReopen(31);
        assertEquals(2, calls.get());
        assertTrue(close.ready());
        close.awaitShutdown();
        assertEquals(2, calls.get());
    }

    @Test @Timeout(10)
    void shutdownDrainsCapturedWorkersEvenAfterFailureInServerClose() throws Exception {
        var close = new IdleRegionClose();
        AtomicInteger calls = new AtomicInteger();
        assertThrows(IOException.class, () -> close.close(23, null, () -> {
            assertTrue(IdleRegionClose.defer(23, calls::incrementAndGet));
            throw new IOException("simulated failure after the first storage");
        }));
        close.awaitShutdown();
        assertEquals(1, calls.get());
        assertFalse(IdleRegionClose.defer(23, calls::incrementAndGet));
    }

    @Test @Timeout(10)
    void nestedSaveKeepsItsOwnBarrierAndFailedFlushStillDrainsAllWorkers() throws Exception {
        var close = new IdleRegionClose();
        AtomicInteger order = new AtomicInteger();
        var error = new IllegalStateException("simulated failed flush");
        close.close(41, null, () -> {
            assertFalse(IdleRegionClose.defer(42, order::incrementAndGet));
            assertTrue(IdleRegionClose.defer(41, () -> {
                order.incrementAndGet();
                throw error;
            }));
            assertTrue(IdleRegionClose.defer(41, () -> order.compareAndSet(1, 2)));
            assertTrue(IdleRegionClose.defer(41, () -> order.compareAndSet(2, 3)));
        });
        close.awaitShutdown();
        assertEquals(3, order.get());
        assertFalse(close.ready());
        close.awaitReopen(42);
        assertSame(error, assertThrows(IllegalStateException.class, () -> close.awaitReopen(41)).getCause());
        assertThrows(IllegalStateException.class, () -> close.close(42, null, () -> {}));
    }
}
