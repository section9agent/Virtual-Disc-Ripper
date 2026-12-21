package com.section9agent.vdr.engine;

import java.io.Closeable;
import java.io.IOException;

/** MAME CHD container, opened by the native libchdr wrapper. */
public interface ChdFile extends Closeable {
    int TAG_CHT2 = 0x43485432; // 'CHT2' CD track metadata v2
    int TAG_CHTR = 0x43485452; // 'CHTR' CD track metadata v1
    int TAG_CHGD = 0x43484744; // 'CHGD' GD-ROM track metadata

    int hunkBytes();
    int unitBytes();
    long hunkCount();
    /** Metadata string for tag/index, or null when absent. */
    String metadata(int tag, int index) throws IOException;
    /** Decompresses one hunk into buf (hunkBytes long). */
    void readHunk(int hunk, byte[] buf) throws IOException;
}
