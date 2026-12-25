package com.skyislands.portals;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.skyislands.grid.*;

import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Pull #21 and #22 logic that needs no server: the survival gate's height, its reset sign, the last island, changed board lines. */
public class LogicTest {

    private static int failures;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static final int FRAME = 1, GLOW = 2, CAP = 3, STONE = 4;

    /** The same blocks as PortalFrames.build puts in the middle row of a gate. */
    static void gate(Map<String, Integer> w, int floor) {
        for (int dx = -2; dx <= 2; dx++) w.put(dx + "," + floor, Math.abs(dx) <= 1 ? GLOW : FRAME);
        for (int side = -2; side <= 2; side += 4) {
            for (int dy = 1; dy <= 4; dy++) w.put(side + "," + (floor + dy), dy == 2 || dy == 3 ? GLOW : FRAME);
            w.put(side + "," + (floor + 6), CAP);
        }
        for (int dx = -2; dx <= 2; dx++) w.put(dx + "," + (floor + 5), Math.abs(dx) <= 1 ? GLOW : FRAME);
    }

    static int floor(Map<String, Integer> w) {
        return PortalFrames.standingFloor((dx, y) -> w.getOrDefault(dx + "," + y, y <= 100 ? STONE : 0), FRAME, GLOW, 143, 83);
    }

    public static void main(String[] args) throws Exception {
        // the survival gate went up 6 blocks each time it was built again
        Map<String, Integer> w = new HashMap<>();
        check("no gate yet: none found", floor(w) == PortalFrames.NONE);
        gate(w, 113);
        check("a standing gate is found at its own floor", floor(w) == 113);
        gate(w, 119);
        check("two stacked gates: the lower one, the real one", floor(w) == 113);
        w.put("-2,115", 0);
        w.put("-2,121", 0);
        check("both damaged: none (the ground decides)", floor(w) == PortalFrames.NONE);

        // the server answers "false" for a block that is already there: that must not count as a failure
        List<String> risky = new ArrayList<>();
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                for (String l : Files.readAllLines(p)) {
                    if (l.matches(".*!(PortalFrames\\.)?setAt\\(.*") && !l.matches(".*(, 0\\)|cur != baseId &&).*")) risky.add(p.getFileName() + ": " + l.strip());
                }
            }
        }
        check("nothing gives up on a block that is already there " + risky, risky.isEmpty());

        // the sign beside it: Sam's server resets on Monday 00:00 UTC, so Sunday evening in Québec
        long winter = ZonedDateTime.of(2026, 12, 28, 0, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli();
        long summer = ZonedDateTime.of(2027, 8, 2, 0, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli();
        check("winter, English", ResetSign.when(winter, false).equals("Sunday, December 27, 7:00 PM") && ResetSign.zone(winter, false).equals("Québec time (EST)"));
        check("winter, French", ResetSign.when(winter, true).equals("dimanche 27 décembre, 19 h 00") && ResetSign.zone(winter, true).equals("heure du Québec (HNE)"));
        check("summer, both", ResetSign.when(summer, false).equals("Sunday, August 1, 8:00 PM") && ResetSign.when(summer, true).equals("dimanche 1er août, 20 h 00")
                && ResetSign.zone(summer, true).equals("heure du Québec (HAE)"));
        check("midnight and noon", ResetSign.when(winter + 5 * 3_600_000L, false).endsWith("12:00 AM") && ResetSign.when(winter + 17 * 3_600_000L, false).endsWith("12:00 PM"));
        check("both languages on the sign", String.join("\n", ResetSign.lines(winter)).contains("Survival world") && String.join("\n", ResetSign.lines(winter)).contains("Monde de survie"));
        check("no date known: says so", ResetSign.lines(0).stream().anyMatch(l -> l.contains("isn't known")));

        // "Use my last island"
        Path file = Files.createTempDirectory("sky-last-test").resolve("last-islands.json");
        LastIslands last = new LastIslands(file);
        last.load();
        check("no file yet: no last island", last.of("a") == null);
        IslandSettings s = IslandSettings.random(new Random(5), 300, 500).normalized();
        IslandPlot plot = new IslandPlot("p", "a", "Sam", 0, 0, 14, s.width(), s.topElevationY(), 42L, s.shape(), s.primaryBiome(), s.secondaryBiome(),
                s.hydrology(), new HashSet<>(), true, 1234L, s, 0, 0);
        last.remember(plot);
        LastIslands again = new LastIslands(file);
        again.load();
        check("kept after a restart: same settings, seed and code", again.of("a") != null && again.of("a").settings().equals(s) && again.of("a").seed() == 42L
                && again.of("a").code().equals(IslandCodes.of(42L)));
        JsonObject two = new Gson().fromJson(Files.readString(file), JsonObject.class);
        two.addProperty("b", "broken");
        Files.writeString(file, two.toString());
        again.load();
        check("a broken entry doesn't take the others with it", again.of("a") != null && again.of("b") == null);

        // islands saved by older versions: the newer options are missing and get their defaults
        JsonObject old = new Gson().toJsonTree(s).getAsJsonObject();
        for (String k : new String[]{"mountainCount", "ravineCount", "waterKind", "riverCount", "riverSpots", "pondPlace", "spawnSize", "ruins2"}) old.remove(k);
        IslandSettings o = new Gson().fromJson(old, IslandSettings.class).normalized();
        boolean full = true;
        for (var c : IslandSettings.class.getRecordComponents()) {
            if (c.getAccessor().invoke(o) == null && !c.getName().equals("secondaryBiome")) {
                full = false;
                System.out.println("     empty: " + c.getName());
            }
        }
        check("an island saved before gets every newer option", full);
        check("filling in twice changes nothing", o.normalized().equals(o));

        // lines on the lobby boards that were changed: the new text is what a new server gets
        var boards = Class.forName("com.skyislands.lobby.LobbyBoards");
        var changed = boards.getDeclaredField("CHANGED_LINES");
        changed.setAccessible(true);
        var defaults = boards.getDeclaredMethod("defaults");
        defaults.setAccessible(true);
        String all = new Gson().toJson(defaults.invoke(null));
        for (var e : ((Map<?, ?>) changed.get(null)).entrySet()) {
            check("board line \"" + e.getKey() + "\" became one of today's lines", all.contains(new Gson().toJson(e.getValue())) && !all.contains(new Gson().toJson(e.getKey())));
        }
        System.out.println(failures == 0 ? "all ok" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
