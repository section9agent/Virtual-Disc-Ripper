package com.section9agent.vdr.engine.game;

import com.section9agent.vdr.engine.Disc;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Lists the songs inside a PS1 XA / STR file. Songs are interleaved sector by sector, told apart by the file and
 * channel numbers in each sector's subheader; a channel can also hold several songs one after another, split by an
 * end-of-file flag. Numbering follows vgmstream's xa.c exactly, so song N here is vgmstream's subsong N.
 */
public final class XaSongs {
    private XaSongs() {}

    public static final class Song {
        public final int number, channel;
        final int rate, samplesPerSector;
        int sectors;
        Song(int number, int channel, int coding) {
            this.number = number;
            this.channel = channel;
            int ch = (coding & 3) == 1 ? 2 : 1;
            this.rate = ((coding >> 2) & 3) == 1 ? 18900 : 37800;
            this.samplesPerSector = 18 * 28 * (((coding >> 4) & 3) == 1 ? 4 : 8) / ch;
        }
        public double seconds() { return (double) sectors * samplesPerSector / rate; }
    }

    /** One pass over the file's sectors. Empty when it has more channels than vgmstream accepts. */
    public static List<Song> read(Disc disc, int lba, int sectors, GameScanner.Progress prog) throws IOException {
        List<Song> songs = new ArrayList<>();
        int[] info = new int[128];
        Song[] current = new Song[128];
        byte[] buf = new byte[Disc.SECTOR * 64];
        for (int k = 0; k < sectors; k += 64) {
            if (prog != null && prog.cancelled()) throw new java.io.InterruptedIOException("Cancelled");
            int n = Math.min(64, sectors - k);
            disc.readSectors(lba + k, n, buf, 0);
            for (int i = 0; i < n; i++) {
                int o = i * Disc.SECTOR + 16;
                int file = buf[o] & 0xFF, chan = buf[o + 1] & 0xFF, sub = buf[o + 2] & 0xFF, coding = buf[o + 3] & 0xFF;
                if (chan == 0xFF) continue;                       // padding
                if (chan >= 128) return new ArrayList<>();
                if ((sub & 0x04) == 0 || (sub & 0x0A) != 0) continue; // not an audio sector
                int id = file << 24 | chan << 16 | coding;
                if (current[chan] == null || info[chan] != id) {
                    current[chan] = new Song(songs.size() + 1, chan, coding);
                    info[chan] = id;
                    songs.add(current[chan]);
                }
                current[chan].sectors++;
                if ((sub & 0x80) != 0) current[chan] = null;      // end of this song
            }
        }
        return songs;
    }
}
