package com.section9agent.vdr.engine.game;

import com.section9agent.vdr.engine.Disc;

import java.io.IOException;

/** Reads the user data of data sectors (Mode 1, Mode 2 Form 1/2, or already "cooked" 2048-byte images). */
public final class SectorData {
    private final Disc disc;
    private final byte[] raw = new byte[Disc.SECTOR];

    public SectorData(Disc disc) { this.disc = disc; }

    public Disc disc() { return disc; }

    /** Raw 2352 bytes of a sector (cooked images give 2048 data bytes then zeros). */
    public byte[] raw(int lba) throws IOException {
        disc.readSectors(lba, 1, raw, 0);
        return raw;
    }

    public static boolean hasSync(byte[] r) {
        if (r[0] != 0 || r[11] != 0) return false;
        for (int i = 1; i <= 10; i++) if (r[i] != (byte) 0xFF) return false;
        return true;
    }

    /** True when the image keeps full raw sectors (needed for XA / STR audio). */
    public boolean isRaw(int lba) throws IOException {
        return hasSync(raw(lba));
    }

    /** Offset of user data inside a raw sector. */
    public static int dataOffset(byte[] r) {
        if (!hasSync(r)) return 0;              // cooked
        int mode = r[15] & 0xFF;
        return mode == 2 ? 24 : 16;             // Mode 2 has an 8-byte subheader
    }

    /** XA submode byte (Mode 2 sectors) or -1. */
    public static int submode(byte[] r) {
        if (!hasSync(r) || (r[15] & 0xFF) != 2) return -1;
        return r[18] & 0xFF;
    }

    /** Copies the 2048 user-data bytes of a sector into out at off. */
    public void user(int lba, byte[] out, int off) throws IOException {
        byte[] r = raw(lba);
        System.arraycopy(r, dataOffset(r), out, off, 2048);
    }

    public byte[] user(int lba) throws IOException {
        byte[] b = new byte[2048];
        user(lba, b, 0);
        return b;
    }

    /** Reads 'len' bytes of a file that starts at sector lba (2048 bytes per sector). */
    public byte[] file(int lba, int len) throws IOException {
        byte[] out = new byte[len];
        byte[] s = new byte[2048];
        for (int i = 0; i * 2048 < len; i++) {
            user(lba + i, s, 0);
            System.arraycopy(s, 0, out, i * 2048, Math.min(2048, len - i * 2048));
        }
        return out;
    }
}
