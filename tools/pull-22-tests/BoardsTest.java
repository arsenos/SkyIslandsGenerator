// Pull #36: the lobby boards. Every line it prints must start with "ok". How to run: tools/pull-22-tests/README.md
package com.skyislands.lobby;

import com.google.gson.*;
import com.skyislands.command.FrenchCommands;
import com.skyislands.util.Clockwork;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.util.*;

public class BoardsTest {
    static final Map<String, byte[]> FILES = new LinkedHashMap<>();
    static int bad;

    static void ok(String n, boolean b) {
        System.out.println((b ? "ok   " : "FAIL ") + n);
    }

    static BufferedImage texture(String name) throws Exception {
        byte[] b = FILES.get(name);
        if (b == null) b = Files.readAllBytes(Path.of("src/main/resources/Common/" + name));
        BufferedImage i = ImageIO.read(new ByteArrayInputStream(b));
        if (i.getWidth() % 32 != 0 || i.getHeight() % 32 != 0) bad++;
        return i;
    }

    /** Draws the flat faces of a model as the game places them: (0, 0) of the model at (WIDE / 2, down) of the picture. */
    static void draw(BufferedImage out, String model, String texture, double down) throws Exception {
        BufferedImage t = texture(texture);
        JsonObject bone = JsonParser.parseString(new String(FILES.get(model))).getAsJsonObject().getAsJsonArray("nodes").get(0).getAsJsonObject();
        if (!bone.get("name").getAsString().equals("Board")) bad++;
        for (JsonElement e : bone.getAsJsonArray("children")) {
            JsonObject n = e.getAsJsonObject(), s = n.getAsJsonObject("shape"), size = s.getAsJsonObject("settings").getAsJsonObject("size"), st = s.getAsJsonObject("stretch"),
                    uv = s.getAsJsonObject("textureLayout").getAsJsonObject("front").getAsJsonObject("offset"), p = n.getAsJsonObject("position");
            int w = size.get("x").getAsInt(), h = size.get("y").getAsInt(), u = uv.get("x").getAsInt(), v = uv.get("y").getAsInt();
            double sx = st.get("x").getAsDouble(), sy = st.get("y").getAsDouble(), left = 100 + p.get("x").getAsDouble() - w * sx / 2, top = down - p.get("y").getAsDouble() - h * sy / 2;
            if (u + w > t.getWidth() || v + h > t.getHeight()) bad++;
            for (int y = 0; y < Math.round(h * sy); y++) for (int x = 0; x < Math.round(w * sx); x++) {
                int c = t.getRGB(u + Math.min(w - 1, (int) ((x + 0.5) / sx)), v + Math.min(h - 1, (int) ((y + 0.5) / sy)));
                int ox = (int) Math.round(left) + x, oy = (int) Math.round(top) + y;
                if (c >>> 24 != 0 && ox >= 0 && oy >= 0 && ox < out.getWidth() && oy < out.getHeight()) out.setRGB(ox, oy, c);
            }
        }
    }

    static BufferedImage build(List<BoardFace.Piece> all, int high) throws Exception {
        BufferedImage out = new BufferedImage(BoardArt.WIDE, high, BufferedImage.TYPE_INT_ARGB);
        for (BoardFace.Piece p : all) {
            double down = high - p.up() * BoardArt.BLOCK;
            draw(out, p.model(), p.texture(), down);
            for (List<String> x : p.extra()) draw(out, x.get(0), x.get(1), down);
        }
        return out;
    }

    static int differ(BufferedImage a, BufferedImage b) {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) if (a.getRGB(x, y) != b.getRGB(x, y)) n++;
        return n;
    }

    public static void main(String[] a) throws Exception {
        LobbyBoards.Config d = LobbyBoards.defaults();
        List<BoardFace.Content> all = new ArrayList<>();
        for (String b : LobbyBoards.NAMES) all.add(LobbyBoards.content(b));
        ok("content before the settings are read doesn't fail", all.size() == 10);
        all.clear();
        for (String b : LobbyBoards.NAMES) {
            boolean fr = b.endsWith("-fr");
            List<String> l = d.boards.get(b).lines.stream().map(x -> fr ? FrenchCommands.in(x) : x).toList();
            all.add(new BoardFace.Content(d.boards.get(b).title, l, fr ? "" : "French boards: west side", b.startsWith("top") ? 5 : 0, false));
        }
        BoardFace.Content way = com.skyislands.hub.HubService.boardContent(true);
        all.add(way);
        BoardFace.prepare(all, FILES::put);
        ok("pictures made: " + FILES.size() + " files, " + FILES.values().stream().mapToLong(x -> x.length).sum() / 1024 + " KB", BoardFace.prepared());
        for (int i = 0; i < all.size(); i++) {
            BoardFace.Content c = all.get(i);
            BoardArt.Panel p = BoardArt.panel(c.title(), c.lines(), c.rows(), c.two(), c.foot(), false, BoardFace::sub);
            List<BoardArt.Row> rows = c.rows() == 0 ? List.of() : c.two() ? List.of(new BoardArt.Row("M", "Île du marché", "Tape /i marché", "412 blocs NE"), new BoardArt.Row("P", "Portail", "", "3 blocs O"))
                    : List.of(new BoardArt.Row("1", "L'île d'Éloïse_99", "", "12 votes"), new BoardArt.Row("2", "x".repeat(80), "", "1 vote"));
            int n = differ(build(BoardFace.pieces(c, rows, false), p.high()), BoardArt.picture(p, rows, c.two(), BoardFace::sub));
            ok("the pieces in the world are the picture: " + c.title() + " (" + n + " dots differ)", n == 0);
            ok("no text runs out: " + c.title(), p.words().stream().allMatch(w -> w.x() >= BoardArt.textLeft() - 1 && w.x() + BoardArt.width(w.text().stripTrailing(), 1) <= BoardArt.WIDE - 9 && w.y() < p.high() - 12));
        }
        // a text changed in the game
        BoardFace.Content edited = new BoardFace.Content("Nouveau titre « là »", List.of("1. Une règle changée, tape /i maison !", "日本 ☃"), "", 0, false);
        List<BoardFace.Piece> live = BoardFace.pieces(edited, List.of(), false);
        ok("changed text: letters on a plain panel", live.size() > 2 && live.get(0).texture().endsWith("Plain.png"));
        BufferedImage shown = build(live, BoardFace.blocks(edited) * 40);
        Set<Integer> colors = new HashSet<>();
        for (int y = 0; y < shown.getHeight(); y++) for (int x = 0; x < 200; x++) colors.add(shown.getRGB(x, y) & 0xFFFFFF);
        ok("... in the three colors", colors.containsAll(List.of(BoardArt.BODY, BoardArt.COMMAND, BoardArt.HEAD)));
        if (a.length > 0) ImageIO.write(shown, "png", new java.io.File(a[0]));
        ok("every piece is in the files", live.stream().allMatch(p -> p.extra().stream().allMatch(x -> x.get(0).contains("Gears") || FILES.containsKey(x.get(0)) && FILES.containsKey(x.get(1)))));
        ok("a very long text stays on the board", BoardArt.panel("T", Collections.nCopies(200, "word word word"), 0, false, "", false, BoardFace::sub).blocks() == BoardArt.MAX_ROWS);
        ok("sides of 32, faces inside their picture", bad == 0);
        ok("French boards: no line about the English ones", LobbyBoards.displayLines("rules-fr").stream().noneMatch(x -> x.contains("anglais")) && LobbyBoards.NAMES.stream().filter(x -> x.endsWith("-fr")).allMatch(x -> LobbyBoards.content(x).foot().isEmpty()));
        ok("/i partner became /i ally", LobbyBoards.CHANGED_LINES.get("/i partner : partage l'espace avec un voisin").startsWith("/i ally") && d.boards.get("commands").lines.contains("/i ally: share the gap with a neighbor"));
        ok("the French one says it in French", FrenchCommands.in("/i ally : x").contains("alli") && FrenchCommands.in("Tape /i market").contains("march"));
        // blocks: one of each spot, a whole block under each crystal
        List<Clockwork.Cell> cells = Clockwork.nightBoard(3, 7, Clockwork.Part.PURPLE_TIP);
        Set<String> spots = new HashSet<>();
        cells.forEach(c -> spots.add(c.x() + " " + c.y()));
        ok("no block twice", spots.size() == cells.size());
        ok("a whole block under each crystal", cells.stream().filter(c -> c.part() == Clockwork.Part.PURPLE_TIP).allMatch(c -> cells.stream().anyMatch(b -> b.x() == c.x() && b.y() == c.y() - 1 && b.part() == Clockwork.Part.LATTICE)));
        ok("nothing above what is cleared", cells.stream().allMatch(c -> c.y() <= Clockwork.boardTop(7)));
    }
}
