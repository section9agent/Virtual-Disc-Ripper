package com.section9agent.vdr.engine;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/** Random-access read-only bytes (a file on disk, a SAF document, a decoded PCM cache file...). */
public interface ByteSource extends Closeable {
    long length() throws IOException;

    /** Reads up to len bytes at pos. Returns bytes read (0 or less than len only at end of data). */
    int read(long pos, byte[] b, int off, int len) throws IOException;

    String name();

    /** Reads exactly len bytes or throws. */
    default void readFully(long pos, byte[] b, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = read(pos + done, b, off + done, len - done);
            if (n <= 0) throw new IOException("Unexpected end of " + name() + " at " + (pos + done));
            done += n;
        }
    }

    default byte[] readBytes(long pos, int len) throws IOException {
        byte[] b = new byte[len];
        readFully(pos, b, 0, len);
        return b;
    }

    /** Whole (small) file, e.g. a cue sheet. */
    default byte[] readAll(int maxBytes) throws IOException {
        long l = length();
        if (l > maxBytes) throw new IOException(name() + " is too large to be a descriptor file");
        return readBytes(0, (int) l);
    }

    /** ByteSource over a FileChannel. Works for java.io files and Android ParcelFileDescriptors. */
    final class ChannelSource implements ByteSource {
        private final FileChannel ch;
        private final String name;
        private final Closeable owner;

        public ChannelSource(FileChannel ch, String name, Closeable owner) {
            this.ch = ch;
            this.name = name;
            this.owner = owner;
        }

        public static ChannelSource ofFile(java.io.File f) throws IOException {
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            return new ChannelSource(raf.getChannel(), f.getName(), raf);
        }

        @Override public long length() throws IOException { return ch.size(); }

        @Override public int read(long pos, byte[] b, int off, int len) throws IOException {
            ByteBuffer bb = ByteBuffer.wrap(b, off, len);
            int total = 0;
            while (bb.hasRemaining()) {
                int n = ch.read(bb, pos + total);
                if (n < 0) break;
                if (n == 0 && pos + total >= ch.size()) break;
                total += n;
            }
            return total;
        }

        @Override public String name() { return name; }

        @Override public void close() throws IOException {
            if (owner != null) owner.close(); else ch.close();
        }
    }
}
