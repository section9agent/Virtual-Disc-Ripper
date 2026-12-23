package com.section9agent.vdr.engine;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Collects a rip into one zip instead of loose files. Encoders need to seek back in the file they write, which a
 * zip can't do, so each track is made in a temporary file and moved into the zip when it's finished.
 */
public final class ZipFolder implements RipJob.OutputFolder, Closeable {
    private final RipJob.OutputFolder target;
    private final String zipName, inner;
    private final File tmp;
    private final OutputFile file;
    private final ZipOutputStream zip;
    private boolean done;

    /** The zip is named after the disc image; a folder of that same name isn't repeated inside it. */
    public ZipFolder(RipJob.OutputFolder target, String imageName, File tempDir) throws IOException {
        this.target = target;
        Tags t = new Tags();
        t.imageName = FileNaming.imageBase(imageName);
        inner = FileNaming.apply("%image%", t);
        zipName = inner + ".zip";
        tmp = new File(tempDir, "ripzip");
        tmp.mkdirs();
        clean();
        file = target.create(zipName, "application/zip");
        zip = new ZipOutputStream(new BufferedOutputStream(Channels.newOutputStream(file.channel()), 1 << 16), StandardCharsets.UTF_8);
        zip.setLevel(Deflater.NO_COMPRESSION); // audio barely compresses; this keeps it quick
    }

    public String zipName() { return zipName; }

    private String entry(String rel) {
        String p = "/" + rel;
        int i = p.indexOf("/" + inner + "/");
        return (i >= 0 ? p.substring(0, i) + p.substring(i + inner.length() + 1) : p).substring(1);
    }

    @Override public OutputFile create(final String rel, String mime) {
        final File f = new File(tmp, "track.tmp");
        f.delete();
        final OutputFile.PathFile p = new OutputFile.PathFile(f);
        return new OutputFile() {
            private boolean closed;
            @Override public int fd() { return p.fd(); }
            @Override public String path() { return p.path(); }
            @Override public FileChannel channel() throws IOException { return p.channel(); }
            @Override public String displayName() { return rel.substring(rel.lastIndexOf('/') + 1); }
            @Override public void close() throws IOException {
                if (closed) return;
                closed = true;
                p.close();
                if (!f.exists()) return;
                zip.putNextEntry(new ZipEntry(entry(rel)));
                try (InputStream in = new FileInputStream(f)) {
                    byte[] b = new byte[1 << 16];
                    int n;
                    while ((n = in.read(b)) > 0) zip.write(b, 0, n);
                }
                zip.closeEntry();
                f.delete();
            }
        };
    }

    @Override public void writeBytes(String rel, String mime, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(entry(rel)));
        zip.write(data);
        zip.closeEntry();
    }

    @Override public String describe() { return target.describe(); }

    private void clean() {
        File[] old = tmp.listFiles();
        if (old != null) for (File f : old) f.delete();
    }

    /** Writes the zip's index. Call when the rip has finished. */
    public void finish() throws IOException {
        zip.finish();
        zip.flush();
        file.close();
        done = true;
        clean();
    }

    /** Without finish() (cancelled or failed), removes the half-made zip. */
    @Override public void close() {
        if (done) return;
        done = true;
        clean();
        try { file.close(); } catch (IOException ignored) { }
        target.delete(zipName);
    }
}
