import com.section9agent.vdr.engine.*;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class HostTest {
    static class Res extends FileResolver.DirResolver {
        Res(File d) { super(d); }
        @Override public ByteSource openDecodedPcm(String exactName) throws IOException {
            File out = File.createTempFile("vdr", ".pcm");
            out.deleteOnExit();
            long r = NativeLib.flacDecode(-1, new File(dir, exactName).getAbsolutePath(), -1, out.getAbsolutePath());
            if (r < 0) throw new IOException("flac decode error " + r);
            return ByteSource.ChannelSource.ofFile(out);
        }
        @Override public ChdFile openChd(String exactName) throws IOException {
            return NativeLib.openChd(-1, new File(dir, exactName).getAbsolutePath());
        }
    }

    static Disc open(String path) throws IOException {
        File f = new File(path);
        return ImageOpener.open(f.getName(), new Res(f.getParentFile()));
    }

    static List<Long> crcs(Disc d) throws IOException {
        List<Long> out = new ArrayList<>();
        for (Track t : d.audioTracks()) {
            Ripper.Range r = Ripper.range(d, t, Ripper.GapMode.APPEND);
            java.util.zip.CRC32 c = new java.util.zip.CRC32();
            byte[] buf = new byte[Disc.SECTOR * 50];
            for (int lba = r.start; lba < r.end; lba += 50) {
                int n = Math.min(50, r.end - lba);
                d.readSectors(lba, n, buf, 0);
                c.update(buf, 0, n * Disc.SECTOR);
            }
            out.add(c.getValue());
        }
        return out;
    }

    public static void main(String[] a) throws Exception {
        NativeLib.ensureLoaded();
        String D = a[0];
        String[] imgs = {"album.cue", "multi/multi.cue", "flacimg/album.cue", "ccd/disc.ccd", "toc/data.toc",
                "nrg/disc.nrg", "mds/disc.mds", "enh/enh.cue", "iso/data.iso", "album.bin"};
        List<Long> ref = null;
        for (String im : imgs) {
            Disc d = open(D + "/" + im);
            DiscIds ids = DiscIds.of(d);
            System.out.println("=== " + im);
            System.out.print(d);
            System.out.println("  MB " + ids.musicBrainz + "  toc " + ids.musicBrainzToc + "  cddb " + ids.cddbHex()
                    + "  AR " + ids.arTrackCount + "-" + Long.toHexString(ids.arId1) + "-" + Long.toHexString(ids.arId2));
            if (d.hasAudio()) {
                List<Long> c = crcs(d);
                StringBuilder sb = new StringBuilder("  CRC");
                for (long x : c) sb.append(String.format(" %08X", x));
                System.out.println(sb);
                if (ref == null) ref = c;
                else if (c.size() == ref.size()) System.out.println("  match reference: " + c.equals(ref));
            }
            d.close();
        }

        // Full rip of the reference image in every format
        Disc d = open(D + "/album.cue");
        List<Track> tr = d.audioTracks();
        List<Tags> tags = new ArrayList<>();
        Tags album = new Tags();
        album.album = "Virtual Test Disc";
        album.albumArtist = "Test Artist";
        album.artist = "Test Artist";
        album.date = "1986";
        album.genre = "Synthwave";
        File cov = new File(D, "cover.jpg");
        if (cov.exists()) { album.cover = java.nio.file.Files.readAllBytes(cov.toPath()); album.coverWidth = 600; album.coverHeight = 600; }
        for (Track t : tr) {
            Tags x = album.copy();
            x.title = t.title;
            x.trackNumber = t.number;
            x.trackTotal = tr.size();
            tags.add(x);
        }
        RipJob.Options o = new RipJob.Options();
        o.formats.add(AudioEncoder.Format.FLAC);
        o.formats.add(AudioEncoder.Format.MP3);
        o.formats.add(AudioEncoder.Format.WAV);
        RipJob job = new RipJob(d, tr, tags, album, o);
        AccurateRip.Report ar = AccurateRip.compute(d, null);
        job.accurateRip = ar;
        long t0 = System.currentTimeMillis();
        job.run(RipJob.dir(new File(D, "out")), new Ripper.Listener() {
            public void progress(long done, long total) { }
            public boolean cancelled() { return false; }
        });
        System.out.println("rip took " + (System.currentTimeMillis() - t0) + " ms");
        for (RipJob.TrackOutcome x : job.outcomes)
            System.out.println("  " + x.track + " " + x.file + " " + (x.result != null ? String.format("%08X", x.result.crc32) : x.error));

        // single file + prepend mode
        RipJob.Options o2 = new RipJob.Options();
        o2.formats.add(AudioEncoder.Format.FLAC);
        o2.singleFile = true;
        RipJob j2 = new RipJob(d, tr, tags, album, o2);
        j2.run(RipJob.dir(new File(D, "out_single")), null);
        RipJob.Options o3 = new RipJob.Options();
        o3.formats.add(AudioEncoder.Format.WAV);
        o3.gapMode = Ripper.GapMode.PREPEND;
        new RipJob(d, tr, tags, album, o3).run(RipJob.dir(new File(D, "out_prepend")), null);
        System.out.println("library entries: " + ImageOpener.libraryEntries(Arrays.asList(
                "a.cue", "a.bin", "b (Track 01).bin", "b (Track 02).bin", "b.cue", "c.iso", "d.chd", "e.ccd", "e.img", "e.sub", "notes.txt")));
    }
}
