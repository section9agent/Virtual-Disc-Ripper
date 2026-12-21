package com.section9agent.vdr.engine;

import java.io.IOException;

/**
 * Real music changes smoothly from sample to sample; the same bytes read in the wrong byte order
 * look like white noise. Comparing both readings tells us which order an image uses.
 */
public final class ByteOrderGuess {
    private ByteOrderGuess() {}

    /** True if the disc's audio as currently mapped looks byte-swapped. */
    public static boolean looksSwapped(Disc d) {
        double asIs = 0, swapped = 0;
        byte[] buf = new byte[Disc.SECTOR * 10];
        int probes = 0;
        for (Track t : d.audioTracks()) {
            int len = t.end - t.index1;
            if (len < 40) continue;
            for (int k = 1; k <= 4; k++) {
                int lba = t.index1 + (int) ((long) len * k / 5);
                try {
                    d.readSectors(lba, 10, buf, 0);
                } catch (IOException e) {
                    continue;
                }
                asIs += roughness(buf, false);
                swapped += roughness(buf, true);
                probes++;
            }
            if (probes >= 16) break;
        }
        if (probes == 0 || asIs == 0) return false;
        return swapped * 1.5 < asIs;
    }

    static double roughness(byte[] b, boolean swap) {
        double sum = 0;
        int prevL = 0, prevR = 0;
        for (int i = 0; i + 3 < b.length; i += 4) {
            int l, r;
            if (!swap) {
                l = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
                r = (short) ((b[i + 2] & 0xFF) | (b[i + 3] << 8));
            } else {
                l = (short) ((b[i + 1] & 0xFF) | (b[i] << 8));
                r = (short) ((b[i + 3] & 0xFF) | (b[i + 2] << 8));
            }
            if (i > 0) sum += Math.abs(l - prevL) + Math.abs(r - prevR);
            prevL = l;
            prevR = r;
        }
        return sum;
    }
}
