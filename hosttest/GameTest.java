import com.section9agent.vdr.engine.*;
import com.section9agent.vdr.engine.game.*;

import java.io.File;
import java.io.FileOutputStream;

public class GameTest {
    public static void main(String[] a) throws Exception {
        String D = a[0];
        String[] imgs = {"ps1/Test Game.cue", "ps2/Test PS2 Game.iso", "dc/disc.gdi", "segacd/Test Sega CD.cue"};
        new File(D, "packs").mkdirs();
        for (String im : imgs) {
            File f = new File(D, im);
            Disc d = ImageOpener.open(f.getName(), new FileResolver.DirResolver(f.getParentFile()));
            GameScanner.Result r = GameScanner.scan(d, null);
            System.out.println("=== " + im + " -> " + r.system.label + " | " + r.title + " | " + r.serial + " | " + r.region
                    + " | raw=" + r.rawSectors + " | files scanned " + r.filesScanned);
            for (GameScanner.Item it : r.items)
                System.out.println("   [" + (it.selected ? "x" : " ") + "] " + it.kind + " " + it.category + " " + it.path + "  — " + it.describe());
            for (String n : r.notes) System.out.println("   note: " + n);
            File out = new File(D, "packs/" + GamePack.suggestedName(r, f.getName()));
            try (FileOutputStream os = new FileOutputStream(out)) {
                GamePack.write(d, r, f.getName(), "1.1.0", os, null);
            }
            System.out.println("   pack: " + out.getName() + " " + out.length() + " bytes");
            d.close();
        }
    }
}
