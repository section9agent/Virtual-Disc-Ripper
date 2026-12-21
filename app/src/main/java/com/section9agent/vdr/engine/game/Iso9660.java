package com.section9agent.vdr.engine.game;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Minimal ISO 9660 reader. Works for PS1/PS2 discs, Sega CD and the Dreamcast high-density area,
 * where the file system stores absolute sector numbers (we detect the right base automatically).
 */
public final class Iso9660 {
    public static final class Entry {
        public String path;      // "BGM/TRACK01.ADX"
        public int lba;          // absolute disc LBA of the first sector
        public long size;        // bytes (as recorded in the directory)
        public boolean dir;
        public int sectors() { return (int) ((size + 2047) / 2048); }
        @Override public String toString() { return path + " @" + lba + " " + size; }
    }

    public final String volumeId;
    public final String systemId;
    public final List<Entry> files = new ArrayList<>();
    /** Value to add to a recorded extent to get a disc LBA. */
    public final int delta;

    private final SectorData sd;

    private Iso9660(SectorData sd, int pvdLba, byte[] pvd, int delta) throws IOException {
        this.sd = sd;
        this.delta = delta;
        this.systemId = new String(pvd, 8, 32, StandardCharsets.ISO_8859_1).trim();
        this.volumeId = new String(pvd, 40, 32, StandardCharsets.ISO_8859_1).trim();
        int rootExt = le32(pvd, 156 + 2);
        int rootLen = le32(pvd, 156 + 10);
        walk(rootExt, rootLen, "", new HashSet<>(), 0);
    }

    /** Opens the ISO 9660 file system whose volume starts at 'base' (LBA of logical sector 0), or null. */
    public static Iso9660 open(SectorData sd, int base) throws IOException {
        for (int k = 16; k < 32; k++) {
            byte[] pvd = sd.user(base + k);
            if (pvd[0] == (byte) 0xFF && pvd[1] == 'C') break; // terminator
            if (pvd[0] != 1 || pvd[1] != 'C' || pvd[2] != 'D' || pvd[3] != '0' || pvd[4] != '0' || pvd[5] != '1') continue;
            int rootExt = le32(pvd, 156 + 2);
            // Which base makes the root directory's "." entry point at itself?
            int[] candidates = {base, 0, base - 150, -150};
            for (int c : candidates) {
                int lba = rootExt + c;
                if (lba < 0) continue;
                byte[] dir;
                try { dir = sd.user(lba); } catch (IOException e) { continue; }
                if ((dir[0] & 0xFF) >= 34 && le32(dir, 2) == rootExt && (dir[25] & 2) != 0)
                    return new Iso9660(sd, base + k, pvd.clone(), c);
            }
            return new Iso9660(sd, base + k, pvd.clone(), base);
        }
        return null;
    }

    private void walk(int ext, int len, String prefix, Set<Integer> seen, int depth) throws IOException {
        if (depth > 24 || !seen.add(ext) || len <= 0 || len > 16 << 20) return;
        byte[] data = sd.file(ext + delta, len);
        int p = 0;
        while (p < data.length) {
            int rl = data[p] & 0xFF;
            if (rl == 0) { // records never cross sectors; skip to the next one
                p = (p / 2048 + 1) * 2048;
                continue;
            }
            if (p + 33 > data.length) break;
            int e = le32(data, p + 2);
            long size = le32(data, p + 10) & 0xFFFFFFFFL;
            int flags = data[p + 25] & 0xFF;
            int nl = data[p + 32] & 0xFF;
            if (p + 33 + nl > data.length) break;
            boolean special = nl == 1 && (data[p + 33] == 0 || data[p + 33] == 1);
            if (!special) {
                String name = new String(data, p + 33, nl, StandardCharsets.ISO_8859_1);
                int semi = name.indexOf(';');
                if (semi >= 0) name = name.substring(0, semi);
                if (name.endsWith(".")) name = name.substring(0, name.length() - 1);
                Entry en = new Entry();
                en.path = prefix.isEmpty() ? name : prefix + "/" + name;
                en.lba = e + delta;
                en.size = size;
                en.dir = (flags & 2) != 0;
                if (en.dir) walk(e, (int) size, en.path, seen, depth + 1);
                else files.add(en);
            }
            p += rl;
        }
    }

    public Entry find(String path) {
        for (Entry e : files) if (e.path.equalsIgnoreCase(path)) return e;
        return null;
    }

    public byte[] read(Entry e, int maxBytes) throws IOException {
        return sd.file(e.lba, (int) Math.min(e.size, maxBytes));
    }

    static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24;
    }
}
