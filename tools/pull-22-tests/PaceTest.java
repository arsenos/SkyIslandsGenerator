// Pull #37: how the island builder makes room for a busy world, and the sizes per rank. Every line it prints must start with "ok".
package com.skyislands.build;

import com.google.gson.*;
import com.skyislands.grid.*;

import java.nio.file.*;
import java.util.*;

public class PaceTest {
    static final long MS = 1_000_000, STEP = 33 * MS;

    static void ok(String n, boolean b) {
        System.out.println((b ? "ok   " : "FAIL ") + n);
    }

    /** Seconds of world time in which the builder gets its slices while everything else takes {@code others} ms a tick. {average slice, longest wait in ticks} */
    static double[] run(double others, int ticks) {
        BuildPace p = new BuildPace();
        long now = 1, last = (long) (others * MS);
        double sum = 0;
        int wait = 0, longest = 0;
        for (int t = 0; t < ticks; t++) {
            long b = p.next(last, STEP, t, now);
            if (b > 0) {
                p.spent(t, b);
                sum += b;
                wait = 0;
            } else longest = Math.max(longest, ++wait);
            last = (long) (others * MS) + b;
            now += Math.max(STEP, last);
        }
        return new double[]{sum / ticks / MS, longest};
    }

    public static void main(String[] a) throws Exception {
        ok("a quiet world: 12 ms, as before", run(3, 300)[0] > 11.9);
        ok("a half full world: smaller slices", run(17, 300)[0] < 8 && run(17, 300)[0] > 4);
        ok("our own slice doesn't count as a busy world", run(17, 300)[1] == 0);
        double[] full = run(40, 600);
        ok("a world that can't keep up: it waits (" + full[0] + " ms a tick)", full[0] < 0.2 && full[1] > 40);
        ok("... but an island is always finished one day", full[0] > 0);
        for (double o = 0; o < 29; o += 1) if (o + run(o, 300)[0] > 33) ok("a slice never pushes the world over its time at " + o, false);
        ok("a slice never pushes the world over its time", true);

        // Pull #44: whose turn it is. A name with d is a delete; the boxes are {minX, minZ, maxX, maxZ}
        Map<String, int[]> box = Map.of("d1", new int[]{0, 0, 1000, 1000}, "d2", new int[]{9000, 0, 9500, 500}, "far", new int[]{3000, 0, 3300, 300}, "far2", new int[]{4000, 0, 4300, 300}, "near", new int[]{1050, 0, 1350, 300});
        java.util.function.Function<List<String>, List<String>> turns = l -> BuildOrder.of(l, n -> n.startsWith("d"), (d, n) -> BuildOrder.near(box.get(d), box.get(n), 96));
        ok("a new island goes before a delete that is running", turns.apply(List.of("d1", "far")).equals(List.of("far", "d1")));
        ok("... but waits for a delete right beside it", turns.apply(List.of("d1", "near")).equals(List.of("d1", "near")));
        ok("... and not for a delete asked after it", turns.apply(List.of("near", "d1")).equals(List.of("near", "d1")));
        ok("new islands keep their order, deletes too", turns.apply(List.of("d2", "far", "d1", "far2")).equals(List.of("far", "far2", "d2", "d1")));
        ok("nobody is left out", turns.apply(List.of("d1", "near", "d2", "far")).equals(List.of("far", "d1", "near", "d2")));
        ok("near: 96 blocks apart counts, 97 doesn't", BuildOrder.near(new int[]{0, 0, 10, 10}, new int[]{106, 0, 120, 10}, 96) && !BuildOrder.near(new int[]{0, 0, 10, 10}, new int[]{107, 0, 120, 10}, 96));

        // config.json of the live server before this version
        Path f = Files.createTempFile("sky", ".json");
        String old = "{\"configVersion\":8,\"maxPlayerIslandWidth\":800,\"maxIslandsPerPlayer\":1,\"bufferBlocksPerSide\":250,\"adminMaxWidth\":1500,\"tiers\":[{\"name\":\"starter\",\"maxWidth\":800,\"maxIslands\":1},"
                + "{\"name\":\"tier2\",\"maxWidth\":650,\"maxIslands\":4},{\"name\":\"tier3\",\"maxWidth\":800,\"maxIslands\":5},{\"name\":\"tier4\",\"maxWidth\":1000,\"maxIslands\":8}]}";
        Files.writeString(f, old);
        SkyConfig.load(f);
        ok("the widest island per rank: 800, 1000, 1200, 1400", Tiers.all().stream().map(Tiers.Tier::maxWidth).toList().equals(List.of(800, 1000, 1200, 1400)));
        ok("how many islands per rank stays", Tiers.all().stream().map(Tiers.Tier::maxIslands).toList().equals(List.of(1, 4, 5, 8)));
        ok("admins: 3000", SkyGrid.ADMIN_MAX_ISLAND_WIDTH == 3000);
        JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
        ok("... all written in the file", o.get("adminMaxWidth").getAsInt() == 3000 && o.get("configVersion").getAsInt() == 9);
        o.getAsJsonArray("tiers").get(1).getAsJsonObject().addProperty("maxWidth", 900);
        o.addProperty("adminMaxWidth", 2000);
        Files.writeString(f, o.toString());
        SkyConfig.load(f);
        ok("a number an admin changes later stays", Tiers.all().get(1).maxWidth() == 900 && SkyGrid.ADMIN_MAX_ISLAND_WIDTH == 2000);
        Files.delete(f);
        Files.writeString(f, "{}");
        SkyConfig.load(f);
        ok("a new server starts with the same sizes", Tiers.all().stream().map(Tiers.Tier::maxWidth).toList().equals(List.of(800, 1000, 1200, 1400)));
        Files.delete(f);

        // wide neighbors
        IslandRegistry r = new IslandRegistry();
        r.ensureStarterPlot();
        SkyGrid.ADMIN_MAX_ISLAND_WIDTH = 3000;
        int[] widths = {1400, 1400, 800, 1400, 3000, 1200, 1000, 1400};
        for (int i = 0; i < widths.length; i++) {
            IslandSettings.Builder b = IslandSettings.random(new Random(i), 800, 800).toBuilder();
            b.width = widths[i];
            r.createAndRegisterPlot("i" + i, "o" + i, "n", widths[i], CuratedBiome.values()[i], i, b.build().normalized());
        }
        int least = Integer.MAX_VALUE;
        List<IslandPlot> l = r.allPlots();
        for (IslandPlot p : l) for (IslandPlot q : l) {
            if (p == q) continue;
            int gap = Math.max(Math.abs(p.centerWorldX() - q.centerWorldX()), Math.abs(p.centerWorldZ() - q.centerWorldZ())) - SkyGrid.reach(p.islandWidth()) - SkyGrid.reach(q.islandWidth());
            least = Math.min(least, gap);
        }
        ok("a 1400 wide island stays 1400 wide", l.get(1).islandWidth() == 1400 && l.stream().anyMatch(p -> p.islandWidth() == 3000));
        ok("open sky between wide neighbors: " + least + " blocks at least (setting: " + SkyGrid.BUFFER_BLOCKS_PER_SIDE + ")", least >= SkyGrid.BUFFER_BLOCKS_PER_SIDE);
        System.exit(0);
    }
}
