package com.section9agent.vdr.engine;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A mounted disc image: its table of contents plus a way to read any sector. */
public final class Disc implements Closeable {
    public static final int SECTOR = 2352;
    public static final int SAMPLES_PER_SECTOR = 588;
    /** Lead-out + lead-in + pregap between sessions of a multi-session (Enhanced) CD. */
    public static final int SESSION_GAP = 11400;

    public String format = "?";
    public String imageName = "";
    public final List<Track> tracks = new ArrayList<>();
    public final List<Extent> extents = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
    public final Set<Closeable> resources = new LinkedHashSet<>();

    // Album-level info found inside the image (CD-Text, cue REM lines...)
    public String title, performer, songwriter, genre, date, catalog, comment, cueDiscId;
    /** Absolute LBA where the lead-out starts (end of the last track). */
    public int leadOut;

    /** Swap audio byte order for the whole disc (fixes big-endian images). */
    public void setSwapAudio(boolean swap) {
        for (Extent e : extents) if (e instanceof Extent.FileData) ((Extent.FileData) e).swap ^= swap;
    }

    public List<Track> audioTracks() {
        List<Track> out = new ArrayList<>();
        for (Track t : tracks) if (t.audio) out.add(t);
        return out;
    }

    public boolean hasAudio() {
        for (Track t : tracks) if (t.audio) return true;
        return false;
    }

    public Track track(int number) {
        for (Track t : tracks) if (t.number == number) return t;
        return null;
    }

    /** Sorts extents/tracks and fills in track ends and the lead-out. Call after parsing. */
    public void finish() {
        extents.sort(Comparator.comparingInt(e -> e.lba));
        tracks.sort(Comparator.comparingInt(t -> t.number));
        int dataEnd = 0;
        for (Extent e : extents) dataEnd = Math.max(dataEnd, e.end());
        if (leadOut <= 0) leadOut = dataEnd;
        for (int i = 0; i < tracks.size(); i++) {
            Track t = tracks.get(i);
            if (t.end > t.index1) continue; // parser already set it
            Track n = i + 1 < tracks.size() ? tracks.get(i + 1) : null;
            if (n != null && n.session == t.session) {
                t.end = n.index0 >= 0 ? n.index0 : n.index1;
            } else {
                t.end = endOfDataFrom(t.index1, n == null ? Integer.MAX_VALUE : (n.index0 >= 0 ? n.index0 : n.index1));
            }
            if (t.end < t.index1) t.end = t.index1;
        }
        if (!tracks.isEmpty()) leadOut = Math.max(leadOut, tracks.get(tracks.size() - 1).end);
        if (!tracks.isEmpty() && tracks.get(tracks.size() - 1).end > leadOut) leadOut = tracks.get(tracks.size() - 1).end;
    }

    /** End of contiguous stored/zero data starting at lba, but not beyond limit. */
    private int endOfDataFrom(int lba, int limit) {
        int end = lba;
        for (Extent e : extents) {
            if (e.lba <= end && e.end() > end) end = Math.min(e.end(), limit);
        }
        // extents may be listed in order; loop again to follow chains
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Extent e : extents)
                if (e.lba <= end && e.end() > end && end < limit) { end = Math.min(e.end(), limit); grew = true; }
        }
        return end;
    }

    /** Reads n raw sectors from absolute LBA into out (n*2352 bytes). Missing sectors read as silence. */
    public void readSectors(int lba, int n, byte[] out, int off) throws IOException {
        int done = 0;
        while (done < n) {
            int cur = lba + done;
            Extent ex = find(cur);
            if (ex == null) {
                int next = nextStart(cur);
                int k = Math.min(n - done, next - cur);
                Arrays.fill(out, off + done * SECTOR, off + (done + k) * SECTOR, (byte) 0);
                done += k;
                continue;
            }
            int k = Math.min(n - done, ex.end() - cur);
            ex.read(cur - ex.lba, k, out, off + done * SECTOR);
            done += k;
        }
    }

    private int lastHit = 0;

    private Extent find(int lba) {
        int sz = extents.size();
        if (sz == 0) return null;
        if (lastHit < sz) {
            Extent e = extents.get(lastHit);
            if (lba >= e.lba && lba < e.end()) return e;
        }
        int lo = 0, hi = sz - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Extent e = extents.get(mid);
            if (lba < e.lba) hi = mid - 1;
            else if (lba >= e.end()) lo = mid + 1;
            else { lastHit = mid; return e; }
        }
        return null;
    }

    private int nextStart(int lba) {
        int best = Integer.MAX_VALUE;
        for (Extent e : extents) if (e.lba > lba && e.lba < best) best = e.lba;
        return best;
    }

    @Override public void close() {
        for (Closeable c : resources) {
            try { c.close(); } catch (IOException ignored) { }
        }
        resources.clear();
    }

    @Override public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(format).append(" \"").append(imageName).append("\" leadout=").append(leadOut).append('\n');
        if (performer != null || title != null) sb.append("  ").append(performer).append(" / ").append(title).append('\n');
        for (Track t : tracks) sb.append("  ").append(t).append(t.title != null ? "  \"" + t.title + "\"" : "").append('\n');
        for (String w : warnings) sb.append("  ! ").append(w).append('\n');
        return sb.toString();
    }
}
