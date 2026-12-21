package com.section9agent.vdr.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Opens any supported disc image and returns its mounted Disc. */
public final class ImageOpener {
    private ImageOpener() {}

    /** Files the library shows as discs (descriptors first; a bin/img that has a cue next to it is hidden). */
    public static final List<String> DESCRIPTORS = Arrays.asList("cue", "ccd", "mds", "nrg", "cdi", "toc", "gdi", "chd");
    public static final List<String> STANDALONE = Arrays.asList("iso", "bin", "img", "raw");

    public static boolean isImage(String name) {
        String e = FileResolver.ext(name);
        return DESCRIPTORS.contains(e) || STANDALONE.contains(e);
    }

    /** Hides raw files that belong to a descriptor in the same folder (track.bin next to track.cue). */
    public static List<String> libraryEntries(List<String> names) {
        Set<String> stems = new HashSet<>();
        for (String n : names) if (DESCRIPTORS.contains(FileResolver.ext(n)) && !FileResolver.ext(n).equals("chd") && !FileResolver.ext(n).equals("nrg") && !FileResolver.ext(n).equals("cdi"))
            stems.add(FileResolver.baseNoExt(n).toLowerCase(java.util.Locale.ROOT));
        boolean anyCue = false;
        for (String n : names) if (FileResolver.ext(n).equals("cue") || FileResolver.ext(n).equals("toc") || FileResolver.ext(n).equals("gdi")) anyCue = true;
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (String n : names) {
            String e = FileResolver.ext(n);
            if (DESCRIPTORS.contains(e)) { out.add(n); continue; }
            if (!STANDALONE.contains(e)) continue;
            String stem = FileResolver.baseNoExt(n).toLowerCase(java.util.Locale.ROOT);
            if (stems.contains(stem)) continue;
            // "Album (Track 01).bin" style files referenced by a cue in the same folder
            if (anyCue && (e.equals("bin") || e.equals("raw")) && stem.matches(".*\\(track \\d+\\)$")) continue;
            out.add(n);
        }
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** Mounts the image named 'name' found through the resolver. */
    public static Disc open(String name, FileResolver res) throws IOException {
        String ext = FileResolver.ext(name);
        Disc d;
        switch (ext) {
            case "cue":
                try (ByteSource s = res.open(name)) { d = CueParser.parse(TextUtil.decode(s.readAll(4 << 20)), name, res); }
                break;
            case "ccd":
                try (ByteSource s = res.open(name)) { d = CcdParser.parse(TextUtil.decode(s.readAll(4 << 20)), name, res); }
                break;
            case "toc":
                try (ByteSource s = res.open(name)) { d = TocParser.parse(TextUtil.decode(s.readAll(4 << 20)), name, res); }
                break;
            case "gdi":
                try (ByteSource s = res.open(name)) { d = GdiParser.parse(TextUtil.decode(s.readAll(1 << 20)), name, res); }
                break;
            case "mds":
                try (ByteSource s = res.open(name)) { d = MdsParser.parse(s, name, res); }
                break;
            case "nrg":
                d = NrgParser.parse(res.open(name), name);
                break;
            case "cdi":
                d = CdiParser.parse(res.open(name), name);
                break;
            case "chd":
                d = ChdParser.parse(res.openChd(res.findName(name)), name);
                break;
            default: {
                // A lone bin/img/iso. If a descriptor with the same name sits next to it, use that instead.
                String stem = FileResolver.baseNoExt(FileResolver.stripPath(name));
                for (String de : new String[]{"cue", "ccd", "mds", "toc"}) {
                    String found = res.findName(stem + "." + de);
                    if (found != null) return open(found, res);
                }
                ByteSource s = res.open(name);
                byte[] tail = s.length() > 12 ? s.readBytes(s.length() - 12, 12) : new byte[0];
                if (tail.length == 12 && (new String(tail, 0, 4, StandardCharsets.ISO_8859_1).equals("NER5")
                        || new String(tail, 4, 4, StandardCharsets.ISO_8859_1).equals("NERO"))) {
                    d = NrgParser.parse(s, name);
                } else {
                    d = RawImage.parse(s, name);
                }
            }
        }
        return d;
    }
}
