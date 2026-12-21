package net.jhjack.infinity.server;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Random;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CompressedSaveBufferTest {
    private static final class Disk extends ByteArrayOutputStream {
        int writes;
        boolean closed;
        @Override public void write(byte[] bytes, int off, int len) {
            writes++;
            super.write(bytes, off, len);
        }
        @Override public void close() { closed = true; }
    }

    @Test
    void exactCompressedBytesOneWriteForPlayerSizeAndBoundedStreamingAboveThat() throws IOException {
        for (int size : new int[]{0, 25_900, 65_000, 65_536, 600_001}) {
            byte[] data = new byte[size];
            new Random(123).nextBytes(data);
            var tag = new CompoundTag();
            tag.putString("id", "infinity:存档");
            tag.putByteArray("contents", data);
            var expected = new ByteArrayOutputStream();
            NbtIo.writeCompressed(tag, expected);

            Disk disk = new Disk();
            try (var owner = new BufferedOutputStream(disk)) {
                var batch = new CompressedSaveBuffer(owner);
                NbtIo.writeCompressed(tag, batch);
                assertFalse(disk.closed);
                if (expected.size() <= 65_536) assertEquals(0, disk.writes);
                else assertTrue(disk.writes > 0);
                batch.finish();
                assertFalse(disk.closed);
                if (expected.size() <= 65_536) assertEquals(1, disk.writes);
            }
            assertTrue(disk.closed);
            assertArrayEquals(expected.toByteArray(), disk.toByteArray());
        }
    }

    @Test
    void diskFailurePropagatesOnBothBufferRolloverAndFinalFlush() throws IOException {
        var failure = new IOException("test disk full");
        OutputStream failed = new OutputStream() {
            @Override public void write(int b) throws IOException { throw failure; }
        };
        var small = new CompressedSaveBuffer(failed);
        small.write(1);
        small.close(); // the codec closed the borrowed view
        assertSame(failure, assertThrows(IOException.class, small::finish));
        var large = new CompressedSaveBuffer(failed);
        assertSame(failure, assertThrows(IOException.class, () -> large.write(new byte[70_000])));
    }
}
