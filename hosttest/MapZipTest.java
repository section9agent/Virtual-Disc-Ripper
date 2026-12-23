import com.section9agent.vdr.engine.*;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.zip.*;
/** Titles line up on a disc whose track 1 is data; zipped rips equal loose rips. Args: dir with ps1/Test Game.cue, scratch dir */
public class MapZipTest {
    static void check(boolean ok, String what) { System.out.println((ok ? "ok    " : "FAIL  ") + what); if (!ok) System.exit(1); }
    static Map<String, String> hash(Path root) throws Exception { Map<String, String> m = new TreeMap<>();
        for (Path p : (Iterable<Path>) Files.walk(root).filter(Files::isRegularFile)::iterator) m.put(root.relativize(p).toString(), sum(Files.readAllBytes(p))); return m; }
    static String sum(byte[] b) { CRC32 c = new CRC32(); c.update(b); return b.length + ":" + c.getValue(); }
    public static void main(String[] a) throws Exception {
        Disc d = ImageOpener.open("Test Game.cue", new FileResolver.DirResolver(new File(a[0], "ps1")));
        check(!d.tracks.get(0).audio && d.tracks.get(1).audio, "track 1 is data, track 2 is audio");
        AlbumInfo r = new AlbumInfo();
        for (String t : new String[]{"[data track]", "Opening"}) { AlbumInfo.TrackInfo i = new AlbumInfo.TrackInfo(); i.title = t; r.tracks.add(i); }
        check("Opening".equals(r.trackFor(d, d.tracks.get(1)).title), "disc track 2 gets release track 2");
        d.tracks.get(1).title = "From image";
        AlbumInfo im = AlbumInfo.fromImage(d);
        check("From image".equals(im.trackFor(d, d.tracks.get(1)).title), "titles from the image itself line up too");
        for (boolean single : new boolean[]{false, true}) {
            Path base = Paths.get(a[1], "zip" + single);
            Tags al = new Tags(); al.album = "A"; al.albumArtist = "B"; al.cover = new byte[]{1, 2, 3};
            Tags t = al.copy(); t.title = "Opening"; t.trackNumber = 2;
            RipJob.Options o = new RipJob.Options(); o.formats.addAll(Arrays.asList(AudioEncoder.Format.values())); o.singleFile = single; o.writeLog = false;
            new RipJob(d, d.audioTracks(), Collections.singletonList(t), al, o).run(RipJob.dir(base.resolve("loose").toFile()), null);
            ZipFolder z = new ZipFolder(RipJob.dir(base.toFile()), d.imageName, base.resolve("tmp").toFile());
            new RipJob(d, d.audioTracks(), Collections.singletonList(t), al, o).run(z, null); z.finish(); z.close();
            Map<String, String> loose = new TreeMap<>(), zipped = new TreeMap<>();
            for (Map.Entry<String, String> e : hash(base.resolve("loose")).entrySet()) loose.put(e.getKey().replace("Test Game/", ""), e.getValue());
            try (ZipFile zf = new ZipFile(base.resolve("Test Game.zip").toFile())) {
                for (ZipEntry e : Collections.list(zf.entries())) zipped.put(e.getName(), sum(zf.getInputStream(e).readAllBytes())); }
            if (!loose.equals(zipped)) System.out.println(loose + "\n" + zipped);
            check(loose.equals(zipped), "zip matches loose files: " + zipped.keySet());
        }
        ZipFolder c = new ZipFolder(RipJob.dir(new File(a[1])), "Gone.cue", new File(a[1], "tmp"));
        c.writeBytes("Gone/x.txt", "", new byte[9]); c.close();
        check(!new File(a[1], "Gone.zip").exists(), "cancelled zip is removed");
    }
}
