package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/** Reads track audio out of a mounted Disc exactly like a secure ripper reads a real CD. */
public final class Ripper {
    private Ripper() {}

    public enum GapMode {
        /** Pregaps go at the end of the previous track (EAC default, gapless playback). */
        APPEND,
        /** Pregaps go at the start of their own track. */
        PREPEND,
        /** Pregaps are left out of every file. */
        LEAVE_OUT
    }

    public interface Listener {
        /** Sectors done out of total for the current job. */
        void progress(long done, long total);
        boolean cancelled();
    }

    /** Sector range [start, end) to rip. */
    public static final class Range {
        public final int start, end;
        public Range(int start, int end) { this.start = start; this.end = end; }
        public int sectors() { return Math.max(0, end - start); }
        public long samples() { return (long) sectors() * Disc.SAMPLES_PER_SECTOR; }
    }

    public static final class Result {
        public long crc32;
        public long crc32NoSilence;
        public long samples;
        public long peak; // max |sample| (0..32768)
        public boolean silent;
        public String outputName;
        public String error;
    }

    private static Track nextInSession(Disc d, Track t) {
        int i = d.tracks.indexOf(t);
        if (i >= 0 && i + 1 < d.tracks.size()) {
            Track n = d.tracks.get(i + 1);
            if (n.session == t.session) return n;
        }
        return null;
    }

    public static Range range(Disc d, Track t, GapMode mode) {
        Track n = nextInSession(d, t);
        switch (mode) {
            case PREPEND: {
                int start = (t.index0 >= 0 && t.number != firstAudio(d)) ? t.index0 : t.index1;
                return new Range(start, t.end);
            }
            case LEAVE_OUT:
                return new Range(t.index1, t.end);
            default: {
                int end = (n != null && n.audio) ? n.index1 : t.end;
                return new Range(t.index1, end);
            }
        }
    }

    private static int firstAudio(Disc d) {
        for (Track t : d.tracks) if (t.audio) return t.number;
        return 1;
    }

    /** Hidden track one audio (the pregap before track 1), or null if none. */
    public static Range htoa(Disc d) {
        Track t = d.track(firstAudio(d));
        if (t == null || t.index0 < 0 || t.index1 - t.index0 < 75) return null;
        return new Range(t.index0, t.index1);
    }

    /** Whole audio session as one range (for single-file image rips). */
    public static Range wholeDisc(Disc d, boolean includeHtoa) {
        List<Track> a = d.audioTracks();
        if (a.isEmpty()) return new Range(0, 0);
        Track f = a.get(0), l = a.get(a.size() - 1);
        int s = includeHtoa && f.index0 >= 0 ? f.index0 : f.index1;
        return new Range(s, l.end);
    }

    /** True if every sample in the range is zero. */
    public static boolean isSilent(Disc d, Range r) throws IOException {
        byte[] buf = new byte[Disc.SECTOR * 75];
        for (int lba = r.start; lba < r.end; lba += 75) {
            int n = Math.min(75, r.end - lba);
            d.readSectors(lba, n, buf, 0);
            for (int i = 0; i < n * Disc.SECTOR; i++) if (buf[i] != 0) return false;
        }
        return true;
    }

    /** Reads the range and feeds the encoder (encoder must be opened by the caller). */
    public static Result rip(Disc d, Range r, AudioEncoder enc, Listener l, long[] progressBase, long progressTotal) throws IOException {
        Result res = new Result();
        CRC32 crc = new CRC32();
        CRC32 crcNs = new CRC32();
        final int chunk = 75 * 4; // 4 seconds
        byte[] buf = new byte[Disc.SECTOR * chunk];
        long peak = 0;
        boolean silent = true;
        for (int lba = r.start; lba < r.end; lba += chunk) {
            if (l != null && l.cancelled()) throw new java.io.InterruptedIOException("Cancelled");
            int n = Math.min(chunk, r.end - lba);
            d.readSectors(lba, n, buf, 0);
            int len = n * Disc.SECTOR;
            crc.update(buf, 0, len);
            for (int i = 0; i + 1 < len; i += 2) {
                int s = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                if (s != 0) {
                    silent = false;
                    crcNs.update(buf[i]);
                    crcNs.update(buf[i + 1]);
                    int a = Math.abs(s);
                    if (a > peak) peak = a;
                }
            }
            enc.write(buf, 0, len);
            if (progressBase != null) progressBase[0] += n;
            if (l != null) l.progress(progressBase != null ? progressBase[0] : (lba + n - r.start), progressTotal > 0 ? progressTotal : r.sectors());
        }
        res.crc32 = crc.getValue();
        res.crc32NoSilence = crcNs.getValue();
        res.samples = r.samples();
        res.peak = peak;
        res.silent = silent;
        return res;
    }

    /** Ripping plan for the selected tracks. */
    public static List<Range> plan(Disc d, List<Track> tracks, GapMode mode) {
        List<Range> out = new ArrayList<>();
        for (Track t : tracks) out.add(range(d, t, mode));
        return out;
    }
}
