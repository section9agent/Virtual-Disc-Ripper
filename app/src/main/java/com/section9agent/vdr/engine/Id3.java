package com.section9agent.vdr.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** ID3v2.4 tag writer (UTF-8 text frames + front cover). */
public final class Id3 {
    private Id3() {}

    public static byte[] build(Tags t, int padding) {
        try {
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            text(f, "TIT2", t.title);
            text(f, "TPE1", t.artist);
            text(f, "TPE2", t.albumArtist);
            text(f, "TALB", t.album);
            if (t.trackNumber > 0) text(f, "TRCK", t.trackNumber + (t.trackTotal > 0 ? "/" + t.trackTotal : ""));
            if (t.discNumber > 0) text(f, "TPOS", t.discNumber + (t.discTotal > 0 ? "/" + t.discTotal : ""));
            text(f, "TDRC", t.date);
            text(f, "TCON", t.genre);
            text(f, "TCOM", t.composer);
            text(f, "TSRC", t.isrc);
            text(f, "TPUB", t.label);
            text(f, "TENC", "Virtual Disc Ripper");
            if (t.comment != null && !t.comment.isEmpty()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                b.write(3);
                b.write("eng".getBytes(StandardCharsets.ISO_8859_1));
                b.write(0);
                b.write(t.comment.getBytes(StandardCharsets.UTF_8));
                frame(f, "COMM", b.toByteArray());
            }
            txxx(f, "CATALOGNUMBER", t.catalogNumber);
            txxx(f, "BARCODE", t.barcode);
            txxx(f, "MusicBrainz Album Id", t.mbAlbumId);
            txxx(f, "MusicBrainz Artist Id", t.mbArtistId);
            txxx(f, "MusicBrainz Album Artist Id", t.mbAlbumArtistId);
            txxx(f, "MusicBrainz Release Group Id", t.mbReleaseGroupId);
            txxx(f, "MusicBrainz Disc Id", t.mbDiscId);
            txxx(f, "DISCOGS_RELEASE_ID", t.discogsReleaseId);
            if (t.mbTrackId != null && !t.mbTrackId.isEmpty()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                b.write("http://musicbrainz.org".getBytes(StandardCharsets.ISO_8859_1));
                b.write(0);
                b.write(t.mbTrackId.getBytes(StandardCharsets.ISO_8859_1));
                frame(f, "UFID", b.toByteArray());
            }
            if (t.cover != null && t.cover.length > 0) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                b.write(0);
                b.write((t.coverMime == null ? "image/jpeg" : t.coverMime).getBytes(StandardCharsets.ISO_8859_1));
                b.write(0);
                b.write(3); // front cover
                b.write(0); // empty description
                b.write(t.cover);
                frame(f, "APIC", b.toByteArray());
            }
            byte[] frames = f.toByteArray();
            int size = frames.length + Math.max(0, padding);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(new byte[]{'I', 'D', '3', 4, 0, 0});
            out.write(synchsafe(size));
            out.write(frames);
            out.write(new byte[Math.max(0, padding)]);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void text(ByteArrayOutputStream f, String id, String v) throws IOException {
        if (v == null || v.trim().isEmpty()) return;
        byte[] s = v.trim().getBytes(StandardCharsets.UTF_8);
        byte[] b = new byte[s.length + 1];
        b[0] = 3;
        System.arraycopy(s, 0, b, 1, s.length);
        frame(f, id, b);
    }

    private static void txxx(ByteArrayOutputStream f, String desc, String v) throws IOException {
        if (v == null || v.trim().isEmpty()) return;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(3);
        b.write(desc.getBytes(StandardCharsets.UTF_8));
        b.write(0);
        b.write(v.trim().getBytes(StandardCharsets.UTF_8));
        frame(f, "TXXX", b.toByteArray());
    }

    private static void frame(ByteArrayOutputStream f, String id, byte[] data) throws IOException {
        f.write(id.getBytes(StandardCharsets.ISO_8859_1));
        f.write(synchsafe(data.length));
        f.write(0);
        f.write(0);
        f.write(data);
    }

    private static byte[] synchsafe(int n) {
        return new byte[]{(byte) ((n >> 21) & 0x7F), (byte) ((n >> 14) & 0x7F), (byte) ((n >> 7) & 0x7F), (byte) (n & 0x7F)};
    }
}
