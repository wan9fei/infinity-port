package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.NoSuchElementException;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LightWorkQueueTest {
    @Test
    void propagationPairsMatchFastutilWhileGrowingWrappingAndDraining() {
        var expected = new LongArrayFIFOQueue();
        var actual = new LightWorkQueue();
        var random = new Random(0x1a79);
        for (int i = 0; i < 150000; i++) {
            if (expected.isEmpty() || random.nextBoolean()) {
                long position = random.nextLong(), entry = random.nextLong();
                expected.enqueue(position);
                actual.enqueue(position);
                expected.enqueue(entry);
                actual.enqueue(entry);
            } else {
                assertEquals(expected.dequeueLong(), actual.dequeueLong());
                assertEquals(expected.dequeueLong(), actual.dequeueLong());
            }
            assertEquals(expected.size(), actual.size());
            if (!actual.isEmpty()) {
                assertEquals(expected.firstLong(), actual.firstLong());
                assertEquals(expected.lastLong(), actual.lastLong());
            }
        }
        while (!expected.isEmpty()) assertEquals(expected.dequeueLong(), actual.dequeueLong());
        assertThrows(NoSuchElementException.class, actual::dequeueLong);
    }

    @Test
    void wrapBeforeBorrowAndConcurrentQueuesKeepIndependentOrder() throws Exception {
        LightWorkQueue.releaseBuffers();
        int base = LightWorkQueue.MAX_RETAINED_LONGS;
        var initial = new LightWorkQueue();
        for (int i = 0; i < 3 * base; i++) initial.enqueue(i);
        initial.clear();
        var wrapped = new LightWorkQueue();
        for (int i = 0; i < base - 1; i++) wrapped.enqueue(i);
        for (int i = 0; i < 24573; i++) assertEquals(i, wrapped.dequeueLong());
        for (int i = base - 1; i < 2 * base; i++) wrapped.enqueue(i);
        for (int i = 24573; i < 2 * base; i++) assertEquals(i, wrapped.dequeueLong());
        assertTrue(wrapped.isEmpty());
        assertTrue(wrapped.capacity() <= base);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(6)) {
            var work = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int t = 0; t < 6; t++) {
                long seed = (long)t << 40;
                work.add(executor.submit(() -> {
                    var queue = new LightWorkQueue();
                    for (int j = 1; j <= 8; j++) {
                        int many = base + j * 9587;
                        for (int i = 0; i < many; i++) queue.enqueue(seed + i);
                        for (int i = 0; i < many; i++) assertEquals(seed + i, queue.dequeueLong());
                        assertTrue(queue.isEmpty());
                        assertTrue(queue.capacity() <= base);
                    }
                }));
            }
            for (var task : work) task.get();
        } finally {
            LightWorkQueue.releaseBuffers();
        }
    }

    @Test
    void reserveIsReusedAndDoesNotLimitPropagationOrRetainGiantBursts() {
        var queue = new LightWorkQueue();
        for (int i = 0; i < 35000; i++) queue.enqueue(i);
        int before = queue.capacity();
        for (int i = 0; i < 35000; i++) assertEquals(i, queue.dequeueLong());
        assertEquals(before, queue.capacity());
        int many = LightWorkQueue.MAX_RETAINED_LONGS * 5;
        for (int i = 0; i < many; i++) queue.enqueue(i);
        assertTrue(queue.size() > LightWorkQueue.MAX_RETAINED_LONGS);
        for (int i = 0; i < many; i++) assertEquals(i, queue.dequeueLong());
        assertTrue(queue.capacity() <= LightWorkQueue.MAX_RETAINED_LONGS);
        for (int i = 0; i < many; i++) queue.enqueue(-i);
        queue.clear();
        assertTrue(queue.isEmpty());
        assertTrue(queue.capacity() <= LightWorkQueue.MAX_RETAINED_LONGS);
        queue.enqueue(8);
        assertEquals(8, queue.dequeueLong());
    }
}
