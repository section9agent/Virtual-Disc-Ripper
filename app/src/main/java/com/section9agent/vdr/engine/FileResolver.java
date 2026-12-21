package com.section9agent.vdr.engine;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finds the files a descriptor (cue, ccd, mds, toc, gdi...) points at. Names are matched
 * case-insensitively, and when a name is wrong (renamed bin, .bin vs .img) we try a few
 * sensible fallbacks, the way most CD tools do.
 */
public abstract class FileResolver {

    /** Thrown when a referenced file can't be found; the UI uses it to ask the user to locate it. */
    public static final class MissingFileException extends FileNotFoundException {
        public final String wantedName;
        public MissingFileException(String wantedName) {
            super("Can't find \"" + wantedName + "\" next to the image");
            this.wantedName = wantedName;
        }
    }

    /** Names of every file available next to the descriptor. */
    public abstract List<String> listNames() throws IOException;

    /** Opens an exact name returned by listNames(). */
    protected abstract ByteSource openExact(String exactName) throws IOException;

    /**
     * Decodes a compressed audio file (FLAC, etc.) to raw 16-bit 44.1 kHz stereo little-endian PCM
     * and returns it. Platforms that can't decode throw IOException.
     */
    public ByteSource openDecodedPcm(String exactName) throws IOException {
        throw new IOException("Decoding " + exactName + " is not supported here");
    }

    /** Opens a CHD through the native libchdr wrapper. */
    public ChdFile openChd(String exactName) throws IOException {
        throw new IOException("CHD support is not available here");
    }

    public final String findName(String wanted) throws IOException {
        if (wanted == null || wanted.isEmpty()) return null;
        String base = stripPath(wanted);
        List<String> names = listNames();
        for (String n : names) if (n.equals(base)) return n;
        for (String n : names) if (n.equalsIgnoreCase(base)) return n;
        return null;
    }

    public final ByteSource open(String wanted) throws IOException {
        String n = findName(wanted);
        if (n == null) throw new MissingFileException(stripPath(wanted));
        return openExact(n);
    }

    /** Like open() but tries other extensions / the only candidate file when the name is wrong. */
    public final ByteSource openLenient(String wanted, String descriptorName, String... exts) throws IOException {
        String n = findName(wanted);
        if (n == null) n = guess(wanted, descriptorName, exts);
        if (n == null) throw new MissingFileException(stripPath(wanted));
        return openExact(n);
    }

    public final String guess(String wanted, String descriptorName, String... exts) throws IOException {
        List<String> names = listNames();
        String wb = baseNoExt(stripPath(wanted == null ? "" : wanted));
        String db = baseNoExt(descriptorName == null ? "" : descriptorName);
        for (String stem : new String[]{wb, db}) {
            if (stem.isEmpty()) continue;
            for (String e : exts)
                for (String n : names)
                    if (n.equalsIgnoreCase(stem + "." + e)) return n;
        }
        // single file with an acceptable extension
        List<String> cands = new ArrayList<>();
        for (String n : names)
            for (String e : exts)
                if (n.toLowerCase(Locale.ROOT).endsWith("." + e)) { cands.add(n); break; }
        if (cands.size() == 1) return cands.get(0);
        return null;
    }

    public static String stripPath(String s) {
        int i = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        return i >= 0 ? s.substring(i + 1) : s;
    }

    public static String baseNoExt(String s) {
        int i = s.lastIndexOf('.');
        return i > 0 ? s.substring(0, i) : s;
    }

    public static String ext(String s) {
        int i = s.lastIndexOf('.');
        return i >= 0 ? s.substring(i + 1).toLowerCase(Locale.ROOT) : "";
    }

    /** Plain java.io directory resolver (desktop tests). */
    public static class DirResolver extends FileResolver {
        protected final File dir;
        public DirResolver(File dir) { this.dir = dir; }

        @Override public List<String> listNames() {
            List<String> out = new ArrayList<>();
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) if (f.isFile()) out.add(f.getName());
            return out;
        }

        @Override protected ByteSource openExact(String exactName) throws IOException {
            return ByteSource.ChannelSource.ofFile(new File(dir, exactName));
        }
    }
}
