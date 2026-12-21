package com.section9agent.vdr.engine;

/** One track of a mounted disc. All positions are absolute LBAs (LBA 0 = MSF 00:02:00). */
public final class Track {
    public int number;
    public boolean audio = true;
    /** AUDIO, MODE1, MODE2, ... (for display). */
    public String mode = "AUDIO";
    public int session = 1;
    /** Start of the pregap (INDEX 00), or -1 when the track has none. */
    public int index0 = -1;
    /** Start of the track proper (INDEX 01). */
    public int index1;
    /** Exclusive end of this track's area (where the next track's pregap or the lead-out starts). */
    public int end;
    public boolean preEmphasis, copyPermitted, fourChannel;
    public String isrc;
    public String title, performer, songwriter, composer;

    /** Pregap length in sectors (0 if none). */
    public int pregap() { return index0 >= 0 ? index1 - index0 : 0; }

    /** Length from INDEX 01 to the end of the track area. */
    public int length() { return end - index1; }

    @Override public String toString() {
        return String.format("Track %02d %-6s s%d idx0=%d idx1=%d end=%d len=%s", number, mode, session, index0, index1, end, Msf.format(length()));
    }
}
