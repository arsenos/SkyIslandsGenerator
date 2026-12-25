import com.skyislands.cards.CardLook;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Pull #22, item 3: draws the card frames and mood ornaments as pixel art. Our own drawing, no Hytale art copied.
 * Run from the project folder (needs the compiled classes, for the mood and frame colours):
 *
 *   java -cp build/classes/java/main tools/card-art/MakeCardArt.java src/main/resources/Common/UI/Custom/Pages/SkyIslands
 *
 * Writes CardBig_MOOD.png (840x440), CardSmall_MOOD.png (460x110), CardOrnament_MOOD.png (64x64) and
 * CharFrame_FRAME.png (500x520). Frames are navy inside, with a mood-coloured band and a thin gold line, and
 * the corners are cut in steps. Straight edges are even, so they stretch; the corners are {@link #CORNER} px.
 */
public class MakeCardArt {

    static final int NAVY = 0xFF0D1322;
    static final int GOLD = 0xFFE2B65B;
    static final int CORNER = 10;     // cut size of each corner, inside the 12 px border used by the .ui files
    static final int BAND = 6;        // width of the mood-coloured band
    static final int INNER = 8;       // the gold line starts this far in

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : ".");
        out.mkdirs();
        for (CardLook.Mood m : CardLook.Mood.values()) {
            String n = m.name();
            write(new File(out, "CardBig_" + n + ".png"), frame(840, 440, 0xFF000000 | m.color, false));
            write(new File(out, "CardSmall_" + n + ".png"), frame(460, 110, 0xFF000000 | m.color, false));
            write(new File(out, "CardOrnament_" + n + ".png"), ornament(m));
        }
        for (CardLook.Frame f : CardLook.Frame.values()) {
            write(new File(out, "CharFrame_" + f.name() + ".png"), frame(500, 520, 0xFF000000 | f.color, true));
        }
        System.out.println("wrote " + (CardLook.Mood.values().length * 3 + CardLook.Frame.values().length) + " pictures to " + out.getPath());
    }

    /** A frame: transparent outside the cut corners, mood band, gold line, navy inside. rivets: the character frame. */
    static BufferedImage frame(int w, int h, int band, boolean rivets) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (cut(x, y, w, h, 0)) continue;             // outside the cut corners: see-through
                int d = Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y));
                int c = NAVY;
                if (d < BAND) c = band;
                else if (d >= INNER && d < INNER + 2 && !cut(x, y, w, h, INNER)) c = GOLD;
                else if (d < INNER) c = NAVY;
                if (rivets && d >= BAND && rivetAt(x, y, w, h)) c = GOLD;
                img.setRGB(x, y, c | 0xFF000000);
            }
        }
        // the navy interior is a little see-through, so the game shows through it
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int argb = img.getRGB(x, y);
            if ((argb & 0xFFFFFF) == (NAVY & 0xFFFFFF)) img.setRGB(x, y, (0xE8 << 24) | (NAVY & 0xFFFFFF));
        }
        return img;
    }

    /** True when the pixel sits in a cut corner, ring d (the corner's cut grows with d). */
    static boolean cut(int x, int y, int w, int h, int d) {
        int cs = CORNER + d;
        int lx = Math.min(x, w - 1 - x), ly = Math.min(y, h - 1 - y);
        return lx < cs && ly < cs && lx + ly < cs;
    }

    /** Four small gold dots near the corners of a character frame. */
    static boolean rivetAt(int x, int y, int w, int h) {
        int[][] spots = {{BAND + 14, BAND + 14}, {w - BAND - 15, BAND + 14}, {BAND + 14, h - BAND - 15}, {w - BAND - 15, h - BAND - 15}};
        for (int[] s : spots) if (Math.abs(x - s[0]) <= 1 && Math.abs(y - s[1]) <= 1) return true;
        return false;
    }

    /** A 16x16 pixel motif in the mood's colour, with a navy outline, scaled up 4 times. */
    static BufferedImage ornament(CardLook.Mood m) {
        boolean[][] on = new boolean[16][16];
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) on[y][x] = shape(m, x - 7.5, y - 7.5);
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        int col = 0xFF000000 | m.color;
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            int cx = x / 4, cy = y / 4;
            int c = 0;
            if (on[cy][cx]) {
                boolean edge = !at(on, cx - 1, cy) || !at(on, cx + 1, cy) || !at(on, cx, cy - 1) || !at(on, cx, cy + 1);
                c = edge ? NAVY : col;
            }
            img.setRGB(x, y, c);
        }
        return img;
    }

    static boolean at(boolean[][] g, int x, int y) {
        return x >= 0 && y >= 0 && x < 16 && y < 16 && g[y][x];
    }

    /** The motif of each mood, in a grid from -8 to 8. */
    static boolean shape(CardLook.Mood m, double x, double y) {
        double r = Math.hypot(x, y);
        switch (m) {
            case COZY: return r <= 5.5;                                             // sun-warm dot
            case SPOOKY: return r <= 6 && Math.hypot(x - 3, y) > 4.5;               // moon
            case WILD: return (Math.abs(x) < 1.5 || Math.abs(y) < 1.5 || Math.abs(Math.abs(x) - Math.abs(y)) < 1.5) && r <= 7; // spark
            case MYSTERIOUS: return Math.abs(x) + Math.abs(y) <= 6.5;              // diamond
            case CHEERFUL: return r <= 4 || (r <= 7 && (Math.abs(x) < 1 || Math.abs(y) < 1));  // sun with rays
            case DREAMY: return Math.hypot(x + 2, y + 1) <= 3.5 || Math.hypot(x - 2, y + 1) <= 3 || Math.hypot(x, y - 1) <= 3.5; // cloud
            case GRIM: return y >= -5 && y <= 6 && Math.abs(x) <= (y + 5) * 0.55;  // drop
            case PEACEFUL: return x * x / 12.0 + y * y / 50.0 <= 1;                 // leaf
            case LONELY: return r <= 2.5 || (r >= 5.5 && r <= 6.5);                 // one small light in a ring
            case FROSTY: return r <= 7 && (Math.abs(x) < 1 || Math.abs(y) < 1 || Math.abs(x - y) < 1 || Math.abs(x + y) < 1); // snowflake
            case REGAL: return (Math.abs(x) <= 6 && y >= 1 && y <= 4) || (Math.abs(x) <= 6 && y >= -2 && y < 1 && Math.abs(x) % 3 < 1.8); // crown
            case ROWDY: return (y >= -7 && y <= -5 && Math.abs(x) <= 4) || (y > -5 && y < 5 && Math.abs(x + 0.8 * y) <= 1.6) || (y >= 5 && y <= 7 && Math.abs(x) <= 4); // bolt, a Z shape
            default: return r <= 7 && r >= 5;                                       // NONE: a plain ring
        }
    }

    static void write(File f, BufferedImage img) throws Exception {
        ImageIO.write(img, "png", f);
    }
}
