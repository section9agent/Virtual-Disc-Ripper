package com.section9agent.vdr.engine;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;

/** A file being written. Native encoders use fd() (or path() on desktop); Java writers use channel(). */
public interface OutputFile extends Closeable {
    int fd();
    String path();
    FileChannel channel() throws IOException;
    String displayName();

    final class PathFile implements OutputFile {
        private final java.io.File file;
        private RandomAccessFile raf;

        public PathFile(java.io.File file) { this.file = file; }

        @Override public int fd() { return -1; }
        @Override public String path() { return file.getAbsolutePath(); }
        @Override public FileChannel channel() throws IOException {
            if (raf == null) {
                raf = new RandomAccessFile(file, "rw");
                raf.setLength(0);
            }
            return raf.getChannel();
        }
        @Override public String displayName() { return file.getName(); }
        @Override public void close() throws IOException { if (raf != null) raf.close(); }
    }
}
