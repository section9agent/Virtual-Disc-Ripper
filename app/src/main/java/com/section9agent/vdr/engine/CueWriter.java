package com.section9agent.vdr.engine;

import java.util.List;
import java.util.Locale;

/** Writes a cue sheet that matches the files we ripped. */
public final class CueWriter {
    private CueWriter() {}

    private static String q(String s) { return "\"" + (s == null ? "" : s.replace("\"", "'")) + "\""; }

    private static void header(StringBuilder sb, Disc d, Tags album, DiscIds ids) {
        if (album.genre != null) sb.append("REM GENRE ").append(q(album.genre)).append('\n');
        if (album.date != null) sb.append("REM DATE ").append(album.date).append('\n');
        sb.append("REM DISCID ").append(ids.cddbHex().toUpperCase(Locale.ROOT)).append('\n');
        sb.append("REM COMMENT \"Virtual Disc Ripper\"\n");
        String cat = album.barcode != null ? album.barcode : d.catalog;
        if (cat != null && cat.matches("\\d{13}")) sb.append("CATALOG ").append(cat).append('\n');
        sb.append("PERFORMER ").append(q(album.albumArtist != null ? album.albumArtist : album.artist)).append('\n');
        sb.append("TITLE ").append(q(album.album)).append('\n');
    }

    private static void trackHead(StringBuilder sb, Track t, Tags tt) {
        sb.append(String.format(Locale.ROOT, "  TRACK %02d AUDIO\n", t.number));
        sb.append("    TITLE ").append(q(tt.title)).append('\n');
        sb.append("    PERFORMER ").append(q(tt.artist)).append('\n');
        if (tt.composer != null) sb.append("    SONGWRITER ").append(q(tt.composer)).append('\n');
        String flags = (t.preEmphasis ? " PRE" : "") + (t.copyPermitted ? " DCP" : "") + (t.fourChannel ? " 4CH" : "");
        if (!flags.isEmpty()) sb.append("    FLAGS").append(flags).append('\n');
        if (t.isrc != null && t.isrc.length() == 12) sb.append("    ISRC ").append(t.isrc).append('\n');
    }

    /** Cue for one file holding the whole disc (fileStart = first LBA in the file). */
    public static String singleFile(Disc d, String fileName, int fileStart, List<Track> tracks, List<Tags> trackTags, Tags album) {
        StringBuilder sb = new StringBuilder();
        header(sb, d, album, DiscIds.of(d));
        sb.append("FILE ").append(q(fileName)).append(" WAVE\n");
        for (int i = 0; i < tracks.size(); i++) {
            Track t = tracks.get(i);
            trackHead(sb, t, trackTags.get(i));
            if (t.index0 >= 0 && t.index0 >= fileStart) sb.append("    INDEX 00 ").append(Msf.format(t.index0 - fileStart)).append('\n');
            sb.append("    INDEX 01 ").append(Msf.format(t.index1 - fileStart)).append('\n');
        }
        return sb.toString();
    }

    /** Cue for one file per track, built from the ranges actually ripped (gaps placed as ripped). */
    public static String perTrack(Disc d, List<Track> tracks, List<Ripper.Range> ranges, List<String> fileNames, List<Tags> trackTags, Tags album) {
        StringBuilder sb = new StringBuilder();
        header(sb, d, album, DiscIds.of(d));
        String currentFile = null;
        int currentStart = 0;
        for (int i = 0; i < tracks.size(); i++) {
            Track t = tracks.get(i);
            Ripper.Range r = ranges.get(i);
            // where is this track's pregap? either in the previous file (APPEND) or this one (PREPEND)
            if (t.index0 >= 0 && currentFile != null && t.index0 >= currentStart && t.index0 < r.start && i > 0
                    && ranges.get(i - 1).end > t.index0) {
                trackHead(sb, t, trackTags.get(i));
                sb.append("    INDEX 00 ").append(Msf.format(t.index0 - currentStart)).append('\n');
                sb.append("FILE ").append(q(fileNames.get(i))).append(" WAVE\n");
                currentFile = fileNames.get(i);
                currentStart = r.start;
                sb.append("    INDEX 01 ").append(Msf.format(t.index1 - currentStart)).append('\n');
                continue;
            }
            sb.append("FILE ").append(q(fileNames.get(i))).append(" WAVE\n");
            currentFile = fileNames.get(i);
            currentStart = r.start;
            trackHead(sb, t, trackTags.get(i));
            if (t.index0 >= 0 && t.index0 >= r.start && t.index0 < t.index1)
                sb.append("    INDEX 00 ").append(Msf.format(t.index0 - currentStart)).append('\n');
            sb.append("    INDEX 01 ").append(Msf.format(Math.max(0, t.index1 - currentStart))).append('\n');
        }
        return sb.toString();
    }
}
