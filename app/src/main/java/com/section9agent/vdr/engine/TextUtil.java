package com.section9agent.vdr.engine;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class TextUtil {
    private TextUtil() {}

    /** Decodes a descriptor file: BOM-aware, UTF-8 if valid, otherwise Windows-1252. */
    static String decode(byte[] b) {
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        int start = (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b, start, b.length - start)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, start, b.length - start, Charset.forName("windows-1252"));
        }
    }

    /** Splits a line into tokens, honouring "double quoted strings". */
    static List<String> tokens(String line) {
        List<String> out = new ArrayList<>();
        int i = 0, n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            if (c == '"') {
                int j = i + 1;
                StringBuilder sb = new StringBuilder();
                while (j < n && line.charAt(j) != '"') {
                    if (line.charAt(j) == '\\' && j + 1 < n && line.charAt(j + 1) == '"') { sb.append('"'); j += 2; continue; }
                    sb.append(line.charAt(j++));
                }
                out.add(sb.toString());
                i = j + 1;
            } else {
                int j = i;
                while (j < n && !Character.isWhitespace(line.charAt(j))) j++;
                out.add(line.substring(i, j));
                i = j;
            }
        }
        return out;
    }

    static String rest(List<String> tok, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < tok.size(); i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(tok.get(i));
        }
        return sb.toString();
    }

    static String blankToNull(String s) {
        if (s == null) return null;
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    static int u16le(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8; }
    static int u32le(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24; }
    static long u64le(byte[] b, int o) { return (u32le(b, o) & 0xFFFFFFFFL) | ((long) u32le(b, o + 4)) << 32; }
    static int u16be(byte[] b, int o) { return (b[o] & 0xFF) << 8 | (b[o + 1] & 0xFF); }
    static int u32be(byte[] b, int o) { return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF); }
    static long u64be(byte[] b, int o) { return ((long) u32be(b, o)) << 32 | (u32be(b, o + 4) & 0xFFFFFFFFL); }

    static String ascii(byte[] b, int o, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = o; i < o + len && i < b.length; i++) {
            int c = b[i] & 0xFF;
            if (c == 0) break;
            sb.append((char) c);
        }
        return sb.toString().trim();
    }
}
