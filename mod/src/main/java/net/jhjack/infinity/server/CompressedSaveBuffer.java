package net.jhjack.infinity.server;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * A non-owning sink for a single NBT compressor. The path writer owns the file and
 * closes it after finish(). In particular, the compressor flushing its ten-byte gzip
 * header must not force a separate synchronous disk write before the payload arrives.
 *
 * The inherited no-op flush/close apply only to this borrowed view. Full buffers go
 * straight to the owner, keeping memory bounded even for unusually large tags.
 */
public final class CompressedSaveBuffer extends OutputStream {
    private final BufferedOutputStream bytes;

    public CompressedSaveBuffer(OutputStream owner) {
        bytes = new BufferedOutputStream(owner, 64 * 1024);
    }

    @Override
    public void write(int value) throws IOException {
        bytes.write(value);
    }

    @Override
    public void write(byte[] data, int offset, int length) throws IOException {
        bytes.write(data, offset, length);
    }

    /** Flush the complete gzip stream including its trailer. Surface any failure to the path writer. */
    public void finish() throws IOException {
        bytes.flush();
    }
}
