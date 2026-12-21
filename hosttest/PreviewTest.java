import com.section9agent.vdr.engine.*;
import com.section9agent.vdr.engine.game.*;

import java.io.*;
import java.nio.*;
import java.util.List;

public class PreviewTest {
    public static void main(String[] a) throws Exception {
        String D = a[0];
        File outDir = new File(D, "previews");
        outDir.mkdirs();
        for (String im : new String[]{"ps1/Test Game.cue", "dc/disc.gdi"}) {
            File f = new File(D, im);
            Disc d = ImageOpener.open(f.getName(), new FileResolver.DirResolver(f.getParentFile()));
            GameScanner.Result r = GameScanner.scan(d, null);
            System.out.println("=== " + im);
            for (GameScanner.Item it : r.items) {
                if (it.kind == GameScanner.Kind.CDDA) continue;
                List<GamePreview.Playable> ps;
                try { ps = GamePreview.prepare(d, it, new File("/tmp/vdrcache")); }
                catch (IOException e) { System.out.println("  " + it.path + ": " + e.getMessage()); continue; }
                for (GamePreview.Playable p : ps) {
                    try (Vgm v = Vgm.open(p.file.getAbsolutePath(), 0)) {
                        short[] buf = new short[4096 * v.channels];
                        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
                        long frames = 0; double sq = 0;
                        int n;
                        while ((n = v.fill(buf, 4096)) > 0) {
                            ByteBuffer bb = ByteBuffer.allocate(n * v.channels * 2).order(ByteOrder.LITTLE_ENDIAN);
                            for (int i = 0; i < n * v.channels; i++) { bb.putShort(buf[i]); sq += (double) buf[i] * buf[i]; }
                            pcm.write(bb.array());
                            frames += n;
                        }
                        double rms = Math.sqrt(sq / Math.max(1, frames * v.channels));
                        System.out.printf("  %-40s %s | %.2f s decoded, rms %.0f%n", p.label, v.describe(), frames / (double) v.sampleRate, rms);
                        String nm = p.file.getName().replaceAll("^[0-9a-f]+_", "") + ".wav";
                        try (FileOutputStream os = new FileOutputStream(new File(outDir, nm))) {
                            byte[] data = pcm.toByteArray();
                            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
                            h.put("RIFF".getBytes()).putInt(36 + data.length).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1)
                             .putShort((short) v.channels).putInt(v.sampleRate).putInt(v.sampleRate * v.channels * 2)
                             .putShort((short) (v.channels * 2)).putShort((short) 16).put("data".getBytes()).putInt(data.length);
                            os.write(h.array()); os.write(data);
                        }
                    } catch (IOException e) {
                        System.out.println("  " + p.label + ": " + e.getMessage());
                    }
                }
            }
            d.close();
        }
    }
}
