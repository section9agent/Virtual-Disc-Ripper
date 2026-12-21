package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.Arrays;

/**
 * A run of consecutive disc sectors (absolute LBA) and where their 2352-byte raw contents live.
 * Audio comes out as little-endian 16-bit stereo, exactly what a CD drive returns.
 */
public abstract class Extent {
    public final int lba;
    public final int count;

    protected Extent(int lba, int count) {
        this.lba = lba;
        this.count = count;
    }

    public int end() { return lba + count; }

    /** Reads n sectors starting at sector rel (relative to this extent) as 2352 bytes each. */
    public abstract void read(int rel, int n, byte[] out, int off) throws IOException;

    /** Sectors that don't exist in the image (pregaps, session gaps): digital silence. */
    public static final class Zero extends Extent {
        public Zero(int lba, int count) { super(lba, count); }
        @Override public void read(int rel, int n, byte[] out, int off) {
            Arrays.fill(out, off, off + n * Disc.SECTOR, (byte) 0);
        }
        @Override public String toString() { return "Zero[" + lba + "+" + count + "]"; }
    }

    /** Sectors stored in a file, every 'stride' bytes, the 2352 audio bytes starting at 'skip'. */
    public static final class FileData extends Extent {
        public final ByteSource src;
        public final long offset;
        public final int stride;
        public final int skip;
        public boolean swap;
        public final int dataSize; // bytes of real data per sector (2048 for cooked data)
        private byte[] tmp;

        public FileData(int lba, int count, ByteSource src, long offset, int stride, int skip, int dataSize, boolean swap) {
            super(lba, count);
            this.src = src;
            this.offset = offset;
            this.stride = stride;
            this.skip = skip;
            this.dataSize = dataSize;
            this.swap = swap;
        }

        public FileData(int lba, int count, ByteSource src, long offset, int stride, boolean swap) {
            this(lba, count, src, offset, stride, 0, Math.min(stride, Disc.SECTOR), swap);
        }

        @Override public void read(int rel, int n, byte[] out, int off) throws IOException {
            int size = Disc.SECTOR;
            if (stride == size && skip == 0 && dataSize == size) {
                int len = n * size;
                int got = src.read(offset + (long) rel * stride, out, off, len);
                if (got < 0) got = 0;
                if (got < len) Arrays.fill(out, off + got, off + len, (byte) 0); // short last sector
            } else {
                if (tmp == null || tmp.length < stride) tmp = new byte[stride];
                for (int i = 0; i < n; i++) {
                    int o = off + i * size;
                    Arrays.fill(out, o, o + size, (byte) 0);
                    int got = src.read(offset + (long) (rel + i) * stride, tmp, 0, stride);
                    int avail = Math.max(0, Math.min(got - skip, dataSize));
                    if (avail > 0) System.arraycopy(tmp, skip, out, o, Math.min(avail, size));
                }
            }
            if (swap) swapBytes(out, off, n * size);
        }

        @Override public String toString() {
            return "File[" + lba + "+" + count + " " + src.name() + " @" + offset + " stride " + stride + (swap ? " swap" : "") + "]";
        }
    }

    public static void swapBytes(byte[] b, int off, int len) {
        for (int i = off; i + 1 < off + len; i += 2) {
            byte t = b[i];
            b[i] = b[i + 1];
            b[i + 1] = t;
        }
    }
}
