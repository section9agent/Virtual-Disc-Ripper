package com.section9agent.vdr.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** A lone .iso / .bin / .img / .raw with no descriptor: work out what it holds. */
public final class RawImage {
    private RawImage() {}

    private static final byte[] SYNC = {0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
            (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0};

    public static Disc parse(ByteSource src, String name) throws IOException {
        Disc disc = new Disc();
        disc.imageName = name;
        disc.resources.add(src);
        long len = src.length();
        byte[] head = src.readBytes(0, (int) Math.min(len, 16));
        boolean sync = len >= 16 && java.util.Arrays.equals(java.util.Arrays.copyOf(head, 12), SYNC);
        boolean iso = false;
        if (len >= 16 * 2048 + 6) {
            byte[] pvd = src.readBytes(16 * 2048, 6);
            iso = pvd[0] == 1 && new String(pvd, 1, 5, StandardCharsets.ISO_8859_1).equals("CD001");
        }
        Track t = new Track();
        t.number = 1;
        t.index1 = 0;
        if (iso) {
            disc.format = "ISO 9660";
            t.audio = false;
            t.mode = "MODE1/2048";
            int n = (int) (len / 2048);
            disc.extents.add(new Extent.FileData(0, n, src, 0, 2048, 0, 2048, false));
            t.end = n;
            disc.warnings.add("This is a data-only ISO image: it has no CD audio tracks to rip.");
        } else if (sync) {
            disc.format = "Raw data image";
            t.audio = false;
            int mode = head[15] & 0xFF;
            t.mode = mode == 2 ? "MODE2/2352" : "MODE1/2352";
            int n = (int) (len / 2352);
            disc.extents.add(new Extent.FileData(0, n, src, 0, 2352, false));
            t.end = n;
            disc.warnings.add("Raw data track with no cue sheet. If the disc also had audio tracks, open its .cue instead.");
        } else if (len % 2352 == 0 || len % 2048 != 0) {
            disc.format = "Raw audio image";
            t.audio = true;
            t.mode = "AUDIO";
            int n = (int) ((len + 2351) / 2352);
            disc.extents.add(new Extent.FileData(0, n, src, 0, 2352, false));
            t.end = n;
            disc.warnings.add("No cue sheet, so the whole image is shown as one track. Open the matching .cue to get separate tracks.");
        } else {
            disc.format = "Data image";
            t.audio = false;
            t.mode = "MODE1/2048";
            int n = (int) (len / 2048);
            disc.extents.add(new Extent.FileData(0, n, src, 0, 2048, 0, 2048, false));
            t.end = n;
            disc.warnings.add("Looks like a data image; there is no audio to rip.");
        }
        disc.tracks.add(t);
        disc.finish();
        if (t.audio && ByteOrderGuess.looksSwapped(disc)) {
            disc.setSwapAudio(true);
            disc.warnings.add("Audio was stored big-endian; byte order corrected automatically.");
        }
        return disc;
    }
}
