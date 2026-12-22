package com.section9agent.vdr.engine.game;

import com.section9agent.vdr.engine.Disc;
import com.section9agent.vdr.engine.Msf;
import com.section9agent.vdr.engine.Ripper;
import com.section9agent.vdr.engine.Track;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Looks through a game disc for music: CD audio tracks plus streamed audio files in the data track
 * (ADX, AFS, XA, VAG, ADS, ...). Files are kept exactly as stored so vgmstream can play them.
 */
public final class GameScanner {
    private GameScanner() {}

    public enum GameSystem {
        PS1("PlayStation"), PS2("PlayStation 2"), SEGA_CD("Sega CD"), DREAMCAST("Dreamcast"), SATURN("Sega Saturn"), UNKNOWN("Unknown");
        public final String label;
        GameSystem(String label) { this.label = label; }
    }

    public enum Kind { CDDA, FILE, XA }
    public enum Category { MUSIC, VOICE_SFX, VIDEO, UNKNOWN }

    public static final class Item {
        public Kind kind;
        public Category category = Category.MUSIC;
        public String path;          // disc path, or "Track 02" for CD audio
        public String format;        // "ADX", "XA (CD-XA ADPCM)", "CD audio" ...
        public int lba, sectors;
        public long size;
        public int track;            // CD audio track number
        public boolean selected = true;
        /** Songs inside an XA/STR file (empty for everything else). */
        public List<XaSongs.Song> songs = new ArrayList<>();
        public String outName() {
            if (kind == Kind.CDDA) return String.format(Locale.ROOT, "CD Audio/Track %02d.wav", track);
            return path; // same folders and names as on the disc
        }
        public String describe() {
            String sz = size >= 1 << 20 ? String.format(Locale.ROOT, "%.1f MB", size / 1048576.0) : (size / 1024) + " KB";
            if (kind == Kind.CDDA) return format + " · " + Msf.clock(sectors) + " · " + sz;
            return format + (songs.size() > 1 ? " · " + songs.size() + " songs" : "") + " · " + sz;
        }
    }

    public static final class Result {
        public GameSystem system = GameSystem.UNKNOWN;
        public String title = "", serial = "", region = "", volumeId = "";
        public boolean rawSectors;
        public final List<Item> items = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
        public int sequencedCount;
        public int filesScanned;
    }

    public interface Progress { void update(String what, float fraction); boolean cancelled(); }

    // ---- what counts as streamed game audio (all playable by vgmstream)
    static final Set<String> AUDIO_EXT = new HashSet<>(Arrays.asList(
            // CRI (Sega / many PS2 and Dreamcast games)
            "adx", "ahx", "aix", "afs", "hca", "aax", "acb", "awb", "cpk",
            // Sony
            "xa", "vag", "vpk", "ads", "ss2", "int", "mib", "mih", "mic", "xa2", "vgs", "npsf", "svag", "vas", "vms", "sts",
            "pk", "bmdx", "ster", "svs", "xag", "vb", "lpcm", "ild", "rxw", "seb", "mss", "sl3", "sps", "spm", "vsf",
            "ps2stm", "smp", "vgv", "rws", "rsd", "wp2", "mtaf", "kvs", "msvp", "musc", "musx", "sfs", "mus", "bg00",
            "voi", "wvs", "ps2", "mcg", "xwav", "dxh", "ivb", "baf", "bnsf", "sgd", "sgb", "sgx", "at3", "msf", "genh",
            // Sega / Dreamcast / Saturn
            "dsp", "spsd", "str", "aud", "wav", "aiff", "aif", "aifc", "pcm", "cpk", "snd", "mul", "sat", "sdt", "ivaud",
            "rkv", "awc", "bgm", "kcey", "dcs", "idsp", "p04", "p16", "joe", "naac", "tgc", "bh2pcm", "ogg", "mp3", "wma"
    ));
    /** Generic extensions that are only audio when they sit in a sound-looking folder. */
    static final Set<String> MAYBE_EXT = new HashSet<>(Arrays.asList("snd", "pcm", "bin", "dat", "raw", "aud", "bgm", "str"));
    static final Set<String> VIDEO_EXT = new HashSet<>(Arrays.asList("str", "pss", "sfd", "m2v", "pmf", "ipu", "mps", "avi", "bik", "dat"));
    static final Set<String> SEQUENCED_EXT = new HashSet<>(Arrays.asList("seq", "sep", "vab", "vh", "sq", "hd", "bd", "mlt", "msb", "msd", "mid", "sng"));

    private static String ext(String p) {
        int s = p.lastIndexOf('/');
        int d = p.lastIndexOf('.');
        return d > s ? p.substring(d + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static boolean soundFolder(String path) {
        String u = "/" + path.toUpperCase(Locale.ROOT) + "/";
        return u.matches(".*/(BGM|MUSIC|MUS|SOUND|SOUNDS|SND|SNDS|AUDIO|STREAM|STREAMS|STRM|XA|ADX|SE|SFX|VOICE|VOICES|VO|CDDA|BGMS|SONG|SONGS|MUSICS)[^/]*/.*");
    }

    private static boolean voiceOrSfx(String path) {
        String u = "/" + path.toUpperCase(Locale.ROOT);
        return u.matches(".*/(SE|SFX|VOICE|VOICES|VO|SPEECH|EFFECT|EFFECTS|SOUNDFX|VOX|EVENT)(/|_|\\.|\\d).*")
                || u.matches(".*/(SE|VO|V)_?\\d+\\.[A-Z0-9]+$");
    }

    private static boolean musicHint(String path) {
        String u = path.toUpperCase(Locale.ROOT);
        return u.contains("BGM") || u.contains("MUSIC") || u.contains("SONG") || u.contains("STAGE") || u.contains("THEME")
                || u.contains("TRACK") || u.contains("TITLE") || u.contains("STREAM");
    }

    // ------------------------------------------------------------------------------------------ scan

    public static Result scan(Disc disc, Progress prog) throws IOException {
        Result r = new Result();
        SectorData sd = new SectorData(disc);

        // CD audio tracks
        for (Track t : disc.audioTracks()) {
            Item it = new Item();
            it.kind = Kind.CDDA;
            it.track = t.number;
            Ripper.Range rg = Ripper.range(disc, t, Ripper.GapMode.APPEND);
            it.lba = rg.start;
            it.sectors = rg.sectors();
            it.size = (long) rg.sectors() * Disc.SECTOR + 44;
            it.path = String.format(Locale.ROOT, "Track %02d", t.number);
            it.format = "CD audio";
            r.items.add(it);
        }

        Track data = null, highDensity = null;
        for (Track t : disc.tracks) {
            if (t.audio) continue;
            if (data == null) data = t;
            if (t.index1 >= 45000 && highDensity == null) highDensity = t;
        }
        if (data == null) {
            r.notes.add("No data track: only the CD audio tracks can be packed.");
            return r;
        }

        // ---- identify the system from boot sectors
        Iso9660 fs = null;
        byte[] boot0 = sd.user(data.index1);
        String sig = new String(boot0, 0, 16, StandardCharsets.ISO_8859_1);
        Track fsTrack = data;
        if (sig.startsWith("SEGADISCSYSTEM")) {
            r.system = GameSystem.SEGA_CD;
            r.title = clean(boot0, 0x150, 48);
            if (r.title.isEmpty()) r.title = clean(boot0, 0x120, 48);
            r.serial = clean(boot0, 0x180, 14);
            r.region = clean(boot0, 0x1F0, 3);
        } else if (sig.startsWith("SEGA SEGASATURN")) {
            r.system = GameSystem.SATURN;
            r.title = clean(boot0, 0x60, 112);
            r.serial = clean(boot0, 0x20, 10);
            r.region = clean(boot0, 0x40, 10);
        }
        // Dreamcast: IP.BIN at the start of the high-density area (GD-ROM) or of the last data track (CD-R)
        List<Track> dataTracks = new ArrayList<>();
        for (Track t : disc.tracks) if (!t.audio) dataTracks.add(t);
        for (Track t : (highDensity != null ? Arrays.asList(highDensity) : dataTracks)) {
            byte[] b = sd.user(t.index1);
            if (new String(b, 0, 16, StandardCharsets.ISO_8859_1).startsWith("SEGA SEGAKATANA")) {
                r.system = GameSystem.DREAMCAST;
                r.title = clean(b, 0x80, 128);
                r.serial = clean(b, 0x40, 10);
                r.region = clean(b, 0x30, 8);
                fsTrack = t;
                break;
            }
        }
        if (prog != null) prog.update("Reading the file system…", 0f);
        try {
            fs = Iso9660.open(sd, fsTrack.index1);
        } catch (IOException e) {
            r.notes.add("Couldn't read the disc's file system: " + e.getMessage());
        }
        if (fs == null && fsTrack != data) fs = Iso9660.open(sd, data.index1);
        if (fs == null) {
            r.notes.add("No ISO 9660 file system found in the data track (some Sega CD games store music outside files).");
            return r;
        }
        r.volumeId = fs.volumeId;
        Iso9660.Entry cnf = fs.find("SYSTEM.CNF");
        if (cnf != null && (r.system == GameSystem.UNKNOWN)) {
            String c = new String(fs.read(cnf, 4096), StandardCharsets.ISO_8859_1);
            String boot = null;
            for (String line : c.split("\r?\n")) {
                String l = line.trim().toUpperCase(Locale.ROOT);
                if (l.startsWith("BOOT2")) { r.system = GameSystem.PS2; boot = line; break; }
                if (l.startsWith("BOOT")) { r.system = GameSystem.PS1; boot = line; }
            }
            if (boot != null) {
                String b = boot.substring(boot.indexOf('=') + 1).trim();
                b = b.replaceAll("(?i)^cdrom0?:", "").replace("\\", "").replaceAll(";.*$", "");
                r.serial = b.replace('_', '-').replace(".", "");
            }
        }
        if (r.system == GameSystem.UNKNOWN && fs.systemId.toUpperCase(Locale.ROOT).contains("PLAYSTATION")) r.system = GameSystem.PS1;
        if (r.title.isEmpty()) r.title = fs.volumeId;
        r.rawSectors = sd.isRaw(fs.files.isEmpty() ? data.index1 : fs.files.get(0).lba);

        // ---- look at every file
        int n = fs.files.size();
        boolean warnedCooked = false;
        for (int i = 0; i < n; i++) {
            if (prog != null) {
                if (prog.cancelled()) throw new java.io.InterruptedIOException("Cancelled");
                if (i % 25 == 0) prog.update("Checking files… " + i + " / " + n, (float) i / Math.max(1, n));
            }
            Iso9660.Entry e = fs.files.get(i);
            r.filesScanned++;
            if (e.size <= 0) continue;
            String ext = ext(e.path);
            if (SEQUENCED_EXT.contains(ext)) { r.sequencedCount++; continue; }
            boolean xa = false;
            if (r.rawSectors && (r.system == GameSystem.PS1 || r.system == GameSystem.PS2 || r.system == GameSystem.UNKNOWN))
                xa = looksLikeXa(sd, e);
            String fmt = null;
            Category cat = Category.MUSIC;
            if (ext.equals("cpk") && (r.system == GameSystem.SEGA_CD || r.system == GameSystem.SATURN)) {
                fmt = "Cinepak video (audio track)"; // on Sega CD / Saturn .cpk is FMV, not a CRI archive
                cat = Category.VIDEO;
            } else if (xa) {
                fmt = ext.equals("str") || ext.equals("mov") ? "STR video (XA audio)" : "XA (CD-XA ADPCM)";
                if (fmt.startsWith("STR")) cat = Category.VIDEO;
            } else if (VIDEO_EXT.contains(ext) && !ext.equals("dat") && !(ext.equals("str") && r.system == GameSystem.DREAMCAST && soundFolder(e.path))) {
                if (ext.equals("str") && r.system == GameSystem.PS1 && !r.rawSectors) {
                    if (!warnedCooked) { r.notes.add("This is a 2048-byte image, so PS1 XA/STR audio was stripped by whoever made it. Use a bin/cue, CCD or CHD of the game for its XA music."); warnedCooked = true; }
                    continue;
                }
                fmt = ext.toUpperCase(Locale.ROOT) + " video (audio track)";
                cat = Category.VIDEO;
            } else if (AUDIO_EXT.contains(ext) && !MAYBE_EXT.contains(ext)) {
                fmt = formatName(ext);
            } else if (MAYBE_EXT.contains(ext) && soundFolder(e.path)) {
                fmt = formatName(ext);
                cat = Category.UNKNOWN;
            } else if (ext.isEmpty() && soundFolder(e.path) && e.size > 64 * 1024) {
                fmt = "Unknown audio";
                cat = Category.UNKNOWN;
            }
            if (fmt == null) {
                if (ext.equals("xa") && !r.rawSectors && !warnedCooked) {
                    r.notes.add("XA music needs a raw image (bin/cue, CCD or CHD); this 2048-byte image can't hold it.");
                    warnedCooked = true;
                }
                continue;
            }
            if (cat == Category.MUSIC && voiceOrSfx(e.path) && !musicHint(e.path)) cat = Category.VOICE_SFX;
            Item it = new Item();
            it.kind = xa ? Kind.XA : Kind.FILE;
            it.category = cat;
            it.path = e.path;
            it.lba = e.lba;
            it.sectors = e.sectors();
            it.size = xa ? 44 + (long) e.sectors() * Disc.SECTOR : e.size;
            it.format = fmt;
            if (xa) {
                if (prog != null) prog.update("Counting songs in " + e.path, (float) i / Math.max(1, n));
                it.songs = XaSongs.read(disc, it.lba, it.sectors, prog);
            }
            it.selected = cat == Category.MUSIC;
            r.items.add(it);
        }
        if (r.sequencedCount > 0)
            r.notes.add(r.sequencedCount + " sequenced music file(s) (SEQ/VAB, HD/BD/SQ, MLT…) were found. Those play through the console's sound chip and need a PSF/PSF2/DSF rip, so they aren't in the pack.");
        if (prog != null) prog.update("Done", 1f);
        return r;
    }

    /** PS1-style XA: Mode 2 Form 2 sectors with the audio flag in the subheader. */
    static boolean looksLikeXa(SectorData sd, Iso9660.Entry e) throws IOException {
        int n = e.sectors();
        if (n < 8) return false;
        int probes = Math.min(16, n), audio = 0;
        for (int k = 0; k < probes; k++) {
            int lba = e.lba + (int) ((long) n * k / probes);
            byte[] r = sd.raw(lba);
            int sm = SectorData.submode(r);
            if (sm >= 0 && (sm & 0x04) != 0 && (sm & 0x20) != 0) audio++;
        }
        return audio * 4 >= probes; // a quarter or more of sampled sectors carry XA audio
    }

    static String formatName(String ext) {
        switch (ext) {
            case "adx": return "ADX (CRI)";
            case "ahx": return "AHX (CRI)";
            case "afs": return "AFS archive (CRI, ADX inside)";
            case "aix": return "AIX (CRI)";
            case "hca": return "HCA (CRI)";
            case "acb": case "awb": return ext.toUpperCase(Locale.ROOT) + " (CRI ADX2)";
            case "cpk": return "CPK archive (CRI)";
            case "vag": return "VAG (Sony ADPCM)";
            case "vpk": case "ads": case "ss2": return ext.toUpperCase(Locale.ROOT) + " (PS2 ADPCM)";
            case "xa": return "XA";
            case "dsp": return "DSP (Nintendo ADPCM)";
            case "spsd": return "SPSD (Dreamcast AICA)";
            case "wav": return "WAV";
            case "aif": case "aiff": case "aifc": return "AIFF";
            case "pcm": return "PCM";
            default: return ext.toUpperCase(Locale.ROOT);
        }
    }

    private static String clean(byte[] b, int off, int len) {
        if (off + len > b.length) return "";
        return new String(b, off, len, StandardCharsets.ISO_8859_1).replaceAll("[\\x00-\\x1F]", " ").replaceAll("\\s+", " ").trim();
    }
}
