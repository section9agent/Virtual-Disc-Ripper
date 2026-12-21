package com.section9agent.vdr.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Alcohol 120% / Daemon Tools .mds + .mdf (format 1.x). MDX / MDS 2.x are encrypted and not supported. */
public final class MdsParser {
    private MdsParser() {}

    public static Disc parse(ByteSource mds, String mdsName, FileResolver res) throws IOException {
        byte[] b = mds.readAll(16 << 20);
        if (b.length < 0x58 || !new String(b, 0, 16, StandardCharsets.ISO_8859_1).equals("MEDIA DESCRIPTOR"))
            throw new IOException("Not an Alcohol MDS file");
        int vMajor = b[16] & 0xFF;
        if (vMajor >= 2) throw new IOException("MDS version 2 (MDX/encrypted) images aren't supported. Convert to cue/bin or CHD first.");
        Disc disc = new Disc();
        disc.format = "Alcohol MDS";
        disc.imageName = mdsName;
        int sessions = TextUtil.u16le(b, 0x14);
        int sessOff = TextUtil.u32le(b, 0x50);
        java.util.Map<String, ByteSource> opened = new java.util.HashMap<>();
        for (int si = 0; si < sessions; si++) {
            int so = sessOff + si * 24;
            int sessNo = TextUtil.u16le(b, so + 8);
            int numBlocks = b[so + 10] & 0xFF;
            int tracksOff = TextUtil.u32le(b, so + 20);
            for (int bi = 0; bi < numBlocks; bi++) {
                int to = tracksOff + bi * 80;
                if (to + 80 > b.length) break;
                int mode = b[to] & 0xFF;
                int sub = b[to + 1] & 0xFF;
                int adrCtl = b[to + 2] & 0xFF;
                int point = b[to + 4] & 0xFF;
                if (point < 1 || point > 99) continue;
                int extraOff = TextUtil.u32le(b, to + 12);
                int sectorSize = TextUtil.u16le(b, to + 16);
                int startSector = TextUtil.u32le(b, to + 36);
                long startOffset = TextUtil.u64le(b, to + 40);
                int footerOff = TextUtil.u32le(b, to + 52);
                int pregap = 0, length = 0;
                if (extraOff > 0 && extraOff + 8 <= b.length) {
                    pregap = TextUtil.u32le(b, extraOff);
                    length = TextUtil.u32le(b, extraOff + 4);
                }
                String fname = null;
                if (footerOff > 0 && footerOff + 16 <= b.length) {
                    int nameOff = TextUtil.u32le(b, footerOff);
                    boolean wide = TextUtil.u32le(b, footerOff + 4) != 0;
                    fname = readName(b, nameOff, wide);
                }
                if (fname == null || fname.isEmpty() || fname.startsWith("*")) {
                    String ext = fname != null && fname.startsWith("*.") ? fname.substring(2) : "mdf";
                    fname = FileResolver.baseNoExt(mdsName) + "." + ext;
                }
                ByteSource src = opened.get(fname);
                if (src == null) {
                    src = res.openLenient(fname, mdsName, "mdf", "bin", "img");
                    opened.put(fname, src);
                    disc.resources.add(src);
                }
                Track t = new Track();
                t.number = point;
                t.session = sessNo == 0 ? si + 1 : sessNo;
                int lowMode = mode & 0x0F;
                t.audio = mode == 0xA9 || lowMode == 0x09 || (mode == 0 && (adrCtl & 0x04) == 0 && (adrCtl & 0x40) == 0);
                t.mode = t.audio ? "AUDIO" : (lowMode == 0x0A || lowMode == 0x02 ? "MODE1" : "MODE2");
                t.index1 = startSector;
                if (sectorSize <= 0) sectorSize = sub != 0 ? 2448 : 2352;
                int skip = 0;
                int dataSize = Math.min(sectorSize, Disc.SECTOR);
                if (!t.audio && sectorSize == 2048) dataSize = 2048;
                // pregap stored in file right before startOffset (when there's room)
                int inFilePregap = (int) Math.min(pregap, startOffset / sectorSize);
                if (point == 1) inFilePregap = 0;
                if (pregap > 0 && point > 1) t.index0 = startSector - pregap;
                if (pregap - inFilePregap > 0 && point > 1)
                    disc.extents.add(new Extent.Zero(startSector - pregap, pregap - inFilePregap));
                long fileStart = startOffset - (long) inFilePregap * sectorSize;
                int count = inFilePregap + length;
                if (length <= 0) {
                    count = (int) ((src.length() - fileStart) / sectorSize);
                }
                if (count > 0)
                    disc.extents.add(new Extent.FileData(startSector - inFilePregap, count, src, fileStart, sectorSize, skip, dataSize, false));
                t.end = startSector + Math.max(0, length);
                if (length <= 0) t.end = 0;
                disc.tracks.add(t);
            }
        }
        if (disc.tracks.isEmpty()) throw new IOException("No tracks found in MDS file");
        disc.finish();
        return disc;
    }

    private static String readName(byte[] b, int off, boolean wide) {
        if (off <= 0 || off >= b.length) return null;
        if (wide) {
            int e = off;
            while (e + 1 < b.length && !(b[e] == 0 && b[e + 1] == 0)) e += 2;
            return new String(b, off, e - off, StandardCharsets.UTF_16LE);
        }
        int e = off;
        while (e < b.length && b[e] != 0) e++;
        return new String(b, off, e - off, StandardCharsets.ISO_8859_1);
    }
}
