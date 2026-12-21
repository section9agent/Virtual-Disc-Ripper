package com.section9agent.vdr.engine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/** Turns CD PCM (16-bit LE stereo 44.1 kHz) into a tagged file. */
public abstract class AudioEncoder {
    public enum Format {
        FLAC("flac", "FLAC"), WAV("wav", "WAV"), MP3("mp3", "MP3");
        public final String ext, label;
        Format(String ext, String label) { this.ext = ext; this.label = label; }
    }

    public abstract void open(OutputFile out, long totalSamples, Tags tags) throws IOException;
    public abstract void write(byte[] pcm, int off, int len) throws IOException;
    public abstract void close() throws IOException;
    public abstract String describe();

    /** Settings for each format. */
    public static final class Settings {
        public int flacLevel = 8;
        public boolean mp3Vbr = false;
        public int mp3Bitrate = 320;
        public int mp3VbrQuality = 0;
        public int mp3Quality = 2;
    }

    public static AudioEncoder create(Format f, Settings s) {
        switch (f) {
            case FLAC: return new Flac(s.flacLevel);
            case MP3: return new Mp3(s.mp3Vbr ? -1 : s.mp3Bitrate, s.mp3Vbr ? s.mp3VbrQuality : -1, s.mp3Quality);
            default: return new Wav();
        }
    }

    // ------------------------------------------------------------------ FLAC
    public static final class Flac extends AudioEncoder {
        private final int level;
        private long h;
        Flac(int level) { this.level = level; }

        @Override public void open(OutputFile out, long totalSamples, Tags tags) throws IOException {
            NativeLib.ensureLoaded();
            h = NativeLib.flacOpen(out.fd(), out.path(), level, totalSamples, tags.vorbisComments(),
                    tags.cover, tags.coverMime, tags.coverWidth, tags.coverHeight);
            if (h == 0) throw new IOException("Couldn't start the FLAC encoder for " + out.displayName());
        }

        @Override public void write(byte[] pcm, int off, int len) throws IOException {
            if (!NativeLib.flacWrite(h, pcm, off, len)) throw new IOException("FLAC encoding failed (verify error or disk full)");
        }

        @Override public void close() throws IOException {
            if (h == 0) return;
            int r = NativeLib.flacClose(h);
            h = 0;
            if (r != 0) throw new IOException("FLAC encoder finished with error state " + r);
        }

        @Override public String describe() { return "FLAC level " + level + " (libFLAC 1.5.0, verified)"; }
    }

    // ------------------------------------------------------------------ MP3
    public static final class Mp3 extends AudioEncoder {
        private final int bitrate, vbrQ, quality;
        private long h;
        private FileChannel ch;
        private long dataStart;

        Mp3(int bitrate, int vbrQ, int quality) { this.bitrate = bitrate; this.vbrQ = vbrQ; this.quality = quality; }

        @Override public void open(OutputFile out, long totalSamples, Tags tags) throws IOException {
            NativeLib.ensureLoaded();
            h = NativeLib.lameOpen(bitrate, vbrQ, quality);
            if (h == 0) throw new IOException("Couldn't start the MP3 encoder");
            ch = out.channel();
            ch.position(0);
            byte[] id3 = Id3.build(tags, 1024);
            writeAll(ByteBuffer.wrap(id3));
            dataStart = ch.position();
        }

        private void writeAll(ByteBuffer b) throws IOException {
            while (b.hasRemaining()) ch.write(b);
        }

        @Override public void write(byte[] pcm, int off, int len) throws IOException {
            byte[] mp3 = NativeLib.lameEncode(h, pcm, off, len);
            if (mp3 == null) throw new IOException("MP3 encoding failed");
            writeAll(ByteBuffer.wrap(mp3));
        }

        @Override public void close() throws IOException {
            if (h == 0) return;
            try {
                byte[] tail = NativeLib.lameFlush(h);
                if (tail != null) writeAll(ByteBuffer.wrap(tail));
                byte[] tag = NativeLib.lameTag(h);
                if (tag != null) {
                    long end = ch.position();
                    ch.position(dataStart);
                    writeAll(ByteBuffer.wrap(tag));
                    ch.position(end);
                }
                ch.force(false);
            } finally {
                NativeLib.lameClose(h);
                h = 0;
            }
        }

        @Override public String describe() {
            return (vbrQ >= 0 ? "MP3 VBR V" + vbrQ : "MP3 CBR " + bitrate + " kbps") + " (LAME " + NativeLib.lameVersion() + ", -q " + quality + ")";
        }
    }

    // ------------------------------------------------------------------ WAV
    public static final class Wav extends AudioEncoder {
        private FileChannel ch;
        private long dataSizePos, dataBytes;

        @Override public void open(OutputFile out, long totalSamples, Tags tags) throws IOException {
            ch = out.channel();
            ch.position(0);
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes(StandardCharsets.ISO_8859_1)).putInt(0).put("WAVE".getBytes(StandardCharsets.ISO_8859_1));
            h.put("fmt ".getBytes(StandardCharsets.ISO_8859_1)).putInt(16).putShort((short) 1).putShort((short) 2)
                    .putInt(44100).putInt(44100 * 4).putShort((short) 4).putShort((short) 16);
            h.put("data".getBytes(StandardCharsets.ISO_8859_1)).putInt(0);
            h.flip();
            while (h.hasRemaining()) ch.write(h);
            dataSizePos = 40;
            pendingTags = tags;
        }

        private Tags pendingTags;

        @Override public void write(byte[] pcm, int off, int len) throws IOException {
            ByteBuffer b = ByteBuffer.wrap(pcm, off, len);
            while (b.hasRemaining()) ch.write(b);
            dataBytes += len;
        }

        @Override public void close() throws IOException {
            if (ch == null) return;
            if ((dataBytes & 1) != 0) ch.write(ByteBuffer.wrap(new byte[1]));
            // LIST/INFO for Windows-style players, id3 chunk for everything else
            byte[] info = infoChunk(pendingTags);
            ByteBuffer b = ByteBuffer.wrap(info);
            while (b.hasRemaining()) ch.write(b);
            byte[] id3 = Id3.build(pendingTags, 0);
            ByteBuffer ih = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            ih.put("id3 ".getBytes(StandardCharsets.ISO_8859_1)).putInt(id3.length).flip();
            while (ih.hasRemaining()) ch.write(ih);
            ByteBuffer ib = ByteBuffer.wrap(id3);
            while (ib.hasRemaining()) ch.write(ib);
            if ((id3.length & 1) != 0) ch.write(ByteBuffer.wrap(new byte[1]));
            long total = ch.position();
            ByteBuffer v = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
            v.putInt((int) Math.min(0xFFFFFFFFL, total - 8)).flip();
            ch.write(v, 4);
            v.clear();
            v.putInt((int) Math.min(0xFFFFFFFFL, dataBytes)).flip();
            ch.write(v, dataSizePos);
            ch.force(false);
            ch = null;
        }

        private static byte[] infoChunk(Tags t) {
            java.io.ByteArrayOutputStream sub = new java.io.ByteArrayOutputStream();
            sub.write('I'); sub.write('N'); sub.write('F'); sub.write('O');
            info(sub, "INAM", t.title);
            info(sub, "IART", t.artist);
            info(sub, "IPRD", t.album);
            info(sub, "ICRD", t.date);
            info(sub, "IGNR", t.genre);
            info(sub, "ICMT", t.comment);
            if (t.trackNumber > 0) info(sub, "ITRK", String.valueOf(t.trackNumber));
            info(sub, "ISFT", "Virtual Disc Ripper");
            byte[] body = sub.toByteArray();
            ByteBuffer b = ByteBuffer.allocate(8 + body.length).order(ByteOrder.LITTLE_ENDIAN);
            b.put("LIST".getBytes(StandardCharsets.ISO_8859_1)).putInt(body.length).put(body);
            return b.array();
        }

        private static void info(java.io.ByteArrayOutputStream o, String id, String v) {
            if (v == null || v.trim().isEmpty()) return;
            byte[] s = v.trim().getBytes(StandardCharsets.UTF_8);
            int len = s.length + 1;
            o.write(id.charAt(0)); o.write(id.charAt(1)); o.write(id.charAt(2)); o.write(id.charAt(3));
            o.write(len & 0xFF); o.write((len >> 8) & 0xFF); o.write((len >> 16) & 0xFF); o.write((len >> 24) & 0xFF);
            o.write(s, 0, s.length);
            o.write(0);
            if ((len & 1) != 0) o.write(0);
        }

        @Override public String describe() { return "WAV 16-bit 44.1 kHz stereo"; }
    }
}
