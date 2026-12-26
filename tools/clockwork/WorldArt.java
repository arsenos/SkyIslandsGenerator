import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * Pull #26: the pictures outside the menus, in the Clockwork look: animal eggs, the Island Licence, map markers, particles and
 * the stars, plus the little signs in the middle of a page's top gear. ClockworkArt runs this too.
 */
final class WorldArt {
    private static final Path COMMON = Path.of("src/main/resources/Common");

    /** 9 by 9: 1 lightest, 2 light, 3 the sign's color, 4 dark. Name, color, drawing. */
    static final String[][] SIGNS = {
            {"Home", "D9774A", "....3....,...333...,..33333..,.3333333.,333333333,.1111111.,.1221441.,.1221441.,.1111441."},
            {"Map", "4FD1D9", "222...222,211222112,211211112,213211312,211311132,211231112,212221122,222...222,........."},
            {"Market", "E8A92F", ".3131313.,.3131313.,313131313,313131313,.2.....2.,.2.121.2.,.2222222.,.2444442.,.2444442."},
            {"Card", "A98BFF", "222222222,211111112,213331112,213331442,213331112,211111442,214444112,211111112,222222222"},
            {"Help", "4FD1D9", "..2222...,.22..22..,.....22..,....22...,...22....,...22....,.........,...22....,...22...."},
            {"Commands", "FFE39A", ".........,22.......,.22......,..22.....,...22....,..22.....,.22......,22...2222,.....2222"},
            {"Rules", "A98BFF", "333...333,311333113,311131113,314131413,311131113,314131413,311131113,333333333,....4...."},
            {"Star", "E8A92F", "....2....,....2....,...212...,222111222,.2111112.,..21112..,..21212..,.22...22.,.2.....2."},
            {"Stats", "4CD964", ".......33,.......33,....33.33,....33.33,....33.33,.22.33.33,.22.33.33,.22.33.33,444444444"},
            {"Log", "E8A92F", "3.2222222,.........,3.2222222,.........,3.2222222,.........,3.2222222,.........,3.2222222"},
            {"Chest", "D9774A", ".3333333.,333333333,333333333,444424444,333222333,333222333,333323333,333333333,........."},
            {"Settings", "4FD1D9", "...2.....,444244444,...2.....,......2..,444444244,......2..,..2......,442444444,..2......"},
            {"Language", "4FD1D9", ".2222222.,222222222,224242422,222222222,.2222222.,..22.....,..2......,.........,........."},
            {"Island", "4CD964", "...3.....,..333..3.,...4..333,333333333,444444444,.4444444.,..44444..,...444...,....4...."},
            {"Gate", "A98BFF", "..33333..,.3222223.,322111223,321111123,321111123,321111123,321111123,321111123,333111333"}};

    private static final int[] AMBER = {0xFFF0D0, 0xFFB866, 0xF07A1E, 0x7A3208}, PINK = {0xFFE6F4, 0xFF9CCF, 0xE84FA0, 0x7A1D56},
            BLUE = {0xE8F4FF, 0x9CCBFF, 0x3F8CF0, 0x16407E};

    static void draw() throws IOException {
        signs();
        egg("Chicken", 0xFBF1D3, 0xD63A2E, ClockworkArt.C_RED);
        egg("Cow", 0xF2EDE3, 0x3A302B, ClockworkArt.C_TEAL);
        egg("Goat", 0xCFC0A7, 0x7A5A3A, ClockworkArt.C_GREEN);
        egg("Horse", 0x99623A, 0x4A2A18, AMBER);
        egg("Pig", 0xF8B7B2, 0xDE7681, PINK);
        egg("Rabbit", 0xBFA688, 0xF2E6D4, ClockworkArt.C_PURPLE);
        egg("Sheep", 0xF6F4EC, 0xC3C6D6, BLUE);
        licence();
        markers();
        particles();
        stars();
    }

    private static void save(ClockworkArt.Pix p, String path, int k) throws IOException {
        Path to = COMMON.resolve(path + ".png");
        Files.createDirectories(to.getParent());
        ImageIO.write(p.scale(k), "png", to.toFile());
        ClockworkArt.count++;
    }

    /** The small round plate in the middle of a page's top gear: 44 by 44 on the screen. */
    private static void signs() throws IOException {
        String pages = "UI/Custom/Pages/SkyIslands/Sign";
        for (String[] s : SIGNS) save(seal(22, color(s[1]), s[2]), pages + s[0] + "@2x", 4);
        for (String[] n : ClockworkArt.NOTICES) save(seal(22, color(n[1]), n[2]), pages + n[0] + "@2x", 4);
    }

    private static int color(String hex) {
        return Integer.parseInt(hex, 16);
    }

    static ClockworkArt.Pix seal(int size, int mood, String sign) {
        ClockworkArt.Pix p = new ClockworkArt.Pix(size, size);
        double r = size / 2.0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            double dx = x + 0.5 - r, dy = y + 0.5 - r, d = Math.hypot(dx, dy);
            if (d > r) continue;
            boolean lit = dx + dy < 0;
            p.set(x, y, d > r - 1 ? ClockworkArt.SHADOW : d > r - 2 ? lit ? ClockworkArt.GOLD_LIGHT : ClockworkArt.GOLD : d > r - 3
                    ? lit ? ClockworkArt.GOLD : ClockworkArt.GOLD_DARK : ClockworkArt.mix(ClockworkArt.NAVY, mood, 0.10));
        }
        sign(p, mood, sign);
        return p;
    }

    private static void sign(ClockworkArt.Pix p, int mood, String sign) {
        int[] k = {0, ClockworkArt.mix(mood, 0xFFFFFF, 0.8), ClockworkArt.mix(mood, 0xFFFFFF, 0.4), mood, ClockworkArt.mix(mood, ClockworkArt.SHADOW, 0.5)};
        String[] rows = sign.split(",");
        int at = (p.w - 9) / 2;
        for (int y = 0; y < 9; y++) for (int x = 0; x < 9; x++) if (rows[y].charAt(x) != '.') p.set(at + x, at + y, k[rows[y].charAt(x) - '0']);
    }

    // ---------------------------------------------------------------- items

    private static double eggHalf(double y) {   // half the width of the egg, from its tip (0) to its bottom (1)
        if (y <= 0 || y >= 1) return 0;
        return Math.sqrt(Math.sin(Math.PI * Math.pow(y, 1.16)) * 1.02) * (0.9 + 0.1 * y);
    }

    private static void egg(String name, int base, int spot, int[] gem) throws IOException {
        ClockworkArt.Pix p = new ClockworkArt.Pix(32, 32);
        Random r = new Random(name.hashCode());
        double[][] spots = new double[9][];
        for (int i = 0; i < 9; i++) spots[i] = new double[]{7 + r.nextInt(19), 4 + i * 2.9 + r.nextInt(2), 1.4 + r.nextDouble() * 1.5};
        int top = 2, high = 28;
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
            double h = eggHalf((y + 0.5 - top) / high) * 11.4, dx = x + 0.5 - 16;
            if (Math.abs(dx) > h) continue;
            int c = base;
            for (double[] s : spots) if (Math.abs(x + 0.5 - s[0]) + Math.abs(y + 0.5 - s[1]) < s[2] * 1.5) c = spot;
            double light = -dx / 11.4 * 0.5 - (y - 15) / 15.0 * 0.5;
            if (light > 0.42) c = ClockworkArt.mix(c, 0xFFFFFF, 0.45);
            else if (light > 0.2) c = ClockworkArt.mix(c, 0xFFFFFF, 0.18);
            else if (light < -0.42) c = ClockworkArt.mix(c, 0x2A1838, 0.42);
            else if (light < -0.2) c = ClockworkArt.mix(c, 0x2A1838, 0.2);
            int bend = (int) Math.round(1.8 - dx * dx / 70), at = y - 15 - bend;   // the band goes around the egg
            if (at >= -1 && at <= 5) c = at == -1 || at == 5 ? ClockworkArt.SHADOW : at == 0 ? ClockworkArt.GOLD_LIGHT : at == 4 ? ClockworkArt.GOLD_DARK
                    : light < -0.25 ? ClockworkArt.mix(ClockworkArt.GOLD, ClockworkArt.GOLD_DARK, 0.45) : ClockworkArt.GOLD;
            p.set(x, y, c);
        }
        boolean[] in = new boolean[32 * 32];
        for (int i = 0; i < in.length; i++) in[i] = p.a[i] != 0;
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {   // one dark line all around
            if (!in[y * 32 + x] && (x > 0 && in[y * 32 + x - 1] || x < 31 && in[y * 32 + x + 1] || y > 0 && in[y * 32 - 32 + x] || y < 31 && in[y * 32 + 32 + x])) p.set(x, y, ClockworkArt.SHADOW);
        }
        for (int x : new int[]{7, 24}) {   // two rivets
            p.set(x, 18, ClockworkArt.GOLD_DARK);
            p.set(x, 17, ClockworkArt.GOLD_LIGHT);
        }
        for (int y = -5; y <= 5; y++) for (int x = -5; x <= 5; x++) {   // the gem, cut like a crystal
            int d = Math.abs(x) + Math.abs(y);
            if (d <= 5) p.set(16 + x, 19 + y, d == 5 ? ClockworkArt.SHADOW : d == 4 ? ClockworkArt.GOLD_LIGHT : x + y < -1 ? gem[0] : x < 0 ? gem[1] : y < 1 ? gem[2] : gem[3]);
        }
        save(p, "Icons/ItemsGenerated/SkyIslands_Egg_" + name, 2);

        // the model's picture: the old egg on the left; the band and the gem, two new boxes, on the right
        ClockworkArt.Pix t = new ClockworkArt.Pix(64, 32);
        BufferedImage old = ImageIO.read(Path.of("tools/clockwork/base/Egg_" + name + ".png").toFile());
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) if (old.getRGB(x, y) >>> 24 > 0) t.set(x, y, old.getRGB(x, y) & 0xFFFFFF);
        t.rect(32, 0, 11, 1, ClockworkArt.GOLD_LIGHT);
        t.rect(32, 1, 11, 1, ClockworkArt.GOLD);
        for (int x : new int[]{33, 41}) t.set(x, 1, ClockworkArt.GOLD_DARK);
        for (int y = 0; y < 11; y++) for (int x = 0; x < 11; x++) t.set(32 + x, 4 + y, x == 0 || y == 0 || x == 10 || y == 10 ? ClockworkArt.GOLD_LIGHT : ClockworkArt.GOLD);
        int[][] g = {{0, 1, 1, 0}, {1, 1, 2, 2}, {1, 2, 2, 3}, {0, 2, 3, 0}};
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) t.set(48 + x, y, (x == 0 || x == 3) && (y == 0 || y == 3) ? ClockworkArt.GOLD : gem[g[y][x]]);
        t.rect(48, 8, 4, 4, gem[2]);
        save(t, "Items/SkyIslands/Egg/Egg_" + name, 1);
    }

    private static final int PAPER = 0xF3DFB4, PAPER_LIGHT = 0xFFF3D0, PAPER_DARK = 0xCFAE75, INK = 0x7A5B36;

    /** Paper with a gold frame and a drawing of an island on it. */
    private static ClockworkArt.Pix paper(int w, int h, boolean corners) {
        ClockworkArt.Pix p = new ClockworkArt.Pix(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int d = Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y));
            boolean lit = x == d || y == d;
            p.set(x, y, d == 0 ? lit ? ClockworkArt.GOLD_LIGHT : ClockworkArt.GOLD : d == 1 ? lit ? ClockworkArt.GOLD : ClockworkArt.GOLD_DARK
                    : d == 2 ? lit ? PAPER_DARK : PAPER_LIGHT : PAPER);
        }
        if (corners) for (int y : new int[]{0, h - 3}) for (int x : new int[]{0, w - 3}) {
            p.rect(x, y, 3, 3, 0xC4703A);
            p.set(x + 1, y + 1, 0xF2B07A);
        }
        String[] isle = "...33....,..3333.3.,.222222..,222222222,.1111111.,..11111..,...111...,....1....".split(",");
        int[] c = {0, 0x8B6A8E, 0x4FA84A, 0x2F7A3C};
        for (int y = 0; y < isle.length; y++) for (int x = 0; x < 9; x++) if (isle[y].charAt(x) != '.') p.set((w - 9) / 2 + x, 4 + y, c[isle[y].charAt(x) - '0']);
        for (int y = 14; y < h - 4; y += 2) for (int x = 4; x < (y % 4 == 0 ? w - 5 : w - 7); x++) if (x % 5 != 1) p.set(x, y, INK);
        return p;
    }

    private static void licence() throws IOException {
        ClockworkArt.Pix icon = new ClockworkArt.Pix(32, 32), sheet = paper(22, 27, true);
        icon.rect(3, 1, 24, 29, ClockworkArt.SHADOW);
        icon.put(sheet, 4, 2);
        ClockworkArt.Pix gear = ClockworkArt.gear(new ClockworkArt.Gear(16, 8, 7.6, 5.4, 4.4, 4.4, 4, 2), 0, ClockworkArt.M_GOLD, ClockworkArt.C_PURPLE);
        icon.put(gear, 15, 15);
        save(icon, "Icons/ItemsGenerated/SkyIslands_Island_Licence", 2);

        ClockworkArt.Pix t = new ClockworkArt.Pix(64, 32);
        t.put(paper(16, 20, false), 0, 0);
        t.rect(20, 0, 16, 20, ClockworkArt.GOLD);
        t.rect(20, 0, 1, 20, ClockworkArt.GOLD_LIGHT);
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {   // the seal: a square gear with a purple crystal
            boolean tooth = (x == 0 || x == 7) && y % 3 != 1 || (y == 0 || y == 7) && x % 3 != 1;
            boolean gem = x > 2 && x < 5 && y > 2 && y < 5;
            t.set(40 + x, y, gem ? x + y < 7 ? 0xA98BFF : ClockworkArt.PURPLE : tooth ? ClockworkArt.GOLD_DARK : x == 1 || y == 1 ? ClockworkArt.GOLD_LIGHT : ClockworkArt.GOLD);
        }
        t.rect(50, 0, 8, 8, ClockworkArt.GOLD_DARK);
        t.rect(50, 0, 8, 1, ClockworkArt.GOLD);
        save(t, "Items/SkyIslands/Licence/Licence_Texture", 1);
    }

    // ---------------------------------------------------------------- map, effects, sky

    /** On the world map and the compass, 64 by 64 like Hytale's own markers. */
    private static void markers() throws IOException {
        String[][] m = {{"Lobby", "Star", "A98BFF"}, {"Market", "Market", "E8A92F"}, {"Gate", "Gate", "4FD1D9"}, {"Home", "Home", "4CD964"}};
        for (String[] k : m) for (String[] s : SIGNS) if (s[0].equals(k[1])) {
            save(ClockworkArt.medallion(32, color(k[2]), s[2]), "UI/WorldMap/MapMarkers/SkyIslands_" + k[0], 2);
        }
    }

    private static void particles() throws IOException {
        String to = "Particles/Textures/SkyIslands/";
        // eight teeth and eight spokes: an eighth of a turn looks the same, so two overlapping sends never show twice
        ClockworkArt.Gear g = new ClockworkArt.Gear(32, 8, 15.4, 11.8, 8.6, 5, 8, 1.6);
        save(ClockworkArt.gear(g, 0, ClockworkArt.M_GOLD, ClockworkArt.C_PURPLE), to + "Gear", 2);
        save(ClockworkArt.gear(g, 0, ClockworkArt.M_COPPER, ClockworkArt.C_TEAL), to + "GearCopper", 2);
        ClockworkArt.Pix s = new ClockworkArt.Pix(8, 8);
        String[] spark = "...33...,...22...,..2112..,32111123,32111123,..2112..,...22...,...33...".split(",");
        int[] c = {0, 0xFFFFFF, 0xF2F2F2, 0xC8C8C8};   // white: each effect gives it its own color
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) if (spark[y].charAt(x) != '.') s.set(x, y, c[spark[y].charAt(x) - '0']);
        save(s, to + "Spark", 4);
        glow(to + "PortalGlow", 64, ClockworkArt.PURPLE, 0xC9B2FF);
        glow(to + "PortalMote", 32, ClockworkArt.TEAL, 0xF0FFFF);
    }

    private static void glow(String path, int size, int edge, int middle) throws IOException {
        BufferedImage b = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        double r = size / 2.0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            double in = Math.max(0, 1 - Math.hypot(x + 0.5 - r, y + 0.5 - r) / r);
            b.setRGB(x, y, (int) Math.round(255 * in * in * (3 - 2 * in)) << 24 | ClockworkArt.mix(edge, middle, in * in * in));
        }
        ImageIO.write(b, "png", COMMON.resolve(path + ".png").toFile());
        ClockworkArt.count++;
    }

    /** The night sky: a round dome seen from below like Hytale's own Sky/Stars.png, 2048 by 2048, dark and not see-through. */
    private static void stars() throws IOException {
        int n = 2048, cell = 8;
        BufferedImage b = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < n; y += cell) for (int x = 0; x < n; x += cell) {
            double u = x / 260.0, v = y / 260.0, f = noise(u, v) * 0.55 + noise(u * 2.1 + 9, v * 2.1) * 0.3 + noise(u * 4.3, v * 4.3 + 5) * 0.15;
            double milky = Math.exp(-Math.pow((x * 0.6 - y * 0.8 + 260 + 190 * noise(u * 0.7, 3)) / 330, 2));
            double k = Math.floor(Math.max(0, Math.min(1, (f - 0.38) * 1.5 * (0.35 + milky))) * 12) / 12;
            int c = ClockworkArt.mix(0x04031A, noise(u * 0.8 + 30, v * 0.8) > 0.62 ? 0x123A5E : 0x3A1F78, k);
            for (int j = 0; j < cell; j++) for (int i = 0; i < cell; i++) b.setRGB(x + i, y + j, c);
        }
        Random r = new Random(26);
        int[] tint = {0xFFFFFF, 0xFFFFFF, 0xDCD6FF, 0xDCD6FF, 0xFFE39A, 0x9CF1F3, 0xC3A8FF};
        for (int i = 0; i < 3400; i++) {
            int x = 8 + r.nextInt(n - 16), y = 8 + r.nextInt(n - 16), c = tint[r.nextInt(tint.length)];
            int kind = i < 60 ? 3 : i < 420 ? 2 : i < 1500 ? 1 : 0;
            double lit = kind == 0 ? 0.35 + r.nextDouble() * 0.35 : 0.75 + r.nextDouble() * 0.25;
            int size = kind == 0 ? 1 : 2;
            box(b, x, y, size, ClockworkArt.mix(0x04031A, c, lit));
            if (kind >= 2) for (int[] d : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                box(b, x + d[0] * 2, y + d[1] * 2, 2, ClockworkArt.mix(0x04031A, c, 0.5));
                if (kind == 3) box(b, x + d[0] * 4, y + d[1] * 4, 2, ClockworkArt.mix(0x04031A, c, 0.25));
            }
        }
        Path to = COMMON.resolve("Sky/SkyIslands/Stars.png");
        Files.createDirectories(to.getParent());
        ImageIO.write(b, "png", to.toFile());
        ClockworkArt.count++;
    }

    private static void box(BufferedImage b, int x, int y, int size, int c) {
        for (int j = 0; j < size; j++) for (int i = 0; i < size; i++) b.setRGB(x + i, y + j, c);
    }

    private static double noise(double x, double y) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        double u = x - i, v = y - j;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        return (hash(i, j) * (1 - u) + hash(i + 1, j) * u) * (1 - v) + (hash(i, j + 1) * (1 - u) + hash(i + 1, j + 1) * u) * v;
    }

    private static double hash(int i, int j) {
        int h = i * 374761393 + j * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535.0;
    }
}
