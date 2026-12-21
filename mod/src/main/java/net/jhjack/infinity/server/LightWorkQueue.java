package net.jhjack.infinity.server;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.Arrays;

/**
 * Lighting stores pairs of primitive longs in a FIFO. The queue empties many times
 * while warming a single view. Avoid repeated growth and shrinking without limiting
 * the work. An idle queue retains at most 512 KiB. Three larger arrays can be reused
 * across worlds, up to 48 MiB in total. Neither the buffers nor the pool hold worlds.
 */
public final class LightWorkQueue extends LongArrayFIFOQueue {
    private static final long serialVersionUID = 1L;
    static final int MAX_RETAINED_LONGS = 1 << 16;
    static final int MAX_SHARED_LONGS = 1 << 21;
    private static final long[][] spare = new long[3][];
    private transient long[] reserve;

    public LightWorkQueue() {
        super(15);
    }

    // Each queue still belongs exclusively to its light engine. Only idle, detached
    // arrays are exchanged under this lock, once per burst above 65,535 entries.
    private static synchronized long[] borrow() {
        int largest = -1;
        for (int i = 0; i < spare.length; i++) {
            if (spare[i] != null && (largest < 0 || spare[i].length > spare[largest].length)) largest = i;
        }
        if (largest < 0) return null;
        long[] result = spare[largest];
        spare[largest] = null;
        return result;
    }

    private static synchronized void recycle(long[] buffer) {
        if (buffer.length <= MAX_RETAINED_LONGS || buffer.length > MAX_SHARED_LONGS) return;
        int smallest = 0;
        for (int i = 0; i < spare.length; i++) {
            if (spare[i] == null) {
                spare[i] = buffer;
                return;
            }
            if (spare[i].length < spare[smallest].length) smallest = i;
        }
        if (buffer.length > spare[smallest].length) spare[smallest] = buffer;
    }

    public static synchronized void releaseBuffers() {
        Arrays.fill(spare, null);
    }

    @Override
    public void enqueue(long value) {
        if (length == MAX_RETAINED_LONGS && size() == length - 1) {
            reserve = array;
            long[] larger = borrow();
            if (larger != null) {
                int count = size();
                int first = Math.min(length - start, count);
                System.arraycopy(array, start, larger, 0, first);
                System.arraycopy(array, 0, larger, first, count - first);
                start = 0;
                end = count;
                array = larger;
                length = larger.length;
            }
        }
        super.enqueue(value);
    }

    @Override
    public long dequeueLong() {
        long value = firstLong(); // also checks for underflow
        if (++start == length) start = 0;
        if (start == end && length > MAX_RETAINED_LONGS) clear();
        return value;
    }

    @Override
    public void clear() {
        super.clear();
        if (length > MAX_RETAINED_LONGS) {
            long[] used = array;
            array = reserve != null ? reserve : new long[MAX_RETAINED_LONGS];
            reserve = null;
            length = array.length;
            recycle(used);
        }
    }
}
