package com.section9agent.vdr.engine;

import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;

/** Decodes binary CD-Text packs (18 bytes each, or 16 without CRC) into album/track fields. */
public final class CdText {
    private CdText() {}

    /** Applies block-0 CD-Text from raw packs to the disc. packSize is 18 or 16. */
    public static void apply(Disc disc, byte[] data, int packSize) {
        if (data == null || data.length < packSize) return;
        // pack type -> (track -> text bytes)
        Map<Integer, StringBuilder[]> texts = new HashMap<>();
        Map<Integer, Boolean> dbcs = new HashMap<>();
        Map<Integer, int[]> cursor = new HashMap<>(); // type -> {track}
        Map<Integer, java.io.ByteArrayOutputStream> raw = new HashMap<>();
        Map<Integer, Integer> rawStartTrack = new HashMap<>();
        for (int p = 0; p + 16 <= data.length; p += packSize) {
            int type = data[p] & 0xFF;
            int trk = data[p + 1] & 0x7F;
            int block = (data[p + 3] >> 4) & 0x07;
            boolean wide = (data[p + 3] & 0x80) != 0;
            if (block != 0) continue;
            if (type < 0x80 || type > 0x8F) continue;
            if (type == 0x88 || type == 0x89 || type == 0x8F) continue; // TOC / size info
            java.io.ByteArrayOutputStream bo = raw.get(type);
            if (bo == null) {
                bo = new java.io.ByteArrayOutputStream();
                raw.put(type, bo);
                rawStartTrack.put(type, trk);
                dbcs.put(type, wide);
            }
            bo.write(data, p + 4, 12);
        }
        Charset cs = Charset.forName("ISO-8859-1");
        for (Map.Entry<Integer, java.io.ByteArrayOutputStream> e : raw.entrySet()) {
            int type = e.getKey();
            byte[] b = e.getValue().toByteArray();
            int trk = rawStartTrack.get(type);
            boolean wide = dbcs.get(type);
            String prev = null;
            int i = 0;
            while (i < b.length && trk <= 99) {
                int j = i;
                if (wide) {
                    while (j + 1 < b.length && !(b[j] == 0 && b[j + 1] == 0)) j += 2;
                } else {
                    while (j < b.length && b[j] != 0) j++;
                }
                if (j >= b.length) break;
                String s = wide ? new String(b, i, j - i, Charset.forName("UTF-16BE")) : new String(b, i, j - i, cs);
                if (s.equals("\t") || s.equals("\t\t")) s = prev;
                set(disc, type, trk, s);
                prev = s;
                trk++;
                i = j + (wide ? 2 : 1);
            }
        }
    }

    private static void set(Disc d, int type, int trk, String s) {
        s = TextUtil.blankToNull(s);
        if (s == null) return;
        if (trk == 0) {
            switch (type) {
                case 0x80: if (d.title == null) d.title = s; break;
                case 0x81: if (d.performer == null) d.performer = s; break;
                case 0x82: if (d.songwriter == null) d.songwriter = s; break;
                case 0x87: if (d.genre == null) d.genre = s; break;
                case 0x8E: if (d.catalog == null) d.catalog = s; break;
                case 0x85: if (d.comment == null) d.comment = s; break;
                default: break;
            }
            return;
        }
        Track t = d.track(trk);
        if (t == null) return;
        switch (type) {
            case 0x80: if (t.title == null) t.title = s; break;
            case 0x81: if (t.performer == null) t.performer = s; break;
            case 0x82: if (t.songwriter == null) t.songwriter = s; break;
            case 0x83: if (t.composer == null) t.composer = s; break;
            case 0x8E: if (t.isrc == null) t.isrc = s; break;
            default: break;
        }
    }
}
