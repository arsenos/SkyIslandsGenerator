import com.skyislands.map.MapPlan;
import com.skyislands.map.MapPlan.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Pull #60: the world map (WorldMapPage) with the real islands of a server, from its data folder: islands.json and card-pictures.
 * java -cp [classes of the tools and the mod] WorldMapPreview [data folder] [folder for the pictures] [french]
 */
public class WorldMapPreview {
    static final String P = "Pages/SkyIslands/";
    static UiPreview ui;
    static boolean fr;
    static final Map<String, String> FR = new HashMap<>();

    static String t(String en) {
        if (!fr) return en;
        String f = FR.get(en);
        if (f == null) System.out.println("no French: " + en);
        return f == null ? en : f;
    }

    static Map<String, Object> box(int l, int t, int w, int h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("Left", (double) l);
        m.put("Top", (double) t);
        m.put("Width", (double) w);
        m.put("Height", (double) h);
        return m;
    }

    public static void main(String[] a) throws IOException {
        Path data = Path.of(a[0]), out = Path.of(a[1]), pics = Files.createTempDirectory("worldmap"), put = Files.createDirectories(pics.resolve("UI/Custom/Pages/SkyIslands"));
        fr = a.length > 2;
        for (String l : Files.readAllLines(Path.of("src/main/resources/lang/fr-ui.txt"))) if (l.contains(" => ")) FR.put(l.substring(0, l.indexOf(" => ")), l.substring(l.indexOf(" => ") + 4));
        List<Isle> all = new ArrayList<>();
        Matcher m = Pattern.compile("\"id\": \"([^\"]+)\",\\s*\"ownerUuid\": \"([^\"]*)\",\\s*\"ownerName\": \"([^\"]*)\"").matcher(Files.readString(data.resolve("islands.json")));
        while (m.find()) {
            Path f = data.resolve("card-pictures").resolve(m.group(1));
            if (!Files.exists(f.resolve("map.txt"))) {
                System.out.println("no map picture: " + m.group(1));
                continue;
            }
            double[] n = Arrays.stream(Files.readString(f.resolve("map.txt")).trim().split(" ")).mapToDouble(Double::parseDouble).toArray();
            for (String s : new String[]{"top", "side"}) Files.copy(f.resolve("map-" + s + ".png"), put.resolve(m.group(1) + "-" + s + ".png"));
            Kind k = m.group(1).startsWith("starter") ? Kind.LOBBY : m.group(1).equals("hub-trading") ? Kind.MARKET : Kind.ISLAND;
            System.out.println(m.group(1) + " " + Arrays.toString(n));
            all.add(new Isle(m.group(1), k == Kind.LOBBY ? t("Lobby") : k == Kind.MARKET ? t("Market") : m.group(3) + " " + (all.size() - 1), k, n[0], n[1], n[2], n[3], n[4], all.size() % 2 == 0, false, all.size()));
        }
        all.sort(Comparator.comparingDouble((Isle i) -> -i.width()).thenComparing(Isle::id));
        Isle lobby = all.stream().filter(i -> i.kind() == Kind.LOBBY).findFirst().orElse(all.get(0)), big = all.get(0);
        String end = fr ? "_fr" : "";
        draw(pics, all, MapPlan.keep(new View(lobby.x(), lobby.z(), 2), all), false, big.id(), lobby, out.resolve("top" + end + ".png"));
        draw(pics, all, MapPlan.keep(new View(lobby.x(), lobby.z(), 2), all), true, big.id(), lobby, out.resolve("side" + end + ".png"));
        draw(pics, all, MapPlan.keep(new View(0, 0, MapPlan.STEPS - 1), all), false, null, lobby, out.resolve("whole" + end + ".png"));
    }

    static void tab(String id, boolean on) {
        ui.set("#" + id + "On.Visible", on).set("#" + id + ".Visible", !on);
    }

    /** As WorldMapPage.fill. */
    static void draw(Path pics, List<Isle> all, View v, boolean side, String picked, Isle me, Path file) throws IOException {
        ui = new UiPreview(List.of(pics, Path.of("src/main/resources/Common")), 1640, 1000);
        ui.append(P + "WorldMapPage.ui");
        for (String[] w : new String[][]{{"#PageTitle", "World map"}, {"#PicTopText", "Top"}, {"#PicSideText", "Side"}, {"#Visit", "Visit"}, {"#OpenCard", "Island Card"}, {"#Mark", "Mark on my compass"},
                {"#Top", "Top view"}, {"#TopOn", "Top view"}, {"#Side", "Side view"}, {"#SideOn", "Side view"}, {"#AllOn", "All"}, {"#Friends", "Friends"}, {"#Mine", "My islands"}, {"#Best", "Best voted"}, {"#Back", "Back"}, {"#Menu", "Menu"}})
            ui.set(w[0] + ".Text", t(w[1]));
        tab("Top", !side);
        tab("Side", side);
        String s = side ? "-side.png" : "-top.png";
        for (Spot p : MapPlan.spots(all, v, Filter.ALL, side, picked)) {
            int i = ui.find("#Isles").kids.size();
            ui.append("#Isles", P + "WorldMapIsle.ui");
            String row = "#Isles[" + i + "] ";
            Map<String, Object> at = box(p.left(), p.top(), p.width(), p.height());
            ui.set(row + "#Plain.Visible", false).set(row + "#Picture.Visible", true).set(row + "#Picture.Anchor", at).set(row + "#Picture.Background", p.isle().id() + s).set(row + "#Pick.Anchor", at);
            if (p.isle().kind() == Kind.LOBBY) {
                int r = (int) (Math.max(p.width(), p.height()) * 1.5) + 12;
                ui.set(row + "#Ring.Visible", true).set(row + "#Ring.Anchor", box(p.left() + p.width() / 2 - r / 2, p.top() + p.height() / 2 - r / 2, r, r));
            }
            if (p.isle().id().equals(picked)) ui.set(row + "#Picked.Visible", true).set(row + "#Picked.Anchor", box(p.left() - 12, p.top() - 12, p.width() + 24, p.height() + 24));
            if (p.name() != null) ui.set(row + "#Name.Visible", true).set(row + "#Name.Anchor", box(p.name().left(), p.name().top(), p.name().width(), 22)).set(row + "#NameText.Text", p.isle().name());
        }
        int[] here = MapPlan.point(me.x() + 40, me.z() + 60, v, all);
        int n = 0;
        if (here != null) arrow(n++, 1, here[0] - 13, here[1] - 13, t("You"));
        for (Arrow r : MapPlan.arrows(all, List.of(), v)) arrow(n++, r.way(), Math.max(4, Math.min(MapPlan.WIDTH - 190, r.left() - 15)), r.top() - 15, r.text() + "  " + String.format("%,d", r.blocks()));
        int[] line = MapPlan.line(v, all);
        ui.set("#LineText.Text", String.format("%,d ", line[0]) + t("blocks"));
        ui.set("#LineBar.Anchor.Width", line[1]).set("#Zoom.Value", 1 - v.step() / (double) (MapPlan.STEPS - 1)).set("#ZoomText.Text", t(v.step() == MapPlan.STEPS - 1 ? "The whole world" : "Around here"));
        Isle i = all.stream().filter(x -> x.id().equals(picked)).findFirst().orElse(null);
        ui.set("#CardFull.Visible", i != null).set("#CardEmpty.Visible", i == null).set("#CardEmpty.Text", t("Click an island to see it here. The arrows move the map, and + and - bring you closer or further away."));
        if (i != null) {
            ui.set("#IsleName.Text", i.name()).set("#IsleOwner.Text", t("by") + " " + i.name()).set("#IsleOnline.Text", t("Not here now"));
            for (boolean b : new boolean[]{false, true}) {
                double h = b ? i.tall() : i.depth(), k = Math.min(147 / i.width(), 138 / h);
                int pw = (int) (i.width() * k), ph = (int) (h * k);
                String at = b ? "#PicSide" : "#PicTop";
                ui.set(at + ".Anchor", box(8 + (147 - pw) / 2, 8 + (138 - ph) / 2, pw, ph)).set(at + ".Background", i.id() + (b ? "-side.png" : "-top.png"));
            }
            String[][] facts = {{"Biome", "Emerald forest"}, {"Width", (int) i.width() + " " + t("blocks")}, {"Votes this week", "" + i.votes()}, {"Distance", "512 " + t("blocks")}};
            for (int f = 0; f < 4; f++) {
                ui.append("#Facts", P + "WorldMapFact.ui");
                ui.set("#Facts[" + f + "] #What.Text", t(facts[f][0])).set("#Facts[" + f + "] #Is.Text", t(facts[f][1]));
            }
        }
        ui.save(file, 1, Previews.sky(1640, 1000));
        new LinkedHashSet<>(ui.problems).forEach(x -> System.out.println("  " + file.getFileName() + ": " + x));
        new LinkedHashSet<>(ui.tight).forEach(x -> System.out.println("  small letters, " + file.getFileName() + ": " + x));
    }

    static void arrow(int n, int way, int left, int top, String text) {
        ui.append("#Marks", P + "WorldMapArrow.ui");
        ui.set("#Marks[" + n + "].Anchor", box(left, top, 186, 30)).set("#Marks[" + n + "] #Arrow.Background", "ClockArrow" + way + ".png").set("#Marks[" + n + "] #Text.Text", text);
    }
}
