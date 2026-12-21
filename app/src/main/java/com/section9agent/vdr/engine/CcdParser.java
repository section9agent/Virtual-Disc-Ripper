package com.section9agent.vdr.engine;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** CloneCD: .ccd + .img (+ .sub, .cdt). The .img holds raw 2352-byte sectors of every track. */
public final class CcdParser {
    private CcdParser() {}

    private static Map<String, Map<String, String>> ini(String text) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        Map<String, String> cur = null;
        for (String line : text.split("\r\n|\r|\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith(";")) continue;
            if (line.startsWith("[") && line.endsWith("]")) {
                cur = new LinkedHashMap<>();
                out.put(line.substring(1, line.length() - 1).trim().toUpperCase(Locale.ROOT), cur);
            } else if (cur != null) {
                int eq = line.indexOf('=');
                if (eq > 0) cur.put(line.substring(0, eq).trim().toUpperCase(Locale.ROOT), line.substring(eq + 1).trim());
            }
        }
        return out;
    }

    private static int num(Map<String, String> m, String k, int def) {
        if (m == null) return def;
        String v = m.get(k);
        if (v == null) return def;
        v = v.trim();
        try {
            if (v.startsWith("0x") || v.startsWith("0X")) return Integer.parseInt(v.substring(2), 16);
            return Integer.parseInt(v);
        } catch (NumberFormatException e) { return def; }
    }

    public static Disc parse(String text, String ccdName, FileResolver res) throws IOException {
        Map<String, Map<String, String>> s = ini(text);
        Disc disc = new Disc();
        disc.format = "CloneCD";
        disc.imageName = ccdName;
        Map<String, String> d = s.get("DISC");
        if (d != null && d.get("CATALOG") != null) disc.catalog = d.get("CATALOG");

        // TOC entries
        TreeMap<Integer, int[]> trackEntries = new TreeMap<>(); // point -> {session, plba, control}
        Map<Integer, Integer> sessionLeadOut = new HashMap<>();
        for (Map.Entry<String, Map<String, String>> e : s.entrySet()) {
            if (!e.getKey().startsWith("ENTRY")) continue;
            Map<String, String> m = e.getValue();
            int point = num(m, "POINT", -1);
            int sess = num(m, "SESSION", 1);
            int ctl = num(m, "CONTROL", 0);
            int plba = num(m, "PLBA", Integer.MIN_VALUE);
            if (plba == Integer.MIN_VALUE) {
                plba = (num(m, "PMIN", 0) * 60 + num(m, "PSEC", 0)) * 75 + num(m, "PFRAME", 0) - 150;
            }
            int adr = num(m, "ADR", 1);
            if (adr != 1) continue;
            if (point >= 1 && point <= 99) trackEntries.put(point, new int[]{sess, plba, ctl});
            else if (point == 0xA2) sessionLeadOut.put(sess, plba);
        }
        if (trackEntries.isEmpty()) throw new IOException("CloneCD file has no track entries");

        ByteSource img = res.openLenient(FileResolver.baseNoExt(ccdName) + ".img", ccdName, "img", "bin", "raw");
        disc.resources.add(img);
        long imgLen = img.length();

        List<Integer> nums = new ArrayList<>(trackEntries.keySet());
        long byteCursor = 0;
        for (int i = 0; i < nums.size(); i++) {
            int point = nums.get(i);
            int[] te = trackEntries.get(point);
            Track t = new Track();
            t.number = point;
            t.session = te[0];
            t.audio = (te[2] & 0x04) == 0;
            t.preEmphasis = (te[2] & 0x01) != 0;
            t.copyPermitted = (te[2] & 0x02) != 0;
            t.index1 = te[1];
            Map<String, String> tm = s.get("TRACK " + point);
            if (tm != null) {
                int mode = num(tm, "MODE", t.audio ? 0 : 1);
                t.mode = mode == 0 ? "AUDIO" : (mode == 2 ? "MODE2" : "MODE1");
                int i0 = num(tm, "INDEX 0", Integer.MIN_VALUE);
                int i1 = num(tm, "INDEX 1", Integer.MIN_VALUE);
                if (i1 != Integer.MIN_VALUE) t.index1 = i1;
                if (i0 != Integer.MIN_VALUE && i0 < t.index1) t.index0 = i0;
                if (tm.get("ISRC") != null) t.isrc = tm.get("ISRC");
            } else t.mode = t.audio ? "AUDIO" : "MODE1";
            // Area of this track: from its index0 (or index1) to the next track / session lead-out
            int start = t.index0 >= 0 ? t.index0 : t.index1;
            if (point == nums.get(0)) start = Math.min(start, t.index1);
            int end;
            if (i + 1 < nums.size() && trackEntries.get(nums.get(i + 1))[0] == t.session) {
                Map<String, String> nm = s.get("TRACK " + nums.get(i + 1));
                int n0 = num(nm, "INDEX 0", Integer.MIN_VALUE);
                end = n0 != Integer.MIN_VALUE ? n0 : trackEntries.get(nums.get(i + 1))[1];
            } else {
                Integer lo = sessionLeadOut.get(t.session);
                end = lo != null ? lo : (int) (start + (imgLen - byteCursor) / Disc.SECTOR);
            }
            // Track 1 data in the .img starts at LBA 0 (index0 of track 1 is usually negative)
            int fileStart = Math.max(start, i == 0 ? 0 : start);
            if (i == 0 && t.index0 >= 0 && t.index0 < 0) fileStart = 0;
            int count = Math.max(0, end - fileStart);
            long maxSectors = (imgLen - byteCursor) / Disc.SECTOR;
            if (count > maxSectors) {
                disc.warnings.add("Image is shorter than the TOC says (track " + point + ")");
                count = (int) Math.max(0, maxSectors);
            }
            if (count > 0) disc.extents.add(new Extent.FileData(fileStart, count, img, byteCursor, Disc.SECTOR, false));
            byteCursor += (long) count * Disc.SECTOR;
            t.end = end;
            disc.tracks.add(t);
        }
        disc.finish();

        // CD-Text: [CDText] section with hex entries, or a .cdt file
        Map<String, String> cdt = s.get("CDTEXT");
        if (cdt != null) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            int entries = num(cdt, "ENTRIES", 0);
            for (int i = 0; i < entries; i++) {
                String line = cdt.get("ENTRY " + i);
                if (line == null) line = cdt.get(String.valueOf(i));
                if (line == null) continue;
                for (String h : line.trim().split("\\s+")) {
                    try { bo.write(Integer.parseInt(h, 16)); } catch (NumberFormatException ignored) { }
                }
            }
            CdText.apply(disc, bo.toByteArray(), 16);
        }
        String cdtName = res.findName(FileResolver.baseNoExt(ccdName) + ".cdt");
        if (cdtName != null) {
            try (ByteSource c = res.open(cdtName)) {
                byte[] b = c.readAll(1 << 20);
                int off = (b.length % 18 == 4) ? 4 : 0;
                CdText.apply(disc, java.util.Arrays.copyOfRange(b, off, b.length), 18);
            }
        }
        return disc;
    }
}
