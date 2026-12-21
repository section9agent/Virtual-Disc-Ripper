package com.section9agent.vdr.engine;

/** JNI bridge to libvdr (libFLAC, LAME, libchdr). */
public final class NativeLib {
    private NativeLib() {}

    private static volatile boolean loaded;
    private static Throwable loadError;

    public static synchronized void ensureLoaded() {
        if (loaded) return;
        if (loadError != null) throw new IllegalStateException("Native library unavailable", loadError);
        try {
            String p = System.getProperty("vdr.native.path");
            if (p != null) System.load(p); else System.loadLibrary("vdr");
            loaded = true;
        } catch (Throwable t) {
            loadError = t;
            throw new IllegalStateException("Native library unavailable", t);
        }
    }

    // FLAC encoder
    static native long flacOpen(int fd, String path, int level, long totalSamples, String[] comments,
                                byte[] picture, String pictureMime, int picWidth, int picHeight);
    static native boolean flacWrite(long h, byte[] pcm, int off, int len);
    static native int flacClose(long h);

    // FLAC decoder -> raw 16-bit stereo PCM. Returns sample frames or negative error.
    public static native long flacDecode(int inFd, String inPath, int outFd, String outPath);

    // LAME
    static native long lameOpen(int bitrate, int vbrQuality, int quality);
    static native byte[] lameEncode(long h, byte[] pcm, int off, int len);
    static native byte[] lameFlush(long h);
    static native byte[] lameTag(long h);
    static native void lameClose(long h);
    public static native String lameVersion();

    // CHD
    static native long chdOpen(int fd, String path);
    static native String chdErrorString(int err);
    static native long[] chdInfo(long h);
    static native String chdMetadata(long h, int tag, int index);
    static native int chdRead(long h, int hunk, byte[] out);
    static native void chdClose(long h);

    // vgmstream (game audio preview)
    static native long vgmOpen(String path, int subsong);
    static native long[] vgmInfo(long h);
    static native String vgmDescribe(long h);
    static native int vgmFill(long h, short[] buf, int frames);
    static native void vgmClose(long h);

    /** Public bridge for the game package. */
    public static final class Vgm {
        private Vgm() {}
        public static long open(String path, int subsong) { return vgmOpen(path, subsong); }
        public static long[] info(long h) { return vgmInfo(h); }
        public static String describe(long h) { return vgmDescribe(h); }
        public static int fill(long h, short[] buf, int frames) { return vgmFill(h, buf, frames); }
        public static void close(long h) { vgmClose(h); }
    }

    /** CHD opened from an fd (Android) or path (desktop). The fd only needs to stay valid during open. */
    public static ChdFile openChd(int fd, String path) throws java.io.IOException {
        ensureLoaded();
        long h = chdOpen(fd, path);
        if (h == 0) throw new java.io.IOException("Can't open CHD file");
        if (h < 0) throw new java.io.IOException("CHD error: " + chdErrorString((int) (-h - 1)));
        final long handle = h;
        final long[] info = chdInfo(h);
        return new ChdFile() {
            boolean closed;
            @Override public int hunkBytes() { return (int) info[0]; }
            @Override public int unitBytes() { return (int) info[1]; }
            @Override public long hunkCount() { return info[2]; }
            @Override public synchronized String metadata(int tag, int index) { return chdMetadata(handle, tag, index); }
            @Override public synchronized void readHunk(int hunk, byte[] buf) throws java.io.IOException {
                int err = chdRead(handle, hunk, buf);
                if (err != 0) throw new java.io.IOException("CHD read error: " + chdErrorString(err));
            }
            @Override public synchronized void close() {
                if (!closed) { closed = true; chdClose(handle); }
            }
        };
    }
}
