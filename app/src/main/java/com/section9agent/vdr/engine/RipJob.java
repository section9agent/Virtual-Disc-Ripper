package com.section9agent.vdr.engine;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** A complete rip: tracks (or one image file) + cue sheet + log + cover, written through an OutputFolder. */
public final class RipJob {

    /** Where results go (a SAF tree on Android, a directory on desktop). */
    public interface OutputFolder {
        /** Creates (overwriting) a file at a relative path like "Artist/Album/01 - Song.flac". */
        OutputFile create(String relativePath, String mime) throws IOException;
        void writeBytes(String relativePath, String mime, byte[] data) throws IOException;
        String describe();
        /** Removes a file made with create(), if possible. */
        default void delete(String relativePath) { }
    }

    public static final class Options {
        public List<AudioEncoder.Format> formats = new ArrayList<>();
        public AudioEncoder.Settings encoder = new AudioEncoder.Settings();
        public Ripper.GapMode gapMode = Ripper.GapMode.APPEND;
        public boolean ripHtoa = true;
        public boolean singleFile = false;
        public boolean writeCue = true;
        public boolean writeLog = true;
        public boolean saveCover = true;
        public boolean embedCover = true;
        public String template = FileNaming.DEFAULT_TEMPLATE;
        public String imageTemplate = FileNaming.DEFAULT_IMAGE_TEMPLATE;
        public String appVersion = "1.0";
    }

    public static final class TrackOutcome {
        public int track;
        public String file;
        public Ripper.Result result;
        public String error;
    }

    public final Disc disc;
    public final List<Track> tracks;
    public final List<Tags> tags;
    public final Tags album;
    public final Options opt;
    public final List<TrackOutcome> outcomes = new ArrayList<>();
    public final StringBuilder log = new StringBuilder();
    public AccurateRip.Report accurateRip; // optional, filled by the caller beforehand

    public RipJob(Disc disc, List<Track> tracks, List<Tags> tags, Tags album, Options opt) {
        this.disc = disc;
        this.tracks = tracks;
        this.tags = tags;
        this.album = album;
        this.opt = opt;
        String image = FileNaming.imageBase(disc.imageName);
        album.imageName = image;
        for (Tags t : tags) t.imageName = image;
    }

    private static String mime(AudioEncoder.Format f) {
        switch (f) {
            case FLAC: return "audio/flac";
            case MP3: return "audio/mpeg";
            default: return "audio/x-wav";
        }
    }

    /** Total sectors this job will read (for the progress bar). */
    public long totalSectors() {
        long n = 0;
        int nf = Math.max(1, opt.formats.size());
        if (opt.singleFile) return (long) Ripper.wholeDisc(disc, opt.ripHtoa).sectors() * nf;
        for (Track t : tracks) n += Ripper.range(disc, t, opt.gapMode).sectors();
        Ripper.Range h = opt.ripHtoa ? Ripper.htoa(disc) : null;
        if (h != null && tracks.size() > 0 && tracks.get(0).number == firstAudioNumber()) n += h.sectors();
        return n * nf;
    }

    private int firstAudioNumber() {
        for (Track t : disc.tracks) if (t.audio) return t.number;
        return 1;
    }

    public void run(OutputFolder out, Ripper.Listener l) throws IOException {
        long total = totalSectors();
        long[] done = {0};
        DiscIds ids = DiscIds.of(disc);
        logHeader(ids);
        String albumDir = parent(FileNaming.apply(opt.template, firstTags()));

        Tags embedAlbum = album.copy();
        if (!opt.embedCover) embedAlbum.cover = null;

        for (AudioEncoder.Format fmt : opt.formats) {
            String fmtDir = opt.formats.size() > 1 ? fmt.label + "/" : "";
            if (opt.singleFile) {
                ripSingle(out, fmt, fmtDir, l, done, total);
                continue;
            }
            List<String> names = new ArrayList<>();
            List<Ripper.Range> ranges = new ArrayList<>();
            // Hidden track one audio
            Ripper.Range h = opt.ripHtoa ? Ripper.htoa(disc) : null;
            if (h != null && !tracks.isEmpty() && tracks.get(0).number == firstAudioNumber() && !Ripper.isSilent(disc, h)) {
                Tags ht = firstTags().copy();
                ht.trackNumber = 0;
                ht.title = "Hidden Track One Audio";
                if (!opt.embedCover) ht.cover = null;
                String name = fmtDir + FileNaming.apply(opt.template, ht) + "." + fmt.ext;
                TrackOutcome o = ripOne(out, fmt, name, h, ht, l, done, total);
                o.track = 0;
                outcomes.add(o);
            } else if (h != null) done[0] += h.sectors();
            for (int i = 0; i < tracks.size(); i++) {
                Track t = tracks.get(i);
                Tags tt = tags.get(i).copy();
                if (!opt.embedCover) tt.cover = null;
                Ripper.Range r = Ripper.range(disc, t, opt.gapMode);
                String name = fmtDir + FileNaming.apply(opt.template, tt) + "." + fmt.ext;
                TrackOutcome o = ripOne(out, fmt, name, r, tt, l, done, total);
                o.track = t.number;
                outcomes.add(o);
                names.add(name.substring(name.lastIndexOf('/') + 1));
                ranges.add(r);
            }
            if (opt.writeCue && !tracks.isEmpty()) {
                String cue = CueWriter.perTrack(disc, tracks, ranges, names, tags, album);
                String cueName = fmtDir + (albumDir.isEmpty() ? "" : albumDir + "/") + baseName(album) + ".cue";
                out.writeBytes(cueName, "application/x-cue", cue.getBytes(StandardCharsets.UTF_8));
            }
        }
        if (opt.saveCover && album.cover != null) {
            String ext = album.coverMime != null && album.coverMime.contains("png") ? "png" : "jpg";
            for (AudioEncoder.Format fmt : opt.formats) {
                String fmtDir = opt.formats.size() > 1 ? fmt.label + "/" : "";
                String dir = opt.singleFile ? parent(FileNaming.apply(opt.imageTemplate, album)) : albumDir;
                out.writeBytes(fmtDir + (dir.isEmpty() ? "" : dir + "/") + "cover." + ext, "image/" + (ext.equals("png") ? "png" : "jpeg"), album.cover);
            }
        }
        logFooter();
        if (opt.writeLog) {
            for (AudioEncoder.Format fmt : opt.formats) {
                String fmtDir = opt.formats.size() > 1 ? fmt.label + "/" : "";
                String dir = opt.singleFile ? parent(FileNaming.apply(opt.imageTemplate, album)) : albumDir;
                out.writeBytes(fmtDir + (dir.isEmpty() ? "" : dir + "/") + baseName(album) + ".log", "text/plain",
                        log.toString().replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private Tags firstTags() {
        if (!tags.isEmpty()) return tags.get(0);
        Tags t = album.copy();
        t.trackNumber = 1;
        return t;
    }

    private static String baseName(Tags album) {
        if (album.album == null) return FileNaming.cleanPart(album.imageName);
        String a = album.albumArtist != null ? album.albumArtist : (album.artist != null ? album.artist : "Unknown Artist");
        return FileNaming.cleanPart(a + " - " + album.album);
    }

    private static String parent(String path) {
        int i = path.lastIndexOf('/');
        return i > 0 ? path.substring(0, i) : "";
    }

    private TrackOutcome ripOne(OutputFolder out, AudioEncoder.Format fmt, String name, Ripper.Range r, Tags tt,
                                Ripper.Listener l, long[] done, long total) throws IOException {
        TrackOutcome o = new TrackOutcome();
        o.file = name;
        AudioEncoder enc = AudioEncoder.create(fmt, opt.encoder);
        try (OutputFile f = out.create(name, mime(fmt))) {
            enc.open(f, r.samples(), tt);
            try {
                o.result = Ripper.rip(disc, r, enc, l, done, total);
            } finally {
                enc.close();
            }
        } catch (java.io.InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            o.error = e.getMessage();
        }
        logTrack(o, r, tt, enc);
        return o;
    }

    private void ripSingle(OutputFolder out, AudioEncoder.Format fmt, String fmtDir, Ripper.Listener l, long[] done, long total) throws IOException {
        Ripper.Range r = Ripper.wholeDisc(disc, opt.ripHtoa);
        Tags at = album.copy();
        if (!opt.embedCover) at.cover = null;
        at.title = null;
        at.trackNumber = 0;
        String name = fmtDir + FileNaming.apply(opt.imageTemplate, at) + "." + fmt.ext;
        TrackOutcome o = ripOne(out, fmt, name, r, at, l, done, total);
        o.track = -1;
        outcomes.add(o);
        if (opt.writeCue) {
            List<Track> audio = new ArrayList<>(tracks);
            String cue = CueWriter.singleFile(disc, name.substring(name.lastIndexOf('/') + 1), r.start, audio, tags, album);
            out.writeBytes(name.substring(0, name.length() - fmt.ext.length()) + "cue", "application/x-cue", cue.getBytes(StandardCharsets.UTF_8));
        }
    }

    // ------------------------------------------------------------------ log

    private void logHeader(DiscIds ids) {
        String now = new SimpleDateFormat("d MMMM yyyy, HH:mm", Locale.ENGLISH).format(new Date());
        log.append("Virtual Disc Ripper ").append(opt.appVersion).append(" — extraction log\n");
        log.append("Coded by Claude & Emmanuel Hoachlander\n\n");
        log.append("Extraction date: ").append(now).append("\n\n");
        log.append(nz(album.albumArtist, "Unknown Artist")).append(" / ").append(nz(album.album, "Unknown Album")).append("\n\n");
        log.append("Source image     : ").append(disc.imageName).append(" (").append(disc.format).append(")\n");
        log.append("Read mode        : Virtual (bit-exact image read, no drive offset)\n");
        log.append("Gap handling     : ").append(gapText()).append('\n');
        log.append("Hidden track 1   : ").append(opt.ripHtoa ? "ripped if present" : "skipped").append('\n');
        log.append("MusicBrainz ID   : ").append(ids.musicBrainz).append('\n');
        log.append("CDDB ID          : ").append(ids.cddbHex()).append('\n');
        log.append("AccurateRip ID   : ").append(String.format("%03d-%08x-%08x-%s", ids.arTrackCount, ids.arId1, ids.arId2, ids.cddbHex())).append("\n\n");
        log.append("TOC of the image\n\n");
        log.append("     Track |   Start  |  Length  | Start sector | End sector\n");
        log.append("    ---------------------------------------------------------\n");
        for (Track t : disc.tracks) {
            log.append(String.format(Locale.ROOT, "       %2d  | %s | %s |    %6d    |   %6d   %s\n", t.number,
                    Msf.format(t.index1), Msf.format(t.end - t.index1), t.index1, t.end - 1, t.audio ? "" : "(data)"));
        }
        log.append('\n');
        if (!disc.warnings.isEmpty()) {
            for (String w : disc.warnings) log.append("Note: ").append(w).append('\n');
            log.append('\n');
        }
    }

    private String gapText() {
        switch (opt.gapMode) {
            case PREPEND: return "Prepended to next track";
            case LEAVE_OUT: return "Left out";
            default: return "Appended to previous track";
        }
    }

    private void logTrack(TrackOutcome o, Ripper.Range r, Tags tt, AudioEncoder enc) {
        if (o.track == 0 || tt.trackNumber == 0 && o.track != -1) log.append("Hidden track one audio\n\n");
        else if (tt.trackNumber > 0) log.append(String.format(Locale.ROOT, "Track %2d\n\n", tt.trackNumber));
        else log.append("Range (whole disc)\n\n");
        log.append("     Filename ").append(o.file).append("\n");
        log.append("     Encoder  ").append(enc.describe()).append("\n");
        log.append("     Range  ").append(r.start).append(" - ").append(r.end - 1).append(" (").append(Msf.format(r.sectors())).append(")\n");
        if (o.result != null) {
            log.append(String.format(Locale.ROOT, "     Peak level %.1f %%\n", o.result.peak * 100.0 / 32768.0));
            log.append(String.format(Locale.ROOT, "     Copy CRC %08X\n", o.result.crc32));
            if (accurateRip != null) {
                for (AccurateRip.TrackCheck c : accurateRip.tracks) {
                    if (c.track != tt.trackNumber || opt.gapMode != Ripper.GapMode.APPEND) continue;
                    if (c.matched())
                        log.append(String.format(Locale.ROOT, "     Accurately ripped (confidence %d)  [%08X / %08X]\n", c.bestConfidence(), c.v1, c.v2));
                    else if (accurateRip.discFound)
                        log.append(String.format(Locale.ROOT, "     Not present in AccurateRip or different pressing  [%08X / %08X]\n", c.v1, c.v2));
                }
            }
            log.append("     Copy OK\n\n");
        } else {
            log.append("     ERROR: ").append(o.error).append("\n\n");
        }
    }

    private void logFooter() {
        int ok = 0, bad = 0;
        for (TrackOutcome o : outcomes) if (o.result != null) ok++; else bad++;
        if (accurateRip != null && accurateRip.message != null) log.append("AccurateRip: ").append(accurateRip.message).append("\n\n");
        log.append(bad == 0 ? "No errors occurred\n\nEnd of status report\n" : (bad + " file(s) failed, " + ok + " OK\n\nEnd of status report\n"));
    }

    private static String nz(String s, String d) { return s == null || s.isEmpty() ? d : s; }

    /** Desktop helper: a directory as an OutputFolder. */
    public static OutputFolder dir(final File root) {
        return new OutputFolder() {
            @Override public OutputFile create(String rel, String mime) throws IOException {
                File f = new File(root, rel);
                f.getParentFile().mkdirs();
                return new OutputFile.PathFile(f);
            }
            @Override public void writeBytes(String rel, String mime, byte[] data) throws IOException {
                File f = new File(root, rel);
                f.getParentFile().mkdirs();
                java.nio.file.Files.write(f.toPath(), data);
            }
            @Override public String describe() { return root.getAbsolutePath(); }
            @Override public void delete(String rel) { new File(root, rel).delete(); }
        };
    }
}
