package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.Locale;

/** A file referenced by a descriptor, opened and ready to map: where its sector data starts and ends. */
final class DataFile {
    final ByteSource src;
    final long dataOffset;
    final long dataLength;
    final boolean pcm; // true when the payload is plain 16-bit stereo audio (wav/decoded), false for raw sector images
    final String name;

    private DataFile(ByteSource src, long off, long len, boolean pcm, String name) {
        this.src = src;
        this.dataOffset = off;
        this.dataLength = len;
        this.pcm = pcm;
        this.name = name;
    }

    static final String[] COMPRESSED = {"flac", "ape", "wv", "mp3", "ogg", "oga", "m4a", "aac", "opus", "tta", "wma"};
    static final String[] RAW_EXT = {"bin", "img", "raw", "iso", "wav", "flac", "ape", "wv"};

    static boolean isCompressed(String name) {
        String e = FileResolver.ext(name);
        for (String c : COMPRESSED) if (c.equals(e)) return true;
        return false;
    }

    /** Opens a file for a cue/toc. typeHint is the cue FILE type (BINARY, MOTOROLA, WAVE, MP3, ...). */
    static DataFile open(Disc disc, FileResolver res, String name, String typeHint, String descriptorName) throws IOException {
        String exact = res.findName(name);
        if (exact == null) {
            exact = res.guess(name, descriptorName, RAW_EXT);
            if (exact == null) throw new FileResolver.MissingFileException(FileResolver.stripPath(name));
            disc.warnings.add("\"" + FileResolver.stripPath(name) + "\" not found, using \"" + exact + "\" instead");
        }
        String type = typeHint == null ? "" : typeHint.toUpperCase(Locale.ROOT);
        if (isCompressed(exact)) {
            ByteSource pcm = res.openDecodedPcm(exact);
            disc.resources.add(pcm);
            return new DataFile(pcm, 0, pcm.length(), true, exact);
        }
        ByteSource src = res.open(exact);
        disc.resources.add(src);
        byte[] head = new byte[Math.min(12, (int) Math.min(12, src.length()))];
        src.readFully(0, head, 0, head.length);
        boolean riff = head.length >= 12 && new String(head, 0, 4, "ISO-8859-1").equals("RIFF")
                && new String(head, 8, 4, "ISO-8859-1").equals("WAVE");
        if (riff) return wav(disc, src, exact);
        if (type.equals("WAVE") && !riff) disc.warnings.add(exact + " is marked WAVE but has no RIFF header; reading it as raw data");
        return new DataFile(src, 0, src.length(), false, exact);
    }

    private static DataFile wav(Disc disc, ByteSource src, String name) throws IOException {
        long pos = 12, len = src.length();
        byte[] h = new byte[8];
        int ch = 2, rate = 44100, bits = 16, fmtTag = 1;
        while (pos + 8 <= len) {
            src.readFully(pos, h, 0, 8);
            String id = new String(h, 0, 4, "ISO-8859-1");
            long size = TextUtil.u32le(h, 4) & 0xFFFFFFFFL;
            if (id.equals("fmt ")) {
                byte[] f = src.readBytes(pos + 8, (int) Math.min(size, 40));
                fmtTag = TextUtil.u16le(f, 0);
                ch = TextUtil.u16le(f, 2);
                rate = TextUtil.u32le(f, 4);
                bits = TextUtil.u16le(f, 14);
            } else if (id.equals("data")) {
                if (ch != 2 || rate != 44100 || bits != 16 || (fmtTag != 1 && fmtTag != 0xFFFE))
                    disc.warnings.add(name + " is " + ch + "ch " + rate + " Hz " + bits + "-bit, not CD audio; it will play at the wrong speed/format");
                long dataLen = Math.min(size, len - pos - 8);
                if (size == 0xFFFFFFFFL || size == 0) dataLen = len - pos - 8;
                return new DataFile(src, pos + 8, dataLen, true, name);
            }
            pos += 8 + size + (size & 1);
        }
        throw new IOException(name + ": WAVE file has no data chunk");
    }
}
