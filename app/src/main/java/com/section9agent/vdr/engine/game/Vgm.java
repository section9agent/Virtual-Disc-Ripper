package com.section9agent.vdr.engine.game;

import com.section9agent.vdr.engine.NativeLib;

import java.io.Closeable;
import java.io.IOException;

/** A game audio file opened with vgmstream: decodes to 16-bit PCM (1 or 2 channels). */
public final class Vgm implements Closeable {
    private long h;
    public final int sampleRate, channels, subsong, subsongCount;
    public final long samples;
    public final String meta, codec, streamName;

    private Vgm(long h) {
        this.h = h;
        long[] i = NativeLib.Vgm.info(h);
        sampleRate = (int) i[0];
        channels = (int) i[1];
        samples = i[2];
        subsong = (int) i[3];
        subsongCount = (int) i[4];
        String[] d = NativeLib.Vgm.describe(h).split("\\|", -1);
        meta = d.length > 0 ? d[0] : "";
        codec = d.length > 1 ? d[1] : "";
        streamName = d.length > 2 ? d[2] : "";
    }

    /** Opens path (its extension matters to vgmstream). subsong 0 = default/first. */
    public static Vgm open(String path, int subsong) throws IOException {
        NativeLib.ensureLoaded();
        long h = NativeLib.Vgm.open(path, subsong);
        if (h == 0) throw new IOException("This format can't be previewed (vgmstream doesn't recognise it)");
        return new Vgm(h);
    }

    /** Fills up to 'frames' frames (interleaved). Returns frames written, 0 when finished. */
    public int fill(short[] buf, int frames) throws IOException {
        int r = NativeLib.Vgm.fill(h, buf, frames);
        if (r < 0) throw new IOException("Decoding error");
        return r;
    }

    public double seconds() { return sampleRate > 0 ? (double) samples / sampleRate : 0; }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        if (!meta.isEmpty()) sb.append(meta);
        if (!codec.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(codec);
        sb.append(String.format(java.util.Locale.ROOT, " · %d Hz %s", sampleRate, channels == 1 ? "mono" : "stereo"));
        return sb.toString();
    }

    @Override public void close() {
        if (h != 0) { NativeLib.Vgm.close(h); h = 0; }
    }
}
