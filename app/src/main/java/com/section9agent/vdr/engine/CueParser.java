package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** CUE sheets: single/multi-file BIN, WAV, FLAC..., EAC/redump style, multi-session, CD-Text file. */
public final class CueParser {
    private CueParser() {}

    static int sectorSize(String mode) {
        switch (mode.toUpperCase(Locale.ROOT)) {
            case "MODE1/2048": case "MODE2/2048": case "MODE2/FORM1": return 2048;
            case "MODE2/2324": return 2324;
            case "MODE2/2336": case "CDI/2336": return 2336;
            case "CDG": return 2448;
            default: return 2352; // AUDIO, MODE1/2352, MODE2/2352, CDI/2352
        }
    }

    private static final class CTrack {
        int num;
        String mode;
        int size;
        final TreeMap<Integer, Integer> idx = new TreeMap<>();
        int pregap, postgap;
        int session = 1;
        String title, performer, songwriter, isrc, flags;
    }

    private static final class CFile {
        String name, type;
        final List<CTrack> tracks = new ArrayList<>();
    }

    public static Disc parse(String text, String cueName, FileResolver res) throws IOException {
        Disc disc = new Disc();
        disc.format = "CUE";
        disc.imageName = cueName;
        List<CFile> files = new ArrayList<>();
        CFile cf = null;
        CTrack ct = null;
        int session = 1;
        int sessionGapLeadOut = -1, sessionGapLeadIn = -1;
        String cdTextFile = null;

        for (String raw : text.split("\r\n|\r|\n")) {
            List<String> tok = TextUtil.tokens(raw);
            if (tok.isEmpty()) continue;
            String cmd = tok.get(0).toUpperCase(Locale.ROOT);
            switch (cmd) {
                case "FILE":
                    if (tok.size() < 2) break;
                    cf = new CFile();
                    cf.name = tok.get(1);
                    cf.type = tok.size() > 2 ? tok.get(tok.size() - 1) : "BINARY";
                    files.add(cf);
                    ct = null;
                    break;
                case "TRACK":
                    if (cf == null) throw new IOException("TRACK before FILE in cue sheet");
                    ct = new CTrack();
                    ct.num = Integer.parseInt(tok.get(1));
                    ct.mode = tok.size() > 2 ? tok.get(2).toUpperCase(Locale.ROOT) : "AUDIO";
                    ct.size = sectorSize(ct.mode);
                    ct.session = session;
                    cf.tracks.add(ct);
                    break;
                case "INDEX":
                    if (ct != null && tok.size() >= 3) ct.idx.put(Integer.parseInt(tok.get(1)), Msf.parse(tok.get(2)));
                    break;
                case "PREGAP":
                    if (ct != null && tok.size() >= 2) ct.pregap = Msf.parse(tok.get(1));
                    break;
                case "POSTGAP":
                    if (ct != null && tok.size() >= 2) ct.postgap = Msf.parse(tok.get(1));
                    break;
                case "TITLE":
                    if (ct != null) ct.title = TextUtil.rest(tok, 1); else disc.title = TextUtil.rest(tok, 1);
                    break;
                case "PERFORMER":
                    if (ct != null) ct.performer = TextUtil.rest(tok, 1); else disc.performer = TextUtil.rest(tok, 1);
                    break;
                case "SONGWRITER":
                    if (ct != null) ct.songwriter = TextUtil.rest(tok, 1); else disc.songwriter = TextUtil.rest(tok, 1);
                    break;
                case "ISRC":
                    if (ct != null && tok.size() > 1) ct.isrc = tok.get(1);
                    break;
                case "CATALOG":
                    if (tok.size() > 1) disc.catalog = tok.get(1);
                    break;
                case "FLAGS":
                    if (ct != null) ct.flags = TextUtil.rest(tok, 1).toUpperCase(Locale.ROOT);
                    break;
                case "CDTEXTFILE":
                    if (tok.size() > 1) cdTextFile = tok.get(1);
                    break;
                case "REM":
                    if (tok.size() < 2) break;
                    String what = tok.get(1).toUpperCase(Locale.ROOT);
                    String val = TextUtil.rest(tok, 2);
                    switch (what) {
                        case "SESSION":
                            try { session = Integer.parseInt(tok.get(2)); } catch (Exception ignored) { }
                            break;
                        case "LEAD-OUT": try { sessionGapLeadOut = Msf.parse(tok.get(2)); } catch (Exception ignored) { } break;
                        case "LEAD-IN": try { sessionGapLeadIn = Msf.parse(tok.get(2)); } catch (Exception ignored) { } break;
                        case "GENRE": if (ct == null) disc.genre = val; break;
                        case "DATE": if (ct == null) disc.date = val; break;
                        case "DISCID": if (ct == null) disc.cueDiscId = val; break;
                        case "COMMENT": if (ct == null) disc.comment = val; break;
                        case "COMPOSER": if (ct == null) disc.songwriter = disc.songwriter == null ? val : disc.songwriter; break;
                        default: break;
                    }
                    break;
                default:
                    break;
            }
        }
        if (files.isEmpty()) throw new IOException("Cue sheet has no FILE entries");

        int cursor = 0;          // next free LBA
        int lastSession = 1;
        for (CFile f : files) {
            if (f.tracks.isEmpty()) continue;
            DataFile df = DataFile.open(disc, res, f.name, f.type, cueName);
            boolean swap = "MOTOROLA".equalsIgnoreCase(f.type) && !df.pcm;
            // frame position (in sectors) of each track's first index inside the file
            int n = f.tracks.size();
            int[] segStart = new int[n];
            for (int i = 0; i < n; i++) {
                CTrack t = f.tracks.get(i);
                if (t.idx.isEmpty()) throw new IOException("Track " + t.num + " has no INDEX");
                segStart[i] = t.idx.firstEntry().getValue();
            }
            long byteCursor = df.dataOffset;
            long fileEnd = df.dataOffset + df.dataLength;
            int fileOrigin = cursor - segStart[0]; // LBA of frame 0 of this file, before shifts
            int shift = 0;
            for (int i = 0; i < n; i++) {
                CTrack t = f.tracks.get(i);
                if (t.session != lastSession) {
                    int gap = Disc.SESSION_GAP;
                    if (sessionGapLeadOut > 0 && sessionGapLeadIn > 0) gap = sessionGapLeadOut + sessionGapLeadIn + 150;
                    shift += gap;
                    lastSession = t.session;
                }
                int sectors;
                if (i + 1 < n) sectors = segStart[i + 1] - segStart[i];
                else {
                    long remain = Math.max(0, fileEnd - byteCursor);
                    sectors = (int) ((remain + t.size - 1) / t.size);
                }
                if (sectors < 0) throw new IOException("Track " + t.num + " indexes go backwards");
                int segLba = fileOrigin + segStart[i] + shift;
                Track tr = new Track();
                tr.number = t.num;
                tr.session = t.session;
                tr.mode = t.mode;
                tr.audio = t.mode.equals("AUDIO") || t.mode.equals("CDG");
                tr.title = TextUtil.blankToNull(t.title);
                tr.performer = TextUtil.blankToNull(t.performer);
                tr.songwriter = TextUtil.blankToNull(t.songwriter);
                tr.isrc = t.isrc;
                if (t.flags != null) {
                    tr.preEmphasis = t.flags.contains("PRE");
                    tr.copyPermitted = t.flags.contains("DCP");
                    tr.fourChannel = t.flags.contains("4CH");
                }
                boolean standardFirstPregap = t.num == 1 && t.pregap == 150 && !t.idx.containsKey(0);
                if (t.pregap > 0 && !standardFirstPregap) {
                    disc.extents.add(new Extent.Zero(segLba, t.pregap));
                    tr.index0 = segLba;
                    shift += t.pregap;
                    segLba += t.pregap;
                }
                Integer i0 = t.idx.get(0);
                Integer i1 = t.idx.get(1);
                if (i0 != null) tr.index0 = fileOrigin + i0 + shift;
                tr.index1 = fileOrigin + (i1 != null ? i1 : segStart[i]) + shift;
                if (sectors > 0) {
                    int stride = t.size;
                    disc.extents.add(new Extent.FileData(segLba, sectors, df.src, byteCursor, stride, 0, Math.min(stride, Disc.SECTOR), swap));
                }
                byteCursor += (long) sectors * t.size;
                tr.end = 0;
                if (t.postgap > 0) {
                    disc.extents.add(new Extent.Zero(segLba + sectors, t.postgap));
                    shift += t.postgap;
                }
                disc.tracks.add(tr);
                cursor = segLba + sectors + t.postgap;
            }
            if (byteCursor < fileEnd - Disc.SECTOR && !df.pcm)
                disc.warnings.add(df.name + " has " + (fileEnd - byteCursor) + " bytes past the last track");
        }
        if (disc.date == null && disc.comment == null) { /* nothing */ }
        disc.finish();
        if (cdTextFile != null) {
            try (ByteSource s = res.open(cdTextFile)) {
                byte[] b = s.readAll(1 << 20);
                int off = (b.length % 18 == 4) ? 4 : 0;
                byte[] packs = java.util.Arrays.copyOfRange(b, off, b.length);
                CdText.apply(disc, packs, 18);
            } catch (IOException e) {
                disc.warnings.add("CD-Text file " + cdTextFile + " could not be read");
            }
        }
        return disc;
    }
}
