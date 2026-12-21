package com.section9agent.vdr.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * AccurateRip check: computes each audio track's AR v1/v2 checksums from the image and compares them
 * with the AccurateRip database of real-world rips. A match means the image is bit-perfect.
 */
public final class AccurateRip {
    private AccurateRip() {}

    public static final class TrackCheck {
        public int track;
        public long v1, v2;
        public int confidenceV1 = -1, confidenceV2 = -1; // -1 = no db entry for this track
        public int bestConfidence() { return Math.max(confidenceV1, confidenceV2); }
        public boolean matched() { return confidenceV1 > 0 || confidenceV2 > 0; }
    }

    public static final class Report {
        public final List<TrackCheck> tracks = new ArrayList<>();
        public boolean discFound;
        public String url;
        public String message;
    }

    /** Checksums for every audio track, using AccurateRip's track boundaries (index 01 to index 01). */
    public static Report compute(Disc d, Ripper.Listener l) throws IOException {
        Report rep = new Report();
        DiscIds ids = DiscIds.of(d);
        rep.url = ids.accurateRipUrl();
        List<Track> audio = d.audioTracks();
        // the audio session only
        List<Track> session = new ArrayList<>();
        for (Track t : audio) if (t.session == audio.get(0).session) session.add(t);
        long total = 0;
        for (Track t : session) total += Ripper.range(d, t, Ripper.GapMode.APPEND).sectors();
        long done = 0;
        byte[] buf = new byte[Disc.SECTOR * 75];
        for (int i = 0; i < session.size(); i++) {
            Track t = session.get(i);
            Ripper.Range r = Ripper.range(d, t, Ripper.GapMode.APPEND);
            boolean first = i == 0, last = i == session.size() - 1;
            long samples = r.samples();
            long skipStart = first ? 5 * 588 - 1 : 0;
            long stopAt = last ? samples - 5 * 588 : samples;
            long v1 = 0, v2 = 0;
            long pos = 0; // 0-based sample index in track
            for (int lba = r.start; lba < r.end; lba += 75) {
                if (l != null && l.cancelled()) throw new java.io.InterruptedIOException("Cancelled");
                int n = Math.min(75, r.end - lba);
                d.readSectors(lba, n, buf, 0);
                int words = n * 588;
                for (int k = 0; k < words; k++, pos++) {
                    if (pos < skipStart || pos >= stopAt) continue;
                    int o = k * 4;
                    long w = (buf[o] & 0xFFL) | (buf[o + 1] & 0xFFL) << 8 | (buf[o + 2] & 0xFFL) << 16 | (buf[o + 3] & 0xFFL) << 24;
                    long mul = pos + 1;
                    v1 = (v1 + w * mul) & 0xFFFFFFFFL;
                    long prod = w * mul;
                    v2 = (v2 + (prod & 0xFFFFFFFFL) + (prod >>> 32)) & 0xFFFFFFFFL;
                }
                done += n;
                if (l != null) l.progress(done, total);
            }
            TrackCheck c = new TrackCheck();
            c.track = t.number;
            c.v1 = v1;
            c.v2 = v2;
            rep.tracks.add(c);
        }
        return rep;
    }

    /** Downloads the AccurateRip entry and fills in confidences. */
    public static void lookup(Report rep, String userAgent) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(rep.url).openConnection();
            c.setRequestProperty("User-Agent", userAgent);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            int code = c.getResponseCode();
            if (code == 404) {
                rep.discFound = false;
                rep.message = "This disc isn't in the AccurateRip database.";
                return;
            }
            if (code != 200) {
                rep.message = "AccurateRip server answered HTTP " + code;
                return;
            }
            byte[] data;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                data = bo.toByteArray();
            }
            rep.discFound = true;
            int p = 0;
            while (p + 13 <= data.length) {
                int count = data[p] & 0xFF;
                p += 13;
                for (int i = 0; i < count && p + 9 <= data.length; i++, p += 9) {
                    int conf = data[p] & 0xFF;
                    long crc = TextUtil.u32le(data, p + 1) & 0xFFFFFFFFL;
                    if (i < rep.tracks.size()) {
                        TrackCheck t = rep.tracks.get(i);
                        if (crc == t.v1) t.confidenceV1 = Math.max(t.confidenceV1, 0) + conf;
                        else if (crc == t.v2) t.confidenceV2 = Math.max(t.confidenceV2, 0) + conf;
                        else {
                            if (t.confidenceV1 < 0) t.confidenceV1 = 0;
                            if (t.confidenceV2 < 0) t.confidenceV2 = 0;
                        }
                    }
                }
            }
            int ok = 0;
            for (TrackCheck t : rep.tracks) if (t.matched()) ok++;
            rep.message = ok + " of " + rep.tracks.size() + " tracks accurately ripped";
        } catch (IOException e) {
            rep.message = "Couldn't reach AccurateRip: " + e.getMessage();
        }
    }
}
