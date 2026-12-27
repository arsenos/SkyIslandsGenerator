import com.google.gson.*;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.model.BlockyModelBoundsParser;
import org.bson.BsonDocument;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Pull #50: the new arrival boat, and the old one it can go back to: Hytale's limits for a model, no see-through faces, no faces in the same plane, and every turning part there. */
public final class ShipTest {
    private static final String DIR = "/Common/NPC/SkyIslands/Boat/", SET = "/Server/";
    private static int failed;

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    private static String text(String at) throws Exception {
        try (var in = ShipTest.class.getResourceAsStream(at)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static void main(String[] a) throws Exception {
        boat("Sky_Boat", false);
        boat("Sky_Ship", true);
        if (failed > 0) System.exit(1);
    }

    private static void boat(String name, boolean strict) throws Exception {
        JsonObject model = JsonParser.parseString(text(SET + "Models/SkyIslands/" + name + ".json")).getAsJsonObject();
        JsonObject role = JsonParser.parseString(text(SET + "NPC/Roles/SkyIslands/" + name + ".json")).getAsJsonObject();
        check(name + ": the role wears its own model", role.get("Appearance").getAsString().equals(name));
        String shape = text("/Common/" + model.get("Model").getAsString());
        BufferedImage picture;
        try (var in = ShipTest.class.getResourceAsStream("/Common/" + model.get("Texture").getAsString())) {
            picture = ImageIO.read(in);
        }
        check(name + ": the sides of its picture are multiples of 32", picture.getWidth() % 32 == 0 && picture.getHeight() % 32 == 0);
        List<JsonObject> all = new ArrayList<>();
        for (JsonElement n : JsonParser.parseString(shape).getAsJsonObject().getAsJsonArray("nodes")) collect(n.getAsJsonObject(), all);
        Set<String> names = new HashSet<>(), ids = new HashSet<>();
        for (JsonObject n : all) {
            names.add(n.get("name").getAsString());
            ids.add(n.get("id").getAsString());
        }
        check(name + ": " + all.size() + " parts, at most 255, each with its own name and number", all.size() <= 255 && names.size() == all.size() && ids.size() == all.size());
        List<String> holes = new ArrayList<>();
        for (JsonObject n : all) holes(n, picture, holes);
        check(name + ": no see-through faces " + holes, holes.isEmpty());
        if (strict) {
            List<String> flicker = flicker(all);
            check(name + ": no two faces in the same plane " + flicker, flicker.isEmpty());
        }
        Set<String> moves = new HashSet<>();
        for (var e : model.getAsJsonObject("AnimationSets").entrySet())
            for (JsonElement x : e.getValue().getAsJsonObject().getAsJsonArray("Animations")) moves.add(x.getAsJsonObject().get("Animation").getAsString());
        for (String m : moves) {
            Set<String> parts = JsonParser.parseString(text("/Common/" + m)).getAsJsonObject().getAsJsonObject("nodeAnimations").keySet();
            check(name + ": every part that moves is there " + parts, names.containsAll(parts));
        }
        var bounds = BlockyModelBoundsParser.class.getDeclaredMethod("computeBoundsFromJson", BsonDocument.class);   // Hytale's own reader
        bounds.setAccessible(true);
        Box b = (Box) bounds.invoke(null, BsonDocument.parse(shape));
        double k = 32 / 64.0 * 6;   // the reader counts 32 to a block; ours is 64, at scale 6
        System.out.printf(Locale.ROOT, "     %s in blocks: x %.1f to %.1f, y %.1f to %.1f, z %.1f to %.1f%n", name, b.min.x * k, b.max.x * k, b.min.y * k, b.max.y * k, b.min.z * k, b.max.z * k);
        check(name + ": as big as it should be", b.max.y * k > 11 && b.max.y * k < 15 && b.max.z * k < 10 && b.min.y * k > -2.5);
        deck(name, all);
    }

    /** Where they stand (ArrivalService.seatOffset: 8 aside, 16 up): a floor right under the feet, and nothing where their body is. */
    private static void deck(String name, List<JsonObject> all) {
        double[] lo = {-11.2, 16.6, -3.2}, hi = {-4.8, 16 + 19.2, 3.2};
        boolean floor = false;
        List<String> inside = new ArrayList<>();
        for (JsonObject n : all) {
            double[][] b = straight(n);
            if (b == null) continue;
            boolean in = true;
            for (int i = 0; i < 3; i++) in &= b[1][i] > lo[i] && b[0][i] < hi[i];
            if (in) inside.add(n.get("name").getAsString());
            floor |= b[0][0] < lo[0] && b[1][0] > hi[0] && b[0][2] < lo[2] && b[1][2] > hi[2] && Math.abs(b[1][1] - 16) < 1.1;
        }
        check(name + ": a floor under their feet, and nothing in the way " + inside, floor && inside.isEmpty());
    }

    private static void collect(JsonObject n, List<JsonObject> to) {
        to.add(n);
        for (JsonElement c : n.getAsJsonArray("children")) collect(c.getAsJsonObject(), to);
    }

    private static void holes(JsonObject n, BufferedImage p, List<String> to) {
        JsonObject s = n.getAsJsonObject("shape");
        if (!s.get("type").getAsString().equals("box")) return;
        JsonObject z = s.getAsJsonObject("settings").getAsJsonObject("size");
        for (var e : s.getAsJsonObject("textureLayout").entrySet()) {
            String side = e.getKey();
            JsonObject at = e.getValue().getAsJsonObject().getAsJsonObject("offset");
            int w = (int) Math.ceil(z.get(side.equals("left") || side.equals("right") ? "z" : "x").getAsDouble()), h = (int) Math.ceil(z.get(side.equals("top") || side.equals("bottom") ? "z" : "y").getAsDouble());
            int x = at.get("x").getAsInt(), y = at.get("y").getAsInt();
            boolean ok = x >= 0 && y >= 0 && x + w <= p.getWidth() && y + h <= p.getHeight();
            for (int i = 0; ok && i < w; i++) for (int j = 0; ok && j < h; j++) ok = p.getRGB(x + i, y + j) >>> 24 == 255;
            if (!ok) to.add(n.get("name").getAsString() + " " + side);
        }
    }

    /** Low and high corner of a box right under the root that isn't turned, or null. */
    private static double[][] straight(JsonObject n) {
        JsonObject s = n.getAsJsonObject("shape"), p = n.getAsJsonObject("position"), o = s.getAsJsonObject("offset");
        if (!s.get("type").getAsString().equals("box") || n.getAsJsonObject("orientation").get("w").getAsDouble() < 0.99999 || p.get("x").getAsDouble() == 0 && p.get("y").getAsDouble() == 0) return null;
        JsonObject z = s.getAsJsonObject("settings").getAsJsonObject("size");
        double[][] r = new double[2][3];
        String[] k = {"x", "y", "z"};
        for (int i = 0; i < 3; i++) {
            double c = p.get(k[i]).getAsDouble() + o.get(k[i]).getAsDouble(), half = z.get(k[i]).getAsDouble() / 2;
            r[0][i] = c - half;
            r[1][i] = c + half;
        }
        return r;
    }

    private static List<String> flicker(List<JsonObject> all) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) for (int j = i + 1; j < all.size(); j++) {
            double[][] a = straight(all.get(i)), b = straight(all.get(j));
            if (a == null || b == null) continue;
            for (int x = 0; x < 3; x++) for (int e = 0; e < 2; e++) {
                double least = 99;
                for (int o = 0; o < 3; o++) if (o != x) least = Math.min(least, Math.min(a[1][o], b[1][o]) - Math.max(a[0][o], b[0][o]));
                if (Math.abs(a[e][x] - b[e][x]) < 0.09 && least > 0.05) out.add(all.get(i).get("name").getAsString() + "/" + all.get(j).get("name").getAsString());
            }
        }
        return out;
    }
}
