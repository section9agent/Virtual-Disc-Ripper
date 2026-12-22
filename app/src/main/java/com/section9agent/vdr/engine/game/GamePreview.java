package com.section9agent.vdr.engine.game;

import com.section9agent.vdr.engine.Disc;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Gets a found item ready to preview: copies it off the disc into a cache file (exactly as it goes in the zip),
 * and splits classic CRI AFS archives (which vgmstream doesn't open) into their individual tracks.
 */
public final class GamePreview {
    private GamePreview() {}

    /** One playable thing: a file path for vgmstream plus a label. */
    public static final class Playable {
        public final File file;
        public final String label;
        public final boolean cdda;
        public final int lba, sectors; // for CD audio, played straight from the disc
        public final int subsong;      // song number inside the file for vgmstream (0 = the only one)
        public final double seconds;   // 0 when not known yet
        Playable(File f, String label) { this(f, label, 0, 0); }
        Playable(File f, String label, int subsong, double seconds) {
            this.file = f; this.label = label; this.cdda = false; this.lba = 0; this.sectors = 0;
            this.subsong = subsong; this.seconds = seconds;
        }
        Playable(int lba, int sectors, String label) {
            this.file = null; this.label = label; this.cdda = true; this.lba = lba; this.sectors = sectors;
            this.subsong = 0; this.seconds = sectors / 75.0;
        }
    }

    /** Copies one item to out exactly as it is written into the zip. */
    public static void extract(Disc disc, GameScanner.Item it, OutputStream out) throws IOException {
        SectorData sd = new SectorData(disc);
        byte[] buf = new byte[Disc.SECTOR * 32];
        if (it.kind == GameScanner.Kind.XA) {
            out.write(GamePack.cdxaHeader((long) it.sectors * Disc.SECTOR));
            for (int k = 0; k < it.sectors; k += 32) {
                int n = Math.min(32, it.sectors - k);
                disc.readSectors(it.lba + k, n, buf, 0);
                out.write(buf, 0, n * Disc.SECTOR);
            }
        } else if (it.kind == GameScanner.Kind.FILE) {
            byte[] user = new byte[2048];
            long left = it.size;
            for (int k = 0; left > 0; k++) {
                sd.user(it.lba + k, user, 0);
                int n = (int) Math.min(2048, left);
                out.write(user, 0, n);
                left -= n;
            }
        } else throw new IOException("CD audio is played straight from the disc");
    }

    /** Lists what can be played for an item (several entries for an AFS archive). */
    public static List<Playable> prepare(Disc disc, GameScanner.Item it, File cacheDir) throws IOException {
        List<Playable> out = new ArrayList<>();
        if (it.kind == GameScanner.Kind.CDDA) {
            out.add(new Playable(it.lba, it.sectors, it.path));
            return out;
        }
        File dir = new File(cacheDir, "preview");
        dir.mkdirs();
        String name = it.path.substring(it.path.lastIndexOf('/') + 1);
        File f = new File(dir, Integer.toHexString(it.path.hashCode()) + "_" + name
                + (it.kind == GameScanner.Kind.XA ? ".xa" : "")); // XA often hides behind .BIN, .DA...; vgmstream goes by extension
        if (!f.exists() || f.length() != it.size) {
            try (OutputStream os = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
                extract(disc, it, os);
            }
        }
        if (it.songs.size() > 1) {
            for (XaSongs.Song s : it.songs) out.add(new Playable(f, "Song " + s.number, s.number, s.seconds()));
            return out;
        }
        List<long[]> afs = afsEntries(f);
        if (afs != null) {
            try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                for (int i = 0; i < afs.size(); i++) {
                    long off = afs.get(i)[0], len = afs.get(i)[1];
                    if (len <= 0) continue;
                    byte[] head = new byte[4];
                    raf.seek(off);
                    raf.readFully(head);
                    String ext = guessExt(head);
                    File e = new File(dir, f.getName() + "_" + (i + 1) + "." + ext);
                    if (!e.exists() || e.length() != len) {
                        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(e), 1 << 16)) {
                            byte[] b = new byte[65536];
                            raf.seek(off);
                            long left = len;
                            while (left > 0) {
                                int n = (int) Math.min(b.length, left);
                                raf.readFully(b, 0, n);
                                os.write(b, 0, n);
                                left -= n;
                            }
                        }
                    }
                    out.add(new Playable(e, "Track " + (i + 1)));
                }
            }
            return out;
        }
        // Sound banks (AWB, CPK, BNK...) also hold several songs
        int count = 1;
        try (Vgm v = Vgm.open(f.getAbsolutePath(), 0)) { count = v.subsongCount; } catch (IOException ignored) { }
        if (count > 1) for (int i = 1; i <= count; i++) out.add(new Playable(f, "Song " + i, i, 0));
        else out.add(new Playable(f, name));
        return out;
    }

    /** Classic CRI AFS ("AFS\0" + count + offset/size table). Returns null when the file isn't one. */
    static List<long[]> afsEntries(File f) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            if (raf.length() < 16) return null;
            byte[] h = new byte[8];
            raf.readFully(h);
            if (h[0] != 'A' || h[1] != 'F' || h[2] != 'S' || h[3] != 0) return null;
            long count = (h[4] & 0xFFL) | (h[5] & 0xFFL) << 8 | (h[6] & 0xFFL) << 16 | (h[7] & 0xFFL) << 24;
            if (count <= 0 || count > 65535 || 8 + count * 8 > raf.length()) return null;
            byte[] t = new byte[(int) count * 8];
            raf.readFully(t);
            List<long[]> out = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                long off = le(t, i * 8), len = le(t, i * 8 + 4);
                if (off + len > raf.length()) len = Math.max(0, raf.length() - off);
                out.add(new long[]{off, len});
            }
            return out;
        }
    }

    private static long le(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    static String guessExt(byte[] h) {
        if ((h[0] & 0xFF) == 0x80 && h[1] == 0) return "adx";
        String s = new String(h, 0, 4, StandardCharsets.ISO_8859_1);
        if (s.equals("RIFF")) return "wav";
        if (s.equals("VAGp")) return "vag";
        if (s.equals("AIX ") || s.equals("AIXF")) return "aix";
        if (s.equals("SShd")) return "ads";
        if (s.equals("HCA\0") || ((h[0] & 0x7F) == 'H' && (h[1] & 0x7F) == 'C' && (h[2] & 0x7F) == 'A')) return "hca";
        if (s.equals("AFS2")) return "awb";
        return "bin";
    }
}
