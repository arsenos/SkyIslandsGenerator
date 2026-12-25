import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Pull #27: the balloons, the flying boat and the whale's gondola in the Clockwork look. Paints brass, rivets, crystals and
 * the gear over the pictures in {@code tools/clockwork/base}, and gives each model a real gear on its front (put in once:
 * a model that has its gear is left alone). On the balloon and the boat it turns, one turn in 8 seconds. Since Pull #30 the balloon has one
 * on each of its four sides.
 */
final class VehicleArt {
    private static final String DIR = "src/main/resources/Common/NPC/SkyIslands/";
    private static final int GOLD = 0xD9A441, LIGHT = 0xF6E3A8, DARK = 0x7A5520, COPPER = 0xC4703A, COPPER_L = 0xE59A63, COPPER_D = 0x6E3A1E,
            TEAL = 0x4FD1D9, NIGHT = 0x12133C, ROW = 0x1B1B52, VIOLET = 0x33258A, PURPLE = 0x7A4FE0;

    static void draw() throws IOException {
        for (String c : new String[]{"", "_Blue", "_Green", "_Purple", "_Rainbow", "_Sunset"}) balloon("Sky_Balloon" + c + "_Texture");
        boat();
        gondola();
        gears(DIR + "Balloon/Sky_Balloon.blockymodel", "Balloon", 162, 65.2, true, 176, 208);
        sides(DIR + "Balloon/Sky_Balloon.blockymodel", "Balloon", 162, 65.2, 176, 208);
        gears(DIR + "Boat/Sky_Boat.blockymodel", "Boat", 14, 54.7, false, 64, 200);
        gears(DIR + "Gondola/Gondola.blockymodel", "Gondola", 2.4, 16.8, false, 64, 72);
        rails(DIR + "Boat/Sky_Boat.blockymodel");
        turn(DIR + "Balloon/Idle.blockyanim");
        turn(DIR + "Boat/Idle.blockyanim");
    }

    // ------------------------------------------------------------------ pictures

    private static BufferedImage base(String name) throws IOException {
        return ImageIO.read(new File("tools/clockwork/base/" + name + ".png"));
    }

    private static void save(BufferedImage b, String to) throws IOException {
        ImageIO.write(b, "png", new File(DIR + to + ".png"));
        ClockworkArt.count++;
    }

    private static void px(BufferedImage b, int x, int y, int c) {
        if (x >= 0 && y >= 0 && x < b.getWidth() && y < b.getHeight()) b.setRGB(x, y, 0xFF000000 | c);
    }

    private static void rect(BufferedImage b, int x, int y, int w, int h, int c) {
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) px(b, x + i, y + j, c);
    }

    /** A metal band: light line on top, dark line below, a rivet every {@code step}. */
    private static void band(BufferedImage b, int x, int y, int w, int h, int face, int light, int dark, int step) {
        rect(b, x, y, w, h, face);
        rect(b, x, y, w, 1, light);
        if (h > 2) rect(b, x, y + h - 1, w, 1, dark);
        if (h > 4) for (int i = step / 2; i < w; i += step) {
            rect(b, x + i, y + h / 2 - 1, 2, 2, light);
            px(b, x + i + 1, y + h / 2, dark);
        }
    }

    /** Metal for thin beams, whose faces all start in the corner of their field: light edge, rivets, darker below. */
    private static void beams(BufferedImage b, int x, int y, int w, int h, int face, int light, int dark) {
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int c = j == 0 || i == 0 ? light : (j + i / 3) % 9 == 5 ? ClockworkArt.mix(face, light, 0.25) : face;
                if (j % 12 == 11 || i % 24 == 23) c = dark;
                px(b, x + i, y + j, c);
            }
        }
        for (int j = 3; j < h; j += 12) for (int i = 6; i < w; i += 12) {
            px(b, x + i, y + j, light);
            px(b, x + i + 1, y + j, light);
            px(b, x + i, y + j + 1, dark);
            px(b, x + i + 1, y + j + 1, dark);
        }
    }

    /** A glowing crystal for lanterns and the burner's fire: light in the middle, facets around it. */
    private static void crystal(BufferedImage b, int x, int y, int w, int h) {
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int k = (i + j) % 8 < 4 ? TEAL : 0x8DEBF0;
                if ((i * 3 + j * 5) % 11 == 0) k = 0xE9FFFF;
                px(b, x + i, y + j, k);
            }
        }
    }

    private static void balloon(String name) throws IOException {
        BufferedImage b = base(name);
        band(b, 0, 176, 48, 6, COPPER, COPPER_L, COPPER_D, 8);                 // basket walls
        beams(b, 96, 176, 64, 64, GOLD, LIGHT, DARK);                          // rims, posts and the bars of the burner
        beams(b, 176, 176, 16, 8, COPPER, COPPER_L, COPPER_D);                 // burner
        rect(b, 176, 184, 16, 4, COPPER_D);
        crystal(b, 208, 176, 16, 16);                                          // lanterns and fire
        band(b, 0, 11, 48, 5, GOLD, LIGHT, DARK, 8);                           // the ring at the balloon's mouth
        band(b, 0, 92, 128, 3, GOLD, LIGHT, DARK, 8);                          // two bands around its middle
        band(b, 0, 113, 128, 7, GOLD, LIGHT, DARK, 8);
        band(b, 0, 164, 72, 2, GOLD, LIGHT, DARK, 8);                          // and one near its top
        gearFields(b, 176, 208);
        save(b, "Balloon/" + name);
    }

    /** The two pictures of a gear made of boxes: a bar with a gold tooth at each end, and a riveted copper plate. */
    private static void gearFields(BufferedImage b, int x, int y) {
        rect(b, x, y, 80, 48, COPPER_D);
        // bars, 64 by 12: teeth 10 long
        rect(b, x, y, 64, 12, COPPER);
        for (int end : new int[]{0, 53}) {
            rect(b, x + end, y, 11, 12, GOLD);
            rect(b, x + end, y, 11, 1, LIGHT);
            rect(b, x + end + (end == 0 ? 0 : 10), y, 1, 12, LIGHT);
            rect(b, x + end, y + 11, 11, 1, DARK);
        }
        // plate, 36 by 36, below the bars
        int py = y + 12;
        rect(b, x, py, 36, 36, COPPER);
        rect(b, x, py, 36, 1, COPPER_L);
        rect(b, x, py, 1, 36, COPPER_L);
        rect(b, x, py + 35, 36, 1, COPPER_D);
        rect(b, x + 35, py, 1, 36, COPPER_D);
        for (int j = 0; j < 36; j++) for (int i = 0; i < 36; i++) {
            double d = Math.hypot(i - 17.5, j - 17.5);
            if (d > 12 && d < 14.5) px(b, x + i, py + j, d < 13 ? LIGHT : GOLD);
        }
        // hub, 14 by 14: a purple crystal in a gold ring
        for (int j = 0; j < 14; j++) for (int i = 0; i < 14; i++) {
            boolean edge = i < 2 || j < 2 || i > 11 || j > 11;
            px(b, x + 40 + i, py + j, edge ? i < 2 || j < 2 ? LIGHT : DARK : i + j < 11 ? 0xC9B2FF : i > j ? PURPLE : 0x5A34B8);
        }
    }

    private static void boat() throws IOException {
        BufferedImage b = base("Sky_Boat_Texture");
        // hull: every plank row of the hull starts in this corner, so a gold edge here runs along the whole boat
        band(b, 128, 0, 128, 3, GOLD, LIGHT, DARK, 8);
        for (int i = 4; i < 128; i += 10) {
            rect(b, 128 + i, 4, 2, 2, LIGHT);
            px(b, 129 + i, 5, DARK);
        }
        beams(b, 128, 128, 64, 64, GOLD, LIGHT, DARK);                         // rails
        crystal(b, 192, 128, 64, 64);                                          // lanterns
        for (int j = 0; j < 64; j++) for (int i = 0; i < 64; i++) px(b, 128 + i, 192 + j, i < 1 || j < 1 || j == 7 || i == 11 ? GOLD : VIOLET);   // flag
        // sail, 50 by 64: night blue with a gold edge, small stars and a gear
        rect(b, 0, 128, 128, 128, ROW);
        for (int j = 0; j < 64; j++) {
            for (int i = 0; i < 50; i++) {
                boolean edge = i < 2 || j < 2 || i > 47 || j > 61;
                int cloth = ClockworkArt.mix(ROW, VIOLET, 0.25 + 0.5 * j / 64 + (i % 10 < 1 ? -0.2 : 0));
                px(b, i, 128 + j, edge ? i < 1 || j < 1 ? LIGHT : GOLD : cloth);
            }
        }
        java.util.Random r = new java.util.Random(27);
        for (int k = 0; k < 26; k++) px(b, 4 + r.nextInt(42), 132 + r.nextInt(56), k % 3 == 0 ? LIGHT : 0xB9B2E8);
        ClockworkArt.Gear g = new ClockworkArt.Gear(36, 10, 17.4, 13.6, 10, 5.4, 5, 2.6);
        ClockworkArt.Pix p = ClockworkArt.gear(g, 0.3, ClockworkArt.M_GOLD, ClockworkArt.C_PURPLE);
        for (int j = 0; j < 36; j++) for (int i = 0; i < 36; i++) if (p.a[j * p.w + i] >>> 24 > 127) px(b, 7 + i, 142 + j, p.a[j * p.w + i] & 0xFFFFFF);
        // the small gear on the bow uses a corner of the sail's field that no part of the sail reaches
        smallGear(b, 64, 200);
        // the two long rails have fields of their own: they are longer than the old one, and showed the flag and a lantern
        beams(b, 0, 220, 128, 12, GOLD, LIGHT, DARK);
        beams(b, 52, 128, 8, 90, GOLD, LIGHT, DARK);
        save(b, "Boat/Sky_Boat_Texture");
    }

    private static void gondola() throws IOException {
        BufferedImage b = base("Gondola_Texture");
        // deck: the planks stay, with a gold frame around them
        for (int i = 0; i < 32; i++) {
            for (int t = 0; t < 2; t++) {
                px(b, i, t, t == 0 ? LIGHT : GOLD);
                px(b, i, 31 - t, t == 0 ? DARK : GOLD);
                px(b, t, i, t == 0 ? LIGHT : GOLD);
                px(b, 31 - t, i, t == 0 ? DARK : GOLD);
            }
        }
        beams(b, 0, 64, 40, 40, GOLD, LIGHT, DARK);                            // rails, posts and beams
        smallGear(b, 64, 72);
        save(b, "Gondola/Gondola_Texture");
    }

    /** The gear's pictures for the small ones: bar 18 by 4, plate 10 by 10, hub 4 by 4. */
    private static void smallGear(BufferedImage b, int x, int y) {
        rect(b, x, y, 18, 4, COPPER);
        for (int end : new int[]{0, 14}) {
            rect(b, x + end, y, 4, 4, GOLD);
            rect(b, x + end, y, 4, 1, LIGHT);
        }
        rect(b, x, y + 4, 10, 10, COPPER);
        rect(b, x, y + 4, 10, 1, COPPER_L);
        rect(b, x + 1, y + 6, 8, 1, GOLD);
        rect(b, x + 1, y + 11, 8, 1, GOLD);
        rect(b, x + 10, y + 4, 4, 4, PURPLE);
        rect(b, x + 10, y + 4, 2, 2, 0xC9B2FF);
    }

    // ------------------------------------------------------------------ models

    /**
     * Adds a gear to the front of a model: four bars crossed at 45 degrees (eight teeth), two plates (a round body) and a
     * crystal. Big ones get a second gear at the back.
     */
    private static void gears(String file, String parent, double y, double z, boolean big, int u, int v) throws IOException {
        Path f = Path.of(file);
        String s = Files.readString(f);
        if (s.contains("\"Gear_Front\"")) return;
        StringBuilder add = new StringBuilder();
        add.append(gear("Gear_Front", 9000, y, z, big, u, v));
        if (big) add.append(gear("Gear_Back", 9020, y, -z, true, u, v));
        put(f, s, parent, add.toString());
    }

    /** Pull #30 (Sam): the same gear on the left and the right side. A part turned a quarter holds each of them, so the gear itself turns like the front one. */
    private static void sides(String file, String parent, double y, double x, int u, int v) throws IOException {
        Path f = Path.of(file);
        String s = Files.readString(f);
        if (s.contains("\"Gear_Left\"")) return;
        put(f, s, parent, holder("Gear_Left", 9040, -x, y, -90, u, v) + holder("Gear_Right", 9060, x, y, 90, u, v));
    }

    private static String holder(String name, int id, double x, double y, double degrees, int u, int v) {
        String g = gear(name, id + 1, 0, 0, true, u, v);
        return String.format(Locale.ROOT, "{\"id\":\"%d\",\"name\":\"%s_Side\",\"position\":{\"x\":%.1f,\"y\":%.1f,\"z\":0},\"orientation\":{\"x\":0,\"y\":%.6f,\"z\":0,\"w\":%.6f},"
                        + "\"shape\":{\"type\":\"none\",\"offset\":{\"x\":0,\"y\":0,\"z\":0},\"stretch\":{\"x\":1,\"y\":1,\"z\":1},\"settings\":{\"isPiece\":false},"
                        + "\"textureLayout\":{},\"unwrapMode\":\"custom\",\"visible\":true,\"doubleSided\":false,\"shadingMode\":\"flat\"},\"children\":[", id, name, x, y,
                Math.sin(Math.toRadians(degrees / 2)), Math.cos(Math.toRadians(degrees / 2))) + g.substring(0, g.length() - 1) + "]},";
    }

    /** Puts new parts first in the children of the named part. */
    private static void put(Path f, String s, String parent, String add) throws IOException {
        int at = s.indexOf("\"name\":\"" + parent + "\"");
        if (at < 0) at = s.indexOf("\"name\": \"" + parent + "\"");
        int open = s.indexOf('[', s.indexOf("\"children\"", at));
        Files.writeString(f, s.substring(0, open + 1) + add + s.substring(open + 1));
        ClockworkArt.count++;
    }

    private static String gear(String name, int id, double y, double z, boolean big, int u, int v) {
        StringBuilder k = new StringBuilder();
        double[] bar = big ? new double[]{64, 12, 2} : new double[]{18, 4, 1};
        double plate = big ? 36 : 10, hub = big ? 14 : 4;
        int below = big ? 12 : 4, hubU = big ? 40 : 10;
        // each part a little thicker than the one before, so no two faces lie in the same plane and flicker
        for (int i = 0; i < 4; i++) k.append(box(name + "_Bar" + i, id + 1 + i, i * 45, bar[0], bar[1], bar[2] + i * 0.1, u, v)).append(',');
        for (int i = 0; i < 2; i++) k.append(box(name + "_Plate" + i, id + 5 + i, i * 45, plate, plate, bar[2] + 1 + i * 0.4, u, v + below)).append(',');
        k.append(box(name + "_Crystal", id + 7, 45, hub, hub, bar[2] + 2.6, u + hubU, v + below));
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"position\":{\"x\":0,\"y\":" + y + ",\"z\":" + z + "},\"orientation\":{\"x\":0,\"y\":0,\"z\":0,\"w\":1},"
                + "\"shape\":{\"type\":\"none\",\"offset\":{\"x\":0,\"y\":0,\"z\":0},\"stretch\":{\"x\":1,\"y\":1,\"z\":1},\"settings\":{\"isPiece\":false},"
                + "\"textureLayout\":{},\"unwrapMode\":\"custom\",\"visible\":true,\"doubleSided\":false,\"shadingMode\":\"flat\"},\"children\":[" + k + "]},";
    }

    private static String box(String name, int id, double degrees, double w, double h, double d, int u, int v) {
        StringBuilder t = new StringBuilder();
        for (String side : new String[]{"back", "right", "front", "left", "top", "bottom"}) {
            t.append(t.isEmpty() ? "" : ",").append('"').append(side).append("\":{\"offset\":{\"x\":").append(u).append(",\"y\":").append(v)
                    .append("},\"mirror\":{\"x\":false,\"y\":false},\"angle\":0}");
        }
        return String.format(Locale.ROOT, "{\"id\":\"%d\",\"name\":\"%s\",\"position\":{\"x\":0,\"y\":0,\"z\":0},\"orientation\":{\"x\":0,\"y\":0,\"z\":%.6f,\"w\":%.6f},"
                        + "\"shape\":{\"type\":\"box\",\"offset\":{\"x\":0,\"y\":0,\"z\":0},\"stretch\":{\"x\":1,\"y\":1,\"z\":1},\"settings\":{\"isPiece\":false,"
                        + "\"size\":{\"x\":%.0f,\"y\":%.0f,\"z\":%.1f},\"isStaticBox\":true},\"textureLayout\":{%s},\"unwrapMode\":\"custom\",\"visible\":true,"
                        + "\"doubleSided\":false,\"shadingMode\":\"flat\"},\"children\":[]}", id, name, Math.sin(Math.toRadians(degrees / 2)),
                Math.cos(Math.toRadians(degrees / 2)), w, h, d, t);
    }

    /** Gives the boat's long rails their own fields: 84 long sides at (0, 220), tops at (52, 128). */
    private static void rails(String file) throws IOException {
        Path f = Path.of(file);
        String s = Files.readString(f);
        for (String n : new String[]{"\"Rail-L\"", "\"Rail-R\""}) {
            int from = s.indexOf(n), to = s.indexOf("\"unwrapMode\"", from);
            String part = s.substring(from, to), was = part;
            for (String side : new String[]{"right", "left", "top", "bottom"}) {
                boolean flat = side.equals("top") || side.equals("bottom");
                part = part.replaceAll("(\"" + side + "\":\\s*\\{\\s*\"offset\":\\s*)\\{[^}]*}", "$1{\"x\":" + (flat ? 52 : 0) + ",\"y\":" + (flat ? 128 : 220) + "}");
            }
            if (!part.equals(was)) s = s.substring(0, from) + part + s.substring(to);
        }
        Files.writeString(f, s);
    }

    /** One slow turn per loop, with straight steps of 120 degrees like Hytale's own spinning campfire. */
    private static void turn(String file) throws IOException {
        Path f = Path.of(file);
        String s = Files.readString(f);
        StringBuilder add = new StringBuilder();
        for (String n : new String[]{"Gear_Front", "Gear_Back", "Gear_Left", "Gear_Right"}) {
            if (s.contains("\"" + n + "\"") || !n.equals("Gear_Front") && file.contains("Boat")) continue;
            add.append("\"").append(n).append("\":{\"position\":[],\"orientation\":[");
            String[] at = {"{\"x\":0,\"y\":0,\"z\":0,\"w\":1}", "{\"x\":0,\"y\":0,\"z\":0.866025,\"w\":0.5}", "{\"x\":0,\"y\":0,\"z\":-0.866025,\"w\":0.5}"};
            for (int i = 0; i < 3; i++) add.append(i == 0 ? "" : ",").append("{\"time\":").append(i * 160).append(",\"delta\":").append(at[i]).append(",\"interpolationType\":\"linear\"}");
            add.append("],\"shapeStretch\":[],\"shapeVisible\":[],\"shapeUvOffset\":[]},");
        }
        if (add.isEmpty()) return;
        int open = s.indexOf('{', s.indexOf("\"nodeAnimations\""));
        Files.writeString(f, s.substring(0, open + 1) + add + s.substring(open + 1));
        ClockworkArt.count++;
    }
}
