package com.section9agent.vdr.engine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** The IDs online databases use to recognise a CD from its table of contents. */
public final class DiscIds {
    public final int firstTrack, lastTrack;
    /** Lead-out and track offsets as frame addresses (LBA + 150) for the audio session. */
    public final int leadOut;
    public final int[] offsets;
    public final String musicBrainz;
    public final String musicBrainzToc;
    public final long cddb;
    public final int cddbTrackCount;
    public final int[] cddbOffsets;
    public final int cddbSeconds;
    public final long arId1, arId2;
    public final int arTrackCount;

    private DiscIds(Disc d) {
        List<Track> all = d.tracks;
        // Audio session view used by MusicBrainz / AccurateRip: drop a trailing data track of an Enhanced CD.
        List<Track> sel = new ArrayList<>(all);
        int lo = d.leadOut;
        if (sel.size() > 1) {
            Track last = sel.get(sel.size() - 1);
            Track prev = sel.get(sel.size() - 2);
            if (!last.audio && prev.audio && (last.session > prev.session || last.index1 - prev.end >= Disc.SESSION_GAP - 150)) {
                sel.remove(sel.size() - 1);
                lo = (last.index0 >= 0 ? last.index0 : last.index1) - Disc.SESSION_GAP + (last.index0 >= 0 ? 150 : 0);
                if (lo <= prev.index1) lo = prev.end;
            }
        }
        firstTrack = sel.isEmpty() ? 1 : sel.get(0).number;
        lastTrack = sel.isEmpty() ? 1 : sel.get(sel.size() - 1).number;
        leadOut = lo + 150;
        offsets = new int[sel.size()];
        for (int i = 0; i < sel.size(); i++) offsets[i] = sel.get(i).index1 + 150;

        musicBrainz = mbId();
        StringBuilder toc = new StringBuilder();
        toc.append(firstTrack).append('+').append(lastTrack).append('+').append(leadOut);
        for (int o : offsets) toc.append('+').append(o);
        musicBrainzToc = toc.toString();

        // CDDB uses every track and the real lead-out
        cddbTrackCount = all.size();
        cddbOffsets = new int[all.size()];
        long n = 0;
        for (int i = 0; i < all.size(); i++) {
            cddbOffsets[i] = all.get(i).index1 + 150;
            n += digitSum(cddbOffsets[i] / 75);
        }
        int fullLead = d.leadOut + 150;
        cddbSeconds = fullLead / 75;
        int t = fullLead / 75 - (all.isEmpty() ? 2 : cddbOffsets[0] / 75);
        cddb = ((n % 0xFF) << 24 | (long) t << 8 | all.size()) & 0xFFFFFFFFL;

        // AccurateRip: audio tracks only, plain LBAs
        long id1 = 0, id2 = 0;
        int k = 0;
        for (Track tr : sel) {
            if (!tr.audio) continue;
            k++;
        }
        int idx = 0;
        for (Track tr : sel) {
            idx++;
            int off = tr.index1;
            if (!tr.audio) continue;
            id1 += off;
            id2 += (long) Math.max(off, 1) * idx;
        }
        id1 += lo;
        id2 += (long) lo * (idx + 1);
        arId1 = id1 & 0xFFFFFFFFL;
        arId2 = id2 & 0xFFFFFFFFL;
        arTrackCount = k;
    }

    public static DiscIds of(Disc d) { return new DiscIds(d); }

    private static int digitSum(int n) {
        int s = 0;
        while (n > 0) { s += n % 10; n /= 10; }
        return s;
    }

    private String mbId() {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("%02X", firstTrack));
            sb.append(String.format("%02X", lastTrack));
            sb.append(String.format("%08X", leadOut));
            for (int i = 1; i <= 99; i++) {
                int idx = i - firstTrack;
                int v = (i >= firstTrack && idx < offsets.length) ? offsets[idx] : 0;
                sb.append(String.format("%08X", v));
            }
            byte[] h = sha.digest(sb.toString().getBytes(StandardCharsets.US_ASCII));
            String b64 = Base64.getEncoder().encodeToString(h);
            return b64.replace('+', '.').replace('/', '_').replace('=', '-');
        } catch (Exception e) {
            return "";
        }
    }

    public String cddbHex() { return String.format("%08x", cddb); }

    /** AccurateRip database file URL for this disc. */
    public String accurateRipUrl() {
        String i1 = String.format("%08x", arId1);
        return "http://www.accuraterip.com/accuraterip/" + i1.charAt(7) + "/" + i1.charAt(6) + "/" + i1.charAt(5)
                + "/dBAR-" + String.format("%03d", arTrackCount) + "-" + i1 + "-" + String.format("%08x", arId2) + "-" + cddbHex() + ".bin";
    }
}
