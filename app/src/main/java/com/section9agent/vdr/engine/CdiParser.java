package com.section9agent.vdr.engine;

import java.io.IOException;

/**
 * DiscJuggler .cdi (versions 2.0, 3.0 and 3.5). Layout follows the open-source "cdirip" tool.
 * Track data is stored back to back from the start of the file, pregap included.
 */
public final class CdiParser {
    private CdiParser() {}

    private static final int V2 = 0x80000004, V3 = 0x80000005, V35 = 0x80000006;
    private static final byte[] TRACK_MARK = {0, 0, 1, 0, 0, 0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF};

    private static final class Rd {
        final ByteSource s;
        long p;
        Rd(ByteSource s, long p) { this.s = s; this.p = p; }
        int u8() throws IOException { byte[] b = s.readBytes(p, 1); p += 1; return b[0] & 0xFF; }
        int u16() throws IOException { byte[] b = s.readBytes(p, 2); p += 2; return TextUtil.u16le(b, 0); }
        int u32() throws IOException { byte[] b = s.readBytes(p, 4); p += 4; return TextUtil.u32le(b, 0); }
        void skip(long n) { p += n; }
        byte[] bytes(int n) throws IOException { byte[] b = s.readBytes(p, n); p += n; return b; }
    }

    public static Disc parse(ByteSource src, String name) throws IOException {
        long len = src.length();
        byte[] tail = src.readBytes(len - 8, 8);
        int version = TextUtil.u32le(tail, 0);
        long hdr = TextUtil.u32le(tail, 4) & 0xFFFFFFFFL;
        if (version != V2 && version != V3 && version != V35) throw new IOException("Unknown DiscJuggler version");
        if (version == V35) hdr = len - hdr;
        if (hdr <= 0 || hdr >= len) throw new IOException("Bad DiscJuggler header offset");

        Disc disc = new Disc();
        disc.format = "DiscJuggler CDI";
        disc.imageName = name;
        disc.resources.add(src);
        Rd r = new Rd(src, hdr);
        int sessions = r.u16();
        long imagePos = 0;
        int trackNo = 1;
        for (int s = 1; s <= sessions; s++) {
            int tracks = r.u16();
            for (int t = 0; t < tracks; t++) {
                int tmp = r.u32();
                if (tmp != 0) r.skip(8);
                byte[] mark = r.bytes(20);
                if (!startsWith(mark, TRACK_MARK) || !startsWith(java.util.Arrays.copyOfRange(mark, 10, 20), TRACK_MARK))
                    throw new IOException("DiscJuggler track header not found (unsupported variant)");
                r.skip(4);
                int fnLen = r.u8();
                r.skip(fnLen);
                r.skip(11);
                r.skip(4);
                r.skip(4);
                tmp = r.u32();
                if (tmp == 0x80000000) r.skip(8);
                r.skip(2);
                int pregap = r.u32();
                int length = r.u32();
                r.skip(6);
                int mode = r.u32();
                r.skip(12);
                int startLba = r.u32();
                int total = r.u32();
                r.skip(16);
                int sizeCode = r.u32();
                int ss;
                switch (sizeCode) {
                    case 0: ss = 2048; break;
                    case 1: ss = 2336; break;
                    case 2: ss = 2352; break;
                    case 3: ss = 2368; break;
                    case 4: ss = 2448; break;
                    default: throw new IOException("Unknown DiscJuggler sector size code " + sizeCode);
                }
                r.skip(29);
                if (version != V2) {
                    r.skip(5);
                    tmp = r.u32();
                    if (tmp == 0xFFFFFFFF) r.skip(78);
                }
                Track tr = new Track();
                tr.number = trackNo++;
                tr.session = s;
                tr.audio = mode == 0;
                tr.mode = mode == 0 ? "AUDIO" : (mode == 1 ? "MODE1" : "MODE2");
                tr.index1 = startLba + pregap;
                if (pregap > 0 && tr.number > 1) tr.index0 = startLba;
                int dataSize = (!tr.audio && ss == 2048) ? 2048 : Math.min(ss, Disc.SECTOR);
                int skip = 0;
                if (tr.audio && ss > 2352) skip = 0;
                if (!tr.audio && ss == 2336) skip = 0;
                int first = tr.number == 1 ? pregap : 0; // track 1 pregap is the standard 150 sectors
                int count = pregap + length - first;
                if (count > 0)
                    disc.extents.add(new Extent.FileData(startLba + first, count, src, imagePos + (long) first * ss, ss, skip, dataSize, false));
                if (tr.number == 1) tr.index1 = startLba + pregap;
                tr.end = startLba + pregap + length;
                disc.tracks.add(tr);
                imagePos += (long) total * ss;
            }
            r.skip(12);
            if (version != V2) r.skip(1);
        }
        if (disc.tracks.isEmpty()) throw new IOException("No tracks in DiscJuggler image");
        // DiscJuggler LBAs count from the 150-sector lead-in pregap; normalise so track 1 starts at LBA 0
        Track t1 = disc.tracks.get(0);
        int bias = t1.index1;
        if (bias != 0) {
            java.util.List<Extent> fixed = new java.util.ArrayList<>();
            for (Extent e : disc.extents) {
                Extent.FileData f = (Extent.FileData) e;
                fixed.add(new Extent.FileData(f.lba - bias, f.count, f.src, f.offset, f.stride, f.skip, f.dataSize, f.swap));
            }
            disc.extents.clear();
            disc.extents.addAll(fixed);
            for (Track t : disc.tracks) {
                t.index1 -= bias;
                if (t.index0 >= 0) t.index0 -= bias;
                t.end -= bias;
            }
        }
        disc.warnings.add("DiscJuggler support is experimental — please report discs that read wrong");
        disc.finish();
        return disc;
    }

    private static boolean startsWith(byte[] a, byte[] p) {
        if (a.length < p.length) return false;
        for (int i = 0; i < p.length; i++) if (a[i] != p[i]) return false;
        return true;
    }
}
