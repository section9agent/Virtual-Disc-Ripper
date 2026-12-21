package com.section9agent.vdr.engine.game;

import com.section9agent.vdr.engine.Disc;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a Digi-Deck game music pack: a zip with pack.json, playlist.m3u8, the untouched game audio files
 * under files/ (as stored on the disc) and CD audio tracks under cdda/ as WAV (bit-exact samples).
 * XA files are copied with full 2352-byte sectors behind a RIFF "CDXA" header, the same way a PC copies them.
 */
public final class GamePack {
    private GamePack() {}

    public static final String FORMAT = "digideck-gamepack";
    public static final int VERSION = 1;

    public static String suggestedName(GameScanner.Result r, String imageName) {
        String t = r.title == null || r.title.isEmpty() ? imageName.replaceAll("\\.[^.]+$", "") : r.title;
        String s = r.serial == null || r.serial.isEmpty() ? "" : " [" + r.serial + "]";
        String sys = r.system.label;
        return (t + s + " (" + sys + ")").replaceAll("[\\\\/:*?\"<>|]", "_") + ".zip";
    }

    public static void write(Disc disc, GameScanner.Result r, String imageName, String appVersion, OutputStream out,
                             GameScanner.Progress prog) throws IOException {
        List<GameScanner.Item> sel = new ArrayList<>();
        long total = 0;
        for (GameScanner.Item it : r.items) if (it.selected) { sel.add(it); total += it.sectors; }
        SectorData sd = new SectorData(disc);
        ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
        zip.setLevel(Deflater.NO_COMPRESSION); // audio doesn't compress; keep it fast
        long done = 0;
        byte[] buf = new byte[Disc.SECTOR * 32];
        byte[] user = new byte[2048];
        StringBuilder m3u = new StringBuilder("#EXTM3U\n#PLAYLIST:").append(r.title).append('\n');
        for (GameScanner.Item it : sel) {
            if (prog != null && prog.cancelled()) throw new java.io.InterruptedIOException("Cancelled");
            zip.putNextEntry(new ZipEntry(it.outName()));
            switch (it.kind) {
                case CDDA: {
                    zip.write(wavHeader((long) it.sectors * Disc.SECTOR));
                    for (int k = 0; k < it.sectors; k += 32) {
                        int n = Math.min(32, it.sectors - k);
                        disc.readSectors(it.lba + k, n, buf, 0);
                        zip.write(buf, 0, n * Disc.SECTOR);
                        done += n;
                        report(prog, it, done, total);
                    }
                    m3u.append("#EXTINF:").append(it.sectors / 75).append(',').append(it.path).append('\n');
                    break;
                }
                case XA: {
                    zip.write(cdxaHeader((long) it.sectors * Disc.SECTOR));
                    for (int k = 0; k < it.sectors; k += 32) {
                        int n = Math.min(32, it.sectors - k);
                        disc.readSectors(it.lba + k, n, buf, 0);
                        zip.write(buf, 0, n * Disc.SECTOR);
                        done += n;
                        report(prog, it, done, total);
                    }
                    m3u.append("#EXTINF:-1,").append(it.path).append('\n');
                    break;
                }
                default: {
                    long left = it.size;
                    for (int k = 0; left > 0; k++) {
                        sd.user(it.lba + k, user, 0);
                        int n = (int) Math.min(2048, left);
                        zip.write(user, 0, n);
                        left -= n;
                        done++;
                        if ((k & 31) == 0) report(prog, it, done, total);
                    }
                    m3u.append("#EXTINF:-1,").append(it.path).append('\n');
                }
            }
            m3u.append(it.outName()).append('\n');
            zip.closeEntry();
        }
        zip.putNextEntry(new ZipEntry("playlist.m3u8"));
        zip.write(m3u.toString().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("pack.json"));
        zip.write(json(r, sel, imageName, appVersion).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        zip.finish();
        zip.flush();
    }

    private static void report(GameScanner.Progress p, GameScanner.Item it, long done, long total) {
        if (p != null) p.update(it.path, total > 0 ? (float) done / total : 0f);
    }

    static byte[] wavHeader(long dataBytes) {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes(StandardCharsets.ISO_8859_1)).putInt((int) (36 + dataBytes)).put("WAVE".getBytes(StandardCharsets.ISO_8859_1));
        h.put("fmt ".getBytes(StandardCharsets.ISO_8859_1)).putInt(16).putShort((short) 1).putShort((short) 2)
                .putInt(44100).putInt(176400).putShort((short) 4).putShort((short) 16);
        h.put("data".getBytes(StandardCharsets.ISO_8859_1)).putInt((int) dataBytes);
        return h.array();
    }

    /** RIFF/CDXA header used by Windows when copying Mode 2 files; vgmstream reads it directly. */
    static byte[] cdxaHeader(long dataBytes) {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes(StandardCharsets.ISO_8859_1)).putInt((int) (36 + dataBytes)).put("CDXA".getBytes(StandardCharsets.ISO_8859_1));
        h.put("fmt ".getBytes(StandardCharsets.ISO_8859_1)).putInt(16);
        h.putInt(0);                                   // owner id
        h.put((byte) 0x15).put((byte) 0x55);           // attributes (Mode 2, interleaved/form 2, read for all)
        h.put((byte) 'X').put((byte) 'A');
        h.put((byte) 0);                               // file number
        h.put(new byte[7]);                            // reserved
        h.put("data".getBytes(StandardCharsets.ISO_8859_1)).putInt((int) dataBytes);
        return h.array();
    }

    private static String q(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': break;
                case '\t': b.append("\\t"); break;
                default: if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    static String json(GameScanner.Result r, List<GameScanner.Item> sel, String imageName, String appVersion) {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder j = new StringBuilder();
        j.append("{\n");
        j.append("  \"format\": ").append(q(FORMAT)).append(",\n");
        j.append("  \"version\": ").append(VERSION).append(",\n");
        j.append("  \"system\": ").append(q(r.system.name())).append(",\n");
        j.append("  \"systemName\": ").append(q(r.system.label)).append(",\n");
        j.append("  \"title\": ").append(q(r.title)).append(",\n");
        j.append("  \"serial\": ").append(q(r.serial)).append(",\n");
        j.append("  \"region\": ").append(q(r.region)).append(",\n");
        j.append("  \"volumeId\": ").append(q(r.volumeId)).append(",\n");
        j.append("  \"sourceImage\": ").append(q(imageName)).append(",\n");
        j.append("  \"createdBy\": ").append(q("Virtual Disc Ripper " + appVersion)).append(",\n");
        j.append("  \"created\": ").append(q(iso.format(new Date()))).append(",\n");
        j.append("  \"player\": \"vgmstream\",\n");
        j.append("  \"notes\": [");
        for (int i = 0; i < r.notes.size(); i++) j.append(i == 0 ? "" : ", ").append(q(r.notes.get(i)));
        j.append("],\n  \"tracks\": [\n");
        for (int i = 0; i < sel.size(); i++) {
            GameScanner.Item it = sel.get(i);
            j.append("    {\"file\": ").append(q(it.outName()));
            j.append(", \"discPath\": ").append(q(it.path));
            j.append(", \"kind\": ").append(q(it.kind.name()));
            j.append(", \"format\": ").append(q(it.format));
            j.append(", \"category\": ").append(q(it.category.name()));
            j.append(", \"bytes\": ").append(it.size);
            j.append(", \"lba\": ").append(it.lba);
            j.append(", \"sectors\": ").append(it.sectors);
            if (it.kind == GameScanner.Kind.CDDA) {
                j.append(", \"track\": ").append(it.track);
                j.append(", \"seconds\": ").append(String.format(Locale.ROOT, "%.3f", it.sectors / 75.0));
            }
            j.append('}').append(i + 1 < sel.size() ? ",\n" : "\n");
        }
        j.append("  ]\n}\n");
        return j.toString();
    }
}
