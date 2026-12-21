package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class IdleRegionCloseTest {
    @Test @Timeout(10)
    void staysSynchronousOutsideRetirementAndDrainsExactlyOnceBeforeReopen() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        assertFalse(IdleRegionClose.defer(calls::incrementAndGet));
        var close = new IdleRegionClose();
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var owner = Thread.currentThread();
        try {
            close.close(31, () -> {
                assertSame(owner, Thread.currentThread());
                assertTrue(IdleRegionClose.defer(() -> {
                    started.countDown();
                    try {
                        finish.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    calls.incrementAndGet();
                }));
                assertTrue(IdleRegionClose.defer(calls::incrementAndGet));
                assertEquals(0, calls.get());
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertFalse(close.ready());
            assertFalse(IdleRegionClose.defer(calls::incrementAndGet));
            assertThrows(IllegalStateException.class, () -> close.close(32, () -> {}));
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
        assertThrows(IOException.class, () -> close.close(23, () -> {
            assertTrue(IdleRegionClose.defer(calls::incrementAndGet));
            throw new IOException("simulated failure after the first storage");
        }));
        close.awaitShutdown();
        assertEquals(1, calls.get());
        assertFalse(IdleRegionClose.defer(calls::incrementAndGet));
    }
}
