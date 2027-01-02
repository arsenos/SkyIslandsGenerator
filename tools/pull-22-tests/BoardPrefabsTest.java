package com.skyislands.lobby;

import com.skyislands.util.Clockwork;
import java.nio.file.*;
import java.util.*;

public class BoardPrefabsTest {
    static int ok, bad;
    static void is(String what, Object got, Object want) { if (Objects.equals(got, want)) ok++; else { bad++; System.out.println("FAIL " + what + ": got " + got + ", want " + want); } }
    static String json(List<Clockwork.Cell> cells) {
        StringBuilder s = new StringBuilder("{\"version\":8,\"blockIdVersion\":11,\"anchorX\":0,\"anchorY\":0,\"anchorZ\":0,\"blocks\":[\n");
        for (int i = 0; i < cells.size(); i++) { var c = cells.get(i);
            s.append("{\"x\":").append(c.x()).append(",\"y\":").append(c.y()).append(",\"z\":").append(c.z()).append(",\"name\":\"").append(c.part().names[0]).append('"');
            if (c.turn() != 0) s.append(",\"rotation\":").append(c.turn());
            s.append(i + 1 < cells.size() ? "},\n" : "}\n"); }
        return s.append("]}").toString();
    }
    public static void main(String[] a) throws Exception {
        Path d = a.length > 0 ? Path.of(a[0]) : Files.createTempDirectory("boards");
        Files.createDirectories(d);
        BoardPrefabs.load(d.resolve("none"));
        is("no folder", BoardPrefabs.plan(6), null);
        for (int rows : new int[]{4, 7, 11}) Files.writeString(d.resolve("board-" + rows + ".prefab.json"), json(Clockwork.shrineBoard(rows, rows != 7)));
        BoardPrefabs.load(d);
        is("no mistakes", BoardPrefabs.problems(), List.of());
        is("sizes", BoardPrefabs.sizes(), List.of(4, 7, 11));
        is("too small a text", BoardPrefabs.plan(3), null);
        for (int rows = 4; rows <= 14; rows++) {
            var p = BoardPrefabs.plan(rows);
            Set<List<Integer>> at = new HashSet<>();
            int top = 0;
            for (var b : p) { at.add(List.of(b.x(), b.y(), b.z())); top = Math.max(top, b.y()); }
            is(rows + " no two in one place", at.size(), p.size());
            is(rows + " as tall as the one in the code", top, rows + Clockwork.SHRINE_BOARD_ROOF);
            is(rows + " nothing wrong", BoardPrefabs.wrong(p, rows), null);
            for (int y = 1; y <= rows; y++) for (int x = -2; x <= 2; x++) is(rows + " wall " + x + " " + y, at.contains(List.of(x, y, 1)), true);
            int size = Clockwork.shrineBoard(rows, true).size();
            is(rows + " same number of blocks as the code's", p.size(), size);
        }
        var one = List.of(new BoardPrefabs.Block(0, 1, 1, "Rock", 0));
        is("good", BoardPrefabs.wrong(one, 4), null);
        is("name", BoardPrefabs.wrong(one, 3) != null, true);
        is("empty", BoardPrefabs.wrong(List.of(), 4) != null, true);
        is("in front", BoardPrefabs.wrong(List.of(one.get(0), new BoardPrefabs.Block(0, 2, 2, "Rock", 0)), 4) != null, true);
        is("no wall", BoardPrefabs.wrong(List.of(new BoardPrefabs.Block(3, 1, 1, "Rock", 0)), 4) != null, true);
        is("far", BoardPrefabs.wrong(List.of(one.get(0), new BoardPrefabs.Block(9, 2, 0, "Rock", 0)), 4) != null, true);
        Path e = Files.createTempDirectory("bad"); Files.writeString(e.resolve("board-5.prefab.json"), "{oops"); Files.writeString(e.resolve("notes.txt"), "x");
        BoardPrefabs.load(e);
        is("broken file named", BoardPrefabs.problems().size(), 1);
        System.out.println(ok + " checks pass, " + bad + " fail"); if (bad > 0) System.exit(1);
    }
}
