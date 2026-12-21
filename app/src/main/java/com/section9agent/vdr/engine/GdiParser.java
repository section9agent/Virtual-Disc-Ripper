package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.List;

/** Dreamcast GD-ROM .gdi: one raw file per track; audio tracks are ordinary CD audio. */
public final class GdiParser {
    private GdiParser() {}

    public static Disc parse(String text, String gdiName, FileResolver res) throws IOException {
        Disc disc = new Disc();
        disc.format = "Dreamcast GDI";
        disc.imageName = gdiName;
        String[] lines = text.split("\r\n|\r|\n");
        int n = -1;
        for (String line : lines) {
            List<String> tok = TextUtil.tokens(line);
            if (tok.isEmpty()) continue;
            if (n < 0) { n = Integer.parseInt(tok.get(0)); continue; }
            if (tok.size() < 6) continue;
            int num = Integer.parseInt(tok.get(0));
            int lba = Integer.parseInt(tok.get(1));
            int type = Integer.parseInt(tok.get(2));
            int ss = Integer.parseInt(tok.get(3));
            String fname = tok.get(4);
            long off = Long.parseLong(tok.get(5));
            DataFile df = DataFile.open(disc, res, fname, "BINARY", gdiName);
            Track t = new Track();
            t.number = num;
            t.audio = type == 0;
            t.mode = t.audio ? "AUDIO" : "MODE1";
            t.session = lba >= 45000 ? 2 : 1; // high-density area
            t.index1 = lba;
            int count = (int) ((df.dataLength - off + ss - 1) / ss);
            // GDI audio tracks after the first include a 150-sector pregap at the start of the file
            disc.extents.add(new Extent.FileData(lba, count, df.src, df.dataOffset + off, ss, 0, (!t.audio && ss == 2048) ? 2048 : Math.min(ss, Disc.SECTOR), false));
            t.end = lba + count;
            disc.tracks.add(t);
        }
        if (disc.tracks.isEmpty()) throw new IOException("GDI file has no tracks");
        disc.finish();
        return disc;
    }
}
