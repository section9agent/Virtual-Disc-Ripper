package com.section9agent.vdr.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Nero Burning ROM .nrg (version 1 "NERO" and version 2 "NER5"), DAO and TAO. */
public final class NrgParser {
    private NrgParser() {}

    public static Disc parse(ByteSource src, String name) throws IOException {
        long len = src.length();
        byte[] tail = src.readBytes(len - 12, 12);
        long chunkPos;
        boolean v2;
        if (new String(tail, 0, 4, StandardCharsets.ISO_8859_1).equals("NER5")) {
            chunkPos = TextUtil.u64be(tail, 4);
            v2 = true;
        } else if (new String(tail, 4, 4, StandardCharsets.ISO_8859_1).equals("NERO")) {
            chunkPos = TextUtil.u32be(tail, 8) & 0xFFFFFFFFL;
            v2 = false;
        } else throw new IOException("Not a Nero image (no NERO/NER5 footer)");

        Disc disc = new Disc();
        disc.format = "Nero NRG";
        disc.imageName = name;
        disc.resources.add(src);

        TreeMap<Integer, Integer> idx0 = new TreeMap<>(), idx1 = new TreeMap<>(), ctl = new TreeMap<>();
        List<long[]> daoTracks = new ArrayList<>(); // {track, sectorSize, mode, off0, off1, end}
        List<long[]> taoTracks = new ArrayList<>(); // {offset, size, mode, lba}
        List<Integer> sessionTrackCounts = new ArrayList<>();
        byte[] cdText = null;
        int daoFirstTrackRunning = 1;

        long pos = chunkPos;
        byte[] h = new byte[8];
        while (pos + 8 <= len) {
            src.readFully(pos, h, 0, 8);
            String id = new String(h, 0, 4, StandardCharsets.ISO_8859_1);
            int size = TextUtil.u32be(h, 4);
            if (id.equals("END!")) break;
            if (size < 0 || pos + 8 + size > len) break;
            byte[] c = src.readBytes(pos + 8, size);
            switch (id) {
                case "CUEX":
                case "CUES":
                    for (int o = 0; o + 8 <= c.length; o += 8) {
                        int adrCtl = c[o] & 0xFF;
                        int trk = Msf.bcd(c[o + 1] & 0xFF);
                        int ix = Msf.bcd(c[o + 2] & 0xFF);
                        int lba;
                        if (id.equals("CUEX")) lba = TextUtil.u32be(c, o + 4);
                        else lba = (Msf.bcd(c[o + 5] & 0xFF) * 60 + Msf.bcd(c[o + 6] & 0xFF)) * 75 + Msf.bcd(c[o + 7] & 0xFF) - 150;
                        if (trk < 1 || trk > 99) continue;
                        if (ix == 0) idx0.put(trk, lba);
                        if (ix == 1) { idx1.put(trk, lba); ctl.put(trk, adrCtl); }
                    }
                    break;
                case "DAOX":
                case "DAOI": {
                    boolean x = id.equals("DAOX");
                    int first = c[20] & 0xFF, last = c[21] & 0xFF;
                    int entry = x ? 42 : 30;
                    int t = first > 0 ? first : daoFirstTrackRunning;
                    for (int o = 22; o + entry <= c.length && t <= (last > 0 ? last : 99); o += entry, t++) {
                        int ss = TextUtil.u16be(c, o + 12);
                        int mode = c[o + 14] & 0xFF;
                        long o0, o1, e;
                        if (x) { o0 = TextUtil.u64be(c, o + 18); o1 = TextUtil.u64be(c, o + 26); e = TextUtil.u64be(c, o + 34); }
                        else { o0 = TextUtil.u32be(c, o + 18) & 0xFFFFFFFFL; o1 = TextUtil.u32be(c, o + 22) & 0xFFFFFFFFL; e = TextUtil.u32be(c, o + 26) & 0xFFFFFFFFL; }
                        daoTracks.add(new long[]{t, ss, mode, o0, o1, e});
                    }
                    daoFirstTrackRunning = t;
                    break;
                }
                case "ETNF":
                    for (int o = 0; o + 20 <= c.length; o += 20)
                        taoTracks.add(new long[]{TextUtil.u32be(c, o) & 0xFFFFFFFFL, TextUtil.u32be(c, o + 4) & 0xFFFFFFFFL, TextUtil.u32be(c, o + 8), TextUtil.u32be(c, o + 12)});
                    break;
                case "ETN2":
                    for (int o = 0; o + 32 <= c.length; o += 32)
                        taoTracks.add(new long[]{TextUtil.u64be(c, o), TextUtil.u64be(c, o + 8), TextUtil.u32be(c, o + 16), TextUtil.u32be(c, o + 20)});
                    break;
                case "SINF":
                    if (c.length >= 4) sessionTrackCounts.add(TextUtil.u32be(c, 0));
                    break;
                case "CDTX":
                    cdText = c;
                    break;
                default:
                    break;
            }
            pos += 8 + size;
        }

        int[] sessionOf = new int[100];
        {
            int s = 1, n = 0, t = 1;
            for (int cnt : sessionTrackCounts) { for (int k = 0; k < cnt && t < 100; k++) sessionOf[t++] = s; s++; n++; }
            for (; t < 100; t++) sessionOf[t] = Math.max(1, s - (n > 0 ? 1 : 0));
        }

        if (!daoTracks.isEmpty()) {
            for (long[] d : daoTracks) {
                int num = (int) d[0];
                int ss = (int) d[1];
                if (ss <= 0) ss = 2352;
                Track t = new Track();
                t.number = num;
                t.session = sessionOf[Math.min(num, 99)];
                Integer c = ctl.get(num);
                int mode = (int) d[2];
                t.audio = c != null ? ((c & 0x40) == 0) : (mode == 7 || mode == 0x10);
                t.mode = t.audio ? "AUDIO" : "DATA";
                long off0 = d[3], off1 = d[4], end = d[5];
                int lba1 = idx1.containsKey(num) ? idx1.get(num) : -1;
                int pre = (int) ((off1 - off0) / ss);
                if (lba1 < 0) lba1 = (int) (off1 / ss); // rough fallback
                t.index1 = lba1;
                if (pre > 0) t.index0 = lba1 - pre;
                int count = (int) ((end - off0) / ss);
                int startLba = lba1 - pre;
                if (num == 1 && startLba < 0) { // nero stores the first 150-sector pregap sometimes
                    long skipBytes = (long) (-startLba) * ss;
                    off0 += skipBytes;
                    count -= -startLba;
                    startLba = 0;
                    t.index0 = -1;
                }
                int dataSize = (!t.audio && ss == 2048) ? 2048 : Math.min(ss, Disc.SECTOR);
                if (count > 0) disc.extents.add(new Extent.FileData(startLba, count, src, off0, ss, 0, dataSize, false));
                t.end = startLba + Math.max(count, 0);
                disc.tracks.add(t);
            }
        } else if (!taoTracks.isEmpty()) {
            int num = 1;
            for (long[] d : taoTracks) {
                Track t = new Track();
                t.number = num;
                t.session = sessionOf[Math.min(num, 99)];
                int mode = (int) d[2];
                int ss = (mode == 7 || mode == 6 || mode == 5) ? 2352 : (mode == 3 ? 2336 : 2048);
                if (mode >= 0x0F) ss = 2448;
                t.audio = mode == 7 || mode == 0x10;
                t.mode = t.audio ? "AUDIO" : "DATA";
                int lba = (int) d[3];
                if (idx1.containsKey(num)) lba = idx1.get(num);
                int count = (int) (d[1] / ss);
                t.index1 = lba;
                if (count > 0) disc.extents.add(new Extent.FileData(lba, count, src, d[0], ss, 0, Math.min(ss, Disc.SECTOR), false));
                t.end = lba + count;
                disc.tracks.add(t);
                num++;
            }
        } else throw new IOException("Nero image has no track information");

        disc.finish();
        if (cdText != null) CdText.apply(disc, cdText, 18);
        return disc;
    }
}
