// Pull #62: the seasons, and the way of the empty boat to the dock. Every line must start with "ok".
package com.skyislands.season;

import com.google.gson.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

public class SeasonTest {
    static int failures;

    static void ok(String n, boolean b) {
        System.out.println((b ? "ok   " : "FAIL ") + n);
        if (!b) failures++;
    }

    static String at(Seasons.File f, String day) {
        Season s = Seasons.on(f, LocalDate.parse(day));
        return s == null ? "-" : s.id();
    }

    static boolean can(Set<String> has, String node) {
        return Boolean.TRUE.equals(com.hypixel.hytale.server.core.permissions.PermissionsModule.hasPermission(has, node));
    }

    static void blocks(String file, int x, int y, int z, List<int[]> out) throws Exception {
        for (JsonElement e : JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Prefabs/SkyIslands", file))).getAsJsonObject().getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            if (!b.get("name").getAsString().equals("Empty")) out.add(new int[]{b.get("x").getAsInt() + x, b.get("y").getAsInt() + y, b.get("z").getAsInt() + z});
        }
    }

    public static void main(String[] a) throws Exception {
        Seasons.File f = new Seasons.File();
        ok("off until an admin turns them on", at(f, "2027-01-02").equals("-"));
        f.on = true;
        ok("winter goes over New Year", at(f, "2026-12-01").equals("winter") && at(f, "2026-12-31").equals("winter") && at(f, "2027-01-07").equals("winter") && at(f, "2027-01-08").equals("-") && at(f, "2026-11-30").equals("-"));
        ok("first and last day count", at(f, "2027-03-20").equals("spring") && at(f, "2027-04-20").equals("spring") && at(f, "2027-04-21").equals("-") && at(f, "2027-06-24").equals("summer") && at(f, "2027-11-02").equals("autumn"));
        int most = 0;
        for (LocalDate d = LocalDate.of(2028, 1, 1); d.getYear() == 2028; d = d.plusDays(1)) {
            int n = 0;
            for (Season s : f.seasons) if (s.on(d)) n++;
            most = Math.max(most, n);
        }
        ok("never two at once, leap year too", most == 1);
        f.test = "autumn";
        ok("a test shows now", at(f, "2027-05-05").equals("autumn"));
        Field all = Class.forName("com.skyislands.vote.VoteTheme").getDeclaredField("DEFAULTS");
        all.setAccessible(true);
        Set<String> names = new HashSet<>(), used = new HashSet<>();
        for (Object t : (List<?>) all.get(null)) names.add((String) t.getClass().getMethod("en").invoke(t));
        int n = 0;
        for (Season s : Season.DEFAULTS) for (String t : s.themes()) {
            n++;
            if (names.contains(t)) used.add(t);
        }
        ok("16 themes, all in the contest's list, none twice", n == 16 && used.size() == 16);
        ok("each season has a song that the Songs folder holds", Season.DEFAULTS.stream().map(Season::songId).toList().equals(List.of("SkyIslands_Own_Song_Lantern_Night_1", "SkyIslands_Own_Song_Golden_Morning_1", "SkyIslands_Own_Song_Open_Sky_1", "SkyIslands_Own_Song_Midnight_Gate_1")));
        Path dir = Files.createTempDirectory("seasons"), file = dir.resolve("seasons.json");
        Seasons.load(dir);
        String first = Files.readString(file);
        Seasons.load(dir);
        ok("the file is written once and reads back", first.contains("Lanternes d'hiver") && Files.readString(file).equals(first) && Seasons.today() == null);
        Files.writeString(file, "{\"on\":true,\"test\":\"x\",\"seasons\":[{\"id\":\"x\",\"name\":\"X\",\"from\":\"13-45\",\"to\":\"01-01\"},null]}");
        Seasons.load(dir);
        ok("a season with a wrong day is left out", Seasons.today() == null);
        Files.writeString(file, "{oops");
        Seasons.load(dir);
        ok("a broken file: no season, and it is left alone", Seasons.today() == null && Files.readString(file).equals("{oops"));

        // the admin rank: the two permissions it gives open every /iadmin command, and nothing else
        Set<String> tools = Set.of("x.skyislands.command.islandadmin", "x.skyislands.command.islandadmin.*");
        ok("the admin rank opens every /iadmin command, nothing else", can(tools, "x.skyislands.command.islandadmin") && can(tools, "x.skyislands.command.islandadmin.piece")
                && can(tools, "x.skyislands.command.islandadmin.piece.undo") && !can(tools, "x.skyislands.command.other") && !can(tools, "hytale.command.op"));

        // the boat
        Class<?> c = Class.forName("com.skyislands.arrival.MoorPath");
        Constructor<?> make = c.getDeclaredConstructor(int[].class, double.class, double.class, double.class, double.class, double.class, double.class);
        make.setAccessible(true);
        Method at = c.getDeclaredMethod("at", double.class);
        at.setAccessible(true);
        Field whole = c.getDeclaredField("ALL");
        whole.setAccessible(true);
        double end = whole.getDouble(null);
        List<int[]> stand = new ArrayList<>();
        blocks("SkyIslands_Sky_Dock.prefab.json", -81, 71, -65, stand);
        blocks("SkyIslands_Pilot_Hut.prefab.json", -65, 72, -54, stand);
        for (double[] from : new double[][]{{-31, 92, -64, 1, 0}, {-13, 96, -64, 1, 0}, {-31, 96, -46, 0, 1}, {-49, 96, -64, -1, 0}, {-31, 94, -82, 0, -1}}) {
            Object way = make.newInstance(new int[]{0, 0, 0}, from[0], from[1], from[2], from[3], from[4], 72.0);
            double[] was = (double[]) at.invoke(way, 0.0);
            double jump = Math.hypot(Math.hypot(was[0] - from[0], was[2] - from[2]), was[1] - from[1]), fast = 0, turn = 0;
            boolean hit = false;
            for (double s = 0.05; s < end; s += 0.05) {
                double[] p = (double[]) at.invoke(way, s);
                fast = Math.max(fast, Math.hypot(Math.hypot(p[0] - was[0], p[2] - was[2]), p[1] - was[1]) / 0.05);
                turn = Math.max(turn, Math.acos(Math.clamp(p[3] * was[3] + p[4] * was[4], -1, 1)) / 0.05);
                boolean beside = Math.abs(p[2] + 53.5) < 0.6 && p[0] > -130;   // beside the dock: the placing sheet measured the gap there
                for (int[] b : stand) if (Math.abs(b[0] - p[0]) < 9 && Math.abs(b[2] - p[2]) < (beside ? 2.5 : 9) && b[1] + 1 > p[1]) hit = true;
                was = p;
            }
            double[] rest = (double[]) at.invoke(way, 60.0);
            ok("from " + from[0] + ", " + from[2] + ": starts where it is, never faster than " + Math.round(fast) + " blocks a second, turns " + Math.round(Math.toDegrees(turn)) + " degrees a second at most, touches nothing", jump < 0.01 && fast < 22 && turn < 1.6 && !hit);
            ok("and rests at the anchor, bow east", Math.abs(rest[0] + 86.5) < 0.01 && Math.abs(rest[1] - 70.5) < 0.01 && Math.abs(rest[2] + 53.5) < 0.01 && rest[3] == 1);
        }
        if (failures > 0) System.exit(1);
    }
}
