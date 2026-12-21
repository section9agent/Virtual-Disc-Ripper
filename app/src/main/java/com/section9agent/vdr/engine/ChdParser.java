package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** CHD (chdman createcd) images. Frames are 2448 bytes (2352 + 96 subcode); audio is stored big-endian. */
public final class ChdParser {
    private ChdParser() {}

    public static final int FRAME = 2448;

    private static Map<String, String> fields(String meta) {
        Map<String, String> m = new HashMap<>();
        for (String part : meta.trim().split("\\s+")) {
            int c = part.indexOf(':');
            if (c > 0) m.put(part.substring(0, c).toUpperCase(Locale.ROOT), part.substring(c + 1));
        }
        return m;
    }

    private static int i(Map<String, String> m, String k) {
        try { return Integer.parseInt(m.getOrDefault(k, "0").trim()); } catch (NumberFormatException e) { return 0; }
    }

    public static Disc parse(ChdFile chd, String name) throws IOException {
        Disc disc = new Disc();
        disc.format = "MAME CHD";
        disc.imageName = name;
        disc.resources.add(chd);
        int tag = ChdFile.TAG_CHT2;
        if (chd.metadata(tag, 0) == null) tag = ChdFile.TAG_CHTR;
        if (chd.metadata(tag, 0) == null) tag = ChdFile.TAG_CHGD;
        if (chd.metadata(tag, 0) == null) throw new IOException("This CHD isn't a CD image (it may be a hard disk or DVD CHD)");
        boolean gd = tag == ChdFile.TAG_CHGD;
        if (gd) disc.format = "MAME CHD (GD-ROM)";

        ChdReader reader = new ChdReader(chd);
        long physical = 0;  // frame index inside the CHD
        int lba = 0;        // logical address
        for (int idx = 0; ; idx++) {
            String meta = chd.metadata(tag, idx);
            if (meta == null) break;
            Map<String, String> m = fields(meta);
            String type = m.getOrDefault("TYPE", "AUDIO").toUpperCase(Locale.ROOT);
            int frames = i(m, "FRAMES");
            int pregap = i(m, "PREGAP");
            String pgtype = m.getOrDefault("PGTYPE", "MODE1");
            int postgap = i(m, "POSTGAP");
            int pad = i(m, "PAD");
            Track t = new Track();
            t.number = i(m, "TRACK");
            if (t.number == 0) t.number = idx + 1;
            t.audio = type.equals("AUDIO");
            t.mode = type;
            if (gd && t.number == 3 && lba < 45000) lba = 45000;
            boolean pregapInData = pgtype.startsWith("V");
            int dataSize = t.audio ? Disc.SECTOR : (type.equals("MODE1") || type.equals("MODE2_FORM1") ? 2048 : (type.equals("MODE2") ? 2336 : Disc.SECTOR));
            boolean swap = t.audio;
            if (pregapInData) {
                t.index0 = pregap > 0 ? lba : -1;
                if (t.number == 1 && pregap == 150) {
                    // the standard lead pregap; don't treat it as part of the disc
                    physical += 150;
                    frames -= 150;
                    t.index0 = -1;
                    pregap = 0;
                }
                if (frames > 0) disc.extents.add(new ChdExtent(lba, frames, reader, physical, dataSize, swap));
                t.index1 = lba + pregap;
                lba += frames;
            } else {
                if (pregap > 0 && t.number > 1) {
                    disc.extents.add(new Extent.Zero(lba, pregap));
                    t.index0 = lba;
                    lba += pregap;
                }
                t.index1 = lba;
                if (frames > 0) disc.extents.add(new ChdExtent(lba, frames, reader, physical, dataSize, swap));
                lba += frames;
            }
            if (postgap > 0) {
                disc.extents.add(new Extent.Zero(lba, postgap));
                lba += postgap;
            }
            t.end = lba;
            disc.tracks.add(t);
            int stored = (pregapInData ? i(m, "FRAMES") : frames);
            physical = physicalAfter(physical, stored, pregapInData && t.number == 1 && i(m, "PREGAP") == 150, gd, pad);
        }
        if (disc.tracks.isEmpty()) throw new IOException("CHD has no tracks");
        disc.finish();
        return disc;
    }

    private static long physicalAfter(long physicalNow, int storedFrames, boolean skippedLeadPregap, boolean gd, int pad) {
        // physicalNow may already include the 150 skipped frames of track 1; recompute from the track start
        long start = skippedLeadPregap ? physicalNow - 150 : physicalNow;
        long end = start + storedFrames;
        if (gd) end += pad;
        else end = (end + 3) / 4 * 4; // tracks are padded to a multiple of 4 frames
        return end;
    }

    /** Caches the last decompressed hunk. */
    static final class ChdReader {
        final ChdFile chd;
        final byte[] hunk;
        final int framesPerHunk;
        int cached = -1;

        ChdReader(ChdFile chd) {
            this.chd = chd;
            this.hunk = new byte[chd.hunkBytes()];
            this.framesPerHunk = chd.hunkBytes() / FRAME;
        }

        void frame(long f, byte[] out, int off, int len) throws IOException {
            int h = (int) (f / framesPerHunk);
            if (h != cached) {
                if (h >= chd.hunkCount()) { java.util.Arrays.fill(out, off, off + len, (byte) 0); return; }
                chd.readHunk(h, hunk);
                cached = h;
            }
            System.arraycopy(hunk, (int) (f % framesPerHunk) * FRAME, out, off, len);
        }
    }

    static final class ChdExtent extends Extent {
        final ChdReader r;
        final long physical;
        final int dataSize;
        final boolean swap;

        ChdExtent(int lba, int count, ChdReader r, long physical, int dataSize, boolean swap) {
            super(lba, count);
            this.r = r;
            this.physical = physical;
            this.dataSize = dataSize;
            this.swap = swap;
        }

        @Override public void read(int rel, int n, byte[] out, int off) throws IOException {
            for (int k = 0; k < n; k++) {
                int o = off + k * Disc.SECTOR;
                java.util.Arrays.fill(out, o, o + Disc.SECTOR, (byte) 0);
                r.frame(physical + rel + k, out, o, Math.min(dataSize, Disc.SECTOR));
            }
            if (swap) swapBytes(out, off, n * Disc.SECTOR);
        }
    }
}
