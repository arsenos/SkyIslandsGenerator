import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;

/**
 * Pull #36: the fixed pieces of the lobby boards, from the Clockwork colors: the frame and the small number gear (put together with
 * the texts by lobby/BoardArt while the server starts) and the three gears on top. Run it in the repo after a change.
 */
public class BoardPieces {
    public static void main(String[] a) throws IOException {
        File boards = new File("src/main/resources/boards"), models = new File("src/main/resources/Common/NPC/SkyIslands/Board");
        boards.mkdirs();
        models.mkdirs();
        ClockworkArt.Pix f = ClockworkArt.frame(200, 160, 0x123456, ClockworkArt.M_GOLD, ClockworkArt.M_COPPER, true);
        for (int y = 0; y < f.h; y++) for (int x = 0; x < f.w; x++) {   // only the metal: the inside is drawn later
            int dx = Math.min(x, f.w - 1 - x), dy = Math.min(y, f.h - 1 - y);
            if (Math.min(dx, dy) >= 7 && !(dx < 13 && dy < 13)) f.clear(x, y);
        }
        ImageIO.write(f.scale(1), "png", new File(boards, "frame.png"));

        ClockworkArt.Pix b = new ClockworkArt.Pix(15, 15);
        int[] m = ClockworkArt.M_GOLD;
        for (int j = 0; j < 15; j++) for (int i = 0; i < 15; i++) {
            double dx = i - 7, dy = j - 7, d = Math.hypot(dx, dy);
            boolean tooth = Math.abs(dx) <= 1 || Math.abs(dy) <= 1 || Math.abs(Math.abs(dx) - Math.abs(dy)) <= 1;
            if (d > 7.4 || d > 6.1 && !tooth) continue;
            b.set(i, j, d > 5 ? dx + dy < 0 ? m[0] : m[1] : d > 4.6 ? m[2] : 0x33258A);
        }
        ImageIO.write(b.scale(1), "png", new File(boards, "badge.png"));

        ClockworkArt.Gear g = new ClockworkArt.Gear(44, 12, 21.4, 16.8, 11.6, 6.6, 4, 3.4);
        for (boolean teal : new boolean[]{true, false}) {   // a model's picture has sides of 32, 64, 96...
            ClockworkArt.Pix p = new ClockworkArt.Pix(96, 64);
            p.put(ClockworkArt.gear(g, 0, ClockworkArt.M_GOLD, teal ? ClockworkArt.C_TEAL : ClockworkArt.C_PURPLE), 0, 0);
            p.put(ClockworkArt.gear(g, 0, ClockworkArt.M_COPPER, ClockworkArt.C_GOLD), 48, 0);
            ImageIO.write(p.scale(1), "png", new File(models, teal ? "Gears_Teal.png" : "Gears_Purple.png"));
        }
    }
}
