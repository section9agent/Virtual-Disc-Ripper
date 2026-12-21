package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** cdrdao .toc files (TRACK / FILE / AUDIOFILE / DATAFILE / SILENCE / ZERO / START / PREGAP / CD_TEXT). */
public final class TocParser {
    private TocParser() {}

    /** cdrdao lengths: "mm:ss:ff" or a plain number of samples. */
    private static int len(String s) {
        if (s.contains(":")) return Msf.parse(s);
        long samples = Long.parseLong(s.trim());
        return (int) ((samples + Disc.SAMPLES_PER_SECTOR - 1) / Disc.SAMPLES_PER_SECTOR);
    }

    private static boolean isLen(String s) {
        return s.matches("\\d+(:\\d+:\\d+)?");
    }

    public static Disc parse(String text, String tocName, FileResolver res) throws IOException {
        Disc disc = new Disc();
        disc.format = "cdrdao TOC";
        disc.imageName = tocName;
        // Join everything into tokens; braces matter for CD_TEXT blocks.
        StringBuilder clean = new StringBuilder();
        for (String line : text.split("\r\n|\r|\n")) {
            int c = commentPos(line);
            clean.append(c >= 0 ? line.substring(0, c) : line).append('\n');
        }
        List<String> tok = TextUtil.tokens(clean.toString().replace("{", " { ").replace("}", " } "));

        int cursor = 0;
        Track cur = null;
        int trackStartLba = 0;
        int startMark = -1;       // START offset within track (sectors)
        int trackSectors = 0;
        java.util.Map<String, DataFile> files = new java.util.HashMap<>();
        boolean anyRawAudio = false;
        List<Extent.FileData> rawAudio = new ArrayList<>();
        int depth = 0;
        String cdTextField = null;
        for (int i = 0; i < tok.size(); i++) {
            String t = tok.get(i);
            String T = t.toUpperCase(Locale.ROOT);
            if (T.equals("{")) { depth++; continue; }
            if (T.equals("}")) { depth--; continue; }
            if (depth > 0) {
                // inside CD_TEXT { LANGUAGE n { TITLE "x" PERFORMER "y" } }
                switch (T) {
                    case "TITLE": case "PERFORMER": case "SONGWRITER": case "COMPOSER": case "UPC_EAN": case "ISRC": case "GENRE":
                        if (i + 1 < tok.size()) {
                            String v = tok.get(++i);
                            applyText(disc, cur, T, v);
                        }
                        break;
                    default:
                        break;
                }
                continue;
            }
            switch (T) {
                case "CATALOG":
                    if (i + 1 < tok.size()) disc.catalog = tok.get(++i);
                    break;
                case "TRACK": {
                    if (cur != null) finishTrack(disc, cur, trackStartLba, startMark, trackSectors);
                    cur = new Track();
                    cur.number = disc.tracks.size() + 1;
                    String mode = i + 1 < tok.size() ? tok.get(++i).toUpperCase(Locale.ROOT) : "AUDIO";
                    cur.mode = mode;
                    cur.audio = mode.equals("AUDIO");
                    trackStartLba = cursor;
                    startMark = -1;
                    trackSectors = 0;
                    disc.tracks.add(cur);
                    break;
                }
                case "ISRC":
                    if (cur != null && i + 1 < tok.size()) cur.isrc = tok.get(++i);
                    break;
                case "PRE_EMPHASIS":
                    if (cur != null) cur.preEmphasis = true;
                    break;
                case "COPY":
                    if (cur != null) cur.copyPermitted = true;
                    break;
                case "FOUR_CHANNEL_AUDIO":
                    if (cur != null) cur.fourChannel = true;
                    break;
                case "SILENCE":
                case "ZERO": {
                    // ZERO may carry a mode first: ZERO AUDIO 00:02:00
                    int j = i + 1;
                    while (j < tok.size() && !isLen(tok.get(j))) j++;
                    if (j < tok.size()) {
                        int n = len(tok.get(j));
                        disc.extents.add(new Extent.Zero(cursor, n));
                        cursor += n;
                        trackSectors += n;
                        i = j;
                    }
                    break;
                }
                case "FILE":
                case "AUDIOFILE":
                case "DATAFILE": {
                    if (cur == null || i + 1 >= tok.size()) break;
                    String fname = tok.get(++i);
                    long byteOff = 0;
                    if (i + 1 < tok.size() && tok.get(i + 1).startsWith("#")) byteOff = Long.parseLong(tok.get(++i).substring(1));
                    boolean swap = false;
                    if (i + 1 < tok.size() && tok.get(i + 1).equalsIgnoreCase("SWAP")) { swap = true; i++; }
                    DataFile df = files.get(fname);
                    if (df == null) {
                        df = DataFile.open(disc, res, fname, T.equals("DATAFILE") ? "BINARY" : "AUDIO", tocName);
                        files.put(fname, df);
                    }
                    int ss = cur.audio ? 2352 : (cur.mode.startsWith("MODE1") && !cur.mode.contains("RAW") ? 2048 : (cur.mode.contains("RAW") ? 2352 : 2336));
                    long startByte = df.dataOffset + byteOff;
                    int n;
                    if (T.equals("DATAFILE")) {
                        if (i + 1 < tok.size() && isLen(tok.get(i + 1))) n = len(tok.get(++i));
                        else n = (int) ((df.dataLength - byteOff) / ss);
                    } else {
                        int start = 0;
                        if (i + 1 < tok.size() && isLen(tok.get(i + 1))) start = len(tok.get(++i));
                        startByte += (long) start * ss;
                        if (i + 1 < tok.size() && isLen(tok.get(i + 1))) n = len(tok.get(++i));
                        else n = (int) ((df.dataLength - byteOff - (long) start * ss + ss - 1) / ss);
                    }
                    boolean bigEndianRaw = cur.audio && !df.pcm; // cdrdao raw audio is big-endian by default
                    Extent.FileData fd = new Extent.FileData(cursor, n, df.src, startByte, ss, 0, Math.min(ss, Disc.SECTOR), bigEndianRaw ^ swap);
                    disc.extents.add(fd);
                    if (cur.audio && !df.pcm) { anyRawAudio = true; rawAudio.add(fd); }
                    cursor += n;
                    trackSectors += n;
                    break;
                }
                case "START":
                    if (cur != null) {
                        if (i + 1 < tok.size() && isLen(tok.get(i + 1))) startMark = len(tok.get(++i));
                        else startMark = trackSectors;
                    }
                    break;
                case "PREGAP":
                    if (cur != null && i + 1 < tok.size()) {
                        int n = len(tok.get(++i));
                        disc.extents.add(new Extent.Zero(cursor, n));
                        cursor += n;
                        trackSectors += n;
                        startMark = n;
                    }
                    break;
                default:
                    break;
            }
        }
        if (cur != null) finishTrack(disc, cur, trackStartLba, startMark, trackSectors);
        if (disc.tracks.isEmpty()) throw new IOException("TOC file has no tracks");
        disc.finish();
        if (anyRawAudio) {
            // Not every tool writes big-endian raw audio. Pick the byte order that sounds like music.
            boolean wrong = ByteOrderGuess.looksSwapped(disc);
            if (wrong) for (Extent.FileData fd : rawAudio) fd.swap = !fd.swap;
        }
        return disc;
    }

    private static void finishTrack(Disc d, Track t, int startLba, int startMark, int sectors) {
        if (startMark > 0 && !(t.number == 1 && startMark == 150)) {
            t.index0 = startLba;
            t.index1 = startLba + startMark;
        } else t.index1 = startLba + Math.max(startMark, 0);
        if (t.number == 1 && startMark == 150) t.index1 = startLba; // standard lead pregap
        t.end = startLba + sectors;
    }

    private static void applyText(Disc d, Track t, String field, String v) {
        v = TextUtil.blankToNull(v);
        if (v == null) return;
        if (t == null) {
            switch (field) {
                case "TITLE": d.title = v; break;
                case "PERFORMER": d.performer = v; break;
                case "SONGWRITER": d.songwriter = v; break;
                case "UPC_EAN": d.catalog = v; break;
                case "GENRE": d.genre = v; break;
                default: break;
            }
        } else {
            switch (field) {
                case "TITLE": t.title = v; break;
                case "PERFORMER": t.performer = v; break;
                case "SONGWRITER": t.songwriter = v; break;
                case "COMPOSER": t.composer = v; break;
                case "ISRC": t.isrc = v; break;
                default: break;
            }
        }
    }

    private static int commentPos(String line) {
        boolean q = false;
        for (int i = 0; i + 1 < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') q = !q;
            if (!q && c == '/' && line.charAt(i + 1) == '/') return i;
        }
        return -1;
    }
}
