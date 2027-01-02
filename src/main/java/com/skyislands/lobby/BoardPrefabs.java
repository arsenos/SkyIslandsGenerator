package com.skyislands.lobby;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Board designs as files, so a board can get another look without new code. Each file in the plugin folder's {@code boards} folder
 * is an ordinary prefab named after the rows its panel has: {@code board-4.prefab.json}, {@code board-7.prefab.json} and so on.
 * Plain Java, no Hytale imports, so it is tested outside the game.
 *
 * <p>A design's front looks south (+z). x 0 is its middle, y 0 the step in the ground. The panel is 5 wide (x -2 to 2), starts at y 1
 * and hangs in front of z 1; those places in front (z 2) stay free. A text that needs more rows than the design has gets its
 * middle row again, as often as it takes: one file fits every text from its own height up.
 */
public final class BoardPrefabs {

    /** A block: where, its name, and how it is turned. */
    public record Block(int x, int y, int z, String name, int turn) {
    }

    public static final int LEAST = 4, MOST = 14, WIDEST = 4, DEEPEST = 2, TALLEST = 24;

    private static volatile Map<Integer, List<Block>> designs = Map.of();
    private static volatile List<String> problems = List.of();

    private BoardPrefabs() {
    }

    /** Reads the folder. A file with a mistake is left out and named in {@link #problems}; the boards then keep the look they have. */
    public static void load(Path folder) {
        Map<Integer, List<Block>> good = new TreeMap<>();
        List<String> bad = new ArrayList<>();
        try {
            if (Files.isDirectory(folder)) try (var files = Files.list(folder)) {
                for (Path f : files.sorted().toList()) {
                    String n = f.getFileName().toString();
                    if (!n.matches("board-\\d{1,2}\\.prefab\\.json")) continue;
                    int rows = Integer.parseInt(n.replaceAll("\\D", ""));
                    try {
                        List<Block> b = parse(Files.readString(f, StandardCharsets.UTF_8));
                        String wrong = wrong(b, rows);
                        if (wrong == null) good.put(rows, b);
                        else bad.add(n + ": " + wrong);
                    } catch (IOException | RuntimeException e) {
                        bad.add(n + ": it can't be read");
                    }
                }
            }
        } catch (IOException e) {
            bad.add("the boards folder can't be read");
        }
        designs = Collections.unmodifiableMap(good);
        problems = List.copyOf(bad);
    }

    public static List<String> problems() {
        return problems;
    }

    public static List<Integer> sizes() {
        return List.copyOf(designs.keySet());
    }

    /** The blocks for a panel this high, or null when no design is small enough: the look in the code is used then. */
    public static List<Block> plan(int rows) {
        List<Block> best = null;
        int base = 0;
        for (Map.Entry<Integer, List<Block>> e : designs.entrySet()) {
            if (e.getKey() <= rows) {
                base = e.getKey();
                best = e.getValue();
            }
        }
        return best == null ? null : stretch(best, base, rows);
    }

    /** A design as a prefab file's text. */
    static String json(List<Block> blocks) {
        JsonArray list = new JsonArray();
        for (Block b : blocks) {
            JsonObject o = new JsonObject();
            o.addProperty("x", b.x);
            o.addProperty("y", b.y);
            o.addProperty("z", b.z);
            o.addProperty("name", b.name);
            if (b.turn != 0) o.addProperty("rotation", b.turn);
            list.add(o);
        }
        JsonObject out = new JsonObject();
        out.addProperty("version", 8);
        out.addProperty("blockIdVersion", 11);
        out.addProperty("anchorX", 0);
        out.addProperty("anchorY", 0);
        out.addProperty("anchorZ", 0);
        out.add("blocks", list);
        return out.toString();
    }

    static List<Block> parse(String json) {
        JsonArray in = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("blocks");
        List<Block> out = new ArrayList<>();
        for (JsonElement e : in) {
            JsonObject o = e.getAsJsonObject();
            String name = o.get("name").getAsString();
            if (name.equals("Empty") || o.has("filler") && o.get("filler").getAsInt() != 0) continue;   // air, and the other cells of big blocks
            out.add(new Block(o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(), name, o.has("rotation") ? o.get("rotation").getAsInt() : 0));
        }
        return out;
    }

    /** What is wrong with a design in plain words, or null. */
    static String wrong(List<Block> b, int rows) {
        if (rows < LEAST || rows > MOST) return "the number in its name must be " + LEAST + " to " + MOST;
        if (b.isEmpty()) return "it has no blocks";
        boolean back = false;
        for (Block c : b) {
            if (Math.abs(c.x) > WIDEST || Math.abs(c.z) > DEEPEST || c.y < 0 || c.y > TALLEST) {
                return "a block is too far out, at " + c.x + ", " + c.y + ", " + c.z;
            }
            if (Math.abs(c.x) <= 2 && c.y >= 1 && c.y <= rows) {
                if (c.z == 1) back = true;
                if (c.z >= 2) return "a block is in front of the panel, at " + c.x + ", " + c.y + ", " + c.z;
            }
        }
        return back ? null : "there is no wall behind the panel (x -2 to 2, z 1)";
    }

    /** The same design with its panel {@code rows} high: everything above the middle row moves up and that row fills the gap. */
    static List<Block> stretch(List<Block> b, int base, int rows) {
        int more = rows - base, mid = (base + 1) / 2;
        if (more <= 0) return b;
        List<Block> out = new ArrayList<>();
        for (Block c : b) {
            if (c.y > mid) out.add(new Block(c.x, c.y + more, c.z, c.name, c.turn));
            else out.add(c);
            if (c.y == mid) for (int i = 1; i <= more; i++) out.add(new Block(c.x, c.y + i, c.z, c.name, c.turn));
        }
        return out;
    }
}
