package com.section9agent.vdr.engine;

import java.util.Locale;

/** Builds output paths from a template like "%albumartist% - %album%/%tracknumber% - %title%". */
public final class FileNaming {
    private FileNaming() {}

    public static final String DEFAULT_TEMPLATE = "%image%/%tracknumber% - %title%";
    public static final String DEFAULT_IMAGE_TEMPLATE = "%image%/%image%";
    /** Defaults before 1.5; saved settings still holding these move to the new ones. */
    public static final String OLD_TEMPLATE = "%albumartist%/%album% (%year%)/%tracknumber% - %title%";
    public static final String OLD_IMAGE_TEMPLATE = "%albumartist%/%album% (%year%)/%albumartist% - %album%";

    /** Image file name without its extension. */
    public static String imageBase(String imageName) {
        if (imageName == null) return "";
        String s = imageName.substring(Math.max(imageName.lastIndexOf('/'), imageName.lastIndexOf('\\')) + 1);
        return s.replaceAll("\\.[A-Za-z0-9]{1,4}$", "");
    }

    public static String apply(String template, Tags t) {
        String year = t.date != null && t.date.length() >= 4 ? t.date.substring(0, 4) : (t.date == null ? "" : t.date);
        String s = template;
        s = rep(s, "%image%", nz(t.imageName, nz(t.album, "Disc")));
        s = rep(s, "%albumartist%", nz(t.albumArtist, nz(t.artist, "Unknown Artist")));
        s = rep(s, "%artist%", nz(t.artist, nz(t.albumArtist, "Unknown Artist")));
        s = rep(s, "%album%", nz(t.album, "Unknown Album"));
        s = rep(s, "%title%", nz(t.title, "Track " + two(t.trackNumber)));
        s = rep(s, "%tracknumber%", two(t.trackNumber));
        s = rep(s, "%track%", two(t.trackNumber));
        s = rep(s, "%discnumber%", String.valueOf(Math.max(1, t.discNumber)));
        s = rep(s, "%year%", year);
        s = rep(s, "%date%", nz(t.date, ""));
        s = rep(s, "%genre%", nz(t.genre, ""));
        s = rep(s, "%label%", nz(t.label, ""));
        s = rep(s, "%catalog%", nz(t.catalogNumber, ""));
        // clean each path part
        StringBuilder out = new StringBuilder();
        for (String part : s.split("/")) {
            String p = cleanPart(part);
            if (p.isEmpty()) continue;
            if (out.length() > 0) out.append('/');
            out.append(p);
        }
        return out.length() == 0 ? "Track " + two(t.trackNumber) : out.toString();
    }

    private static String rep(String s, String key, String val) {
        // case-insensitive replace
        String lower = s.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int i = 0, k;
        while ((k = lower.indexOf(key, i)) >= 0) {
            sb.append(s, i, k).append(val.replace("/", "-").replace("\\", "-"));
            i = k + key.length();
        }
        sb.append(s.substring(i));
        return sb.toString();
    }

    static String cleanPart(String p) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c < 32 || "\\:*?\"<>|".indexOf(c) >= 0) {
                sb.append(c == ':' ? " -" : (c == '"' ? "'" : "_"));
            } else sb.append(c);
        }
        String r = sb.toString().replaceAll("\\s+", " ").replace("()", "").replace("( )", "").trim();
        while (r.endsWith(".") || r.endsWith(" ")) r = r.substring(0, r.length() - 1);
        while (r.startsWith(".")) r = r.substring(1);
        if (r.length() > 120) r = r.substring(0, 120).trim();
        return r;
    }

    private static String nz(String s, String d) { return s == null || s.trim().isEmpty() ? d : s.trim(); }
    private static String two(int n) { return String.format(Locale.ROOT, "%02d", n); }
}
