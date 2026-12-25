package com.skyislands.worldgen;

import com.google.gson.Gson;
import com.skyislands.grid.*;

import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The terrain without the game.
 *  "TerrainTest"                 new islands in every biome with random settings: no error, a safe spawn, water where asked, same twice
 *  "TerrainTest save file"       writes 3 random islands per biome to a file (run it with the classes of an older version)
 *  "TerrainTest hash file"       prints one number per island and terrain version. The same file run with two versions of
 *                                the mod must print the same: islands that exist never change, also where nobody walked yet
 */
public class TerrainTest {

    static final long[] MADE = {500, 1500, 2500, 3500, 4500, 5500};   // before Pull #17, #17, #18, #19, #21, #27
    static final String[] ERA = {"before 17", "17", "18", "19", "21", "27"};
    /**
     * Pull #27: the same steps on real dates (from Dec 24, 2026 on). The dates above are so old that the looks, shores and caves
     * from before Pull #17 stay off, so they only prove that the oldest islands never change; players get what these make.
     */
    static final long DAY = 1798200000000L;
    static final int NEW = MADE.length - 1;

    static void dates(long from) throws Exception {
        String[][] since = {{"TERRAIN_V7", "0"}, {"CAVES_V9", "0"}, {"CAVE_POOLS", "0"}, {"TERRAIN_V17", "1000"}, {"TERRAIN_V18", "2000"},
                {"TERRAIN_V19", "3000"}, {"TERRAIN_V21", "4000"}, {"TERRAIN_V27", "5000"}};
        for (String[] s : since) {
            if (from == 0 && s[1].equals("0")) continue;   // as this test always had it
            try {
                Field f = SkyGrid.class.getDeclaredField(s[0] + "_SINCE_MILLIS");
                f.setAccessible(true);
                f.setLong(null, from + Long.parseLong(s[1]));
            } catch (NoSuchFieldException e) {
                // an older version of the mod
            }
        }
    }

    /** One line per island and date, side by side. */
    static List<String> hashes(long from, int eras) throws Exception {
        List<String> lines = Files.readAllLines(Path.of("tools/pull-22-tests/old-islands.txt"));
        return java.util.stream.IntStream.range(0, lines.size() * eras).parallel().mapToObj(k -> {
            int i = k / eras, e = k % eras;
            IslandSettings s = new Gson().fromJson(lines.get(i), IslandSettings.class).normalized();
            return s.primaryBiome() + " made " + ERA[e] + ": " + Long.toHexString(hash(shaper(s, i + 7L, from + MADE[e])));
        }).toList();
    }

    public static void main(String[] a) throws Exception {
        dates(0);
        BlockPalette.OFFLINE_KNOWN = new AllNames();
        if (a.length == 2 && a[0].equals("save")) {
            StringBuilder out = new StringBuilder();
            for (CuratedBiome b : CuratedBiome.values()) {
                for (int i = 0; i < 3; i++) out.append(new Gson().toJson(random(b, b.ordinal() * 10L + i))).append('\n');
            }
            Files.writeString(Path.of(a[1]), out);
            return;
        }
        if (a.length == 2 && a[0].equals("hash")) {
            int i = 0;
            for (String line : Files.readAllLines(Path.of(a[1]))) {
                IslandSettings s = new Gson().fromJson(line, IslandSettings.class).normalized();
                for (int e = 0; e < 4; e++) System.out.println(s.primaryBiome() + " made " + ERA[e] + ": " + Long.toHexString(hash(shaper(s, i + 7L, MADE[e]))));
                i++;
            }
            return;
        }
        if (a.length == 1 && a[0].equals("real")) {   // every step before Pull #27, on real dates
            dates(DAY);
            hashes(DAY, 5).forEach(System.out::println);
            return;
        }
        int broken = old();
        AtomicInteger bad = new AtomicInteger(broken), done = new AtomicInteger(), wet = new AtomicInteger(), asked = new AtomicInteger();
        dates(DAY);   // new islands as players get them
        java.util.stream.IntStream.range(0, CuratedBiome.values().length * 4).parallel().forEach(k0 -> {   // side by side
            CuratedBiome b = CuratedBiome.values()[k0 / 4];
            for (int i = k0 % 4; i == k0 % 4; i += 4) {
                IslandSettings s = random(b, 1000L + b.ordinal() * 10L + i);
                String what = b + " number " + i;
                try {
                    IslandShaper sh = shaper(s, 77L + i, DAY + MADE[NEW]);
                    done.incrementAndGet();
                    double[] at = sh.spawnPoint();
                    int x = (int) Math.floor(at[0]), y = (int) Math.floor(at[1]), z = (int) Math.floor(at[2]);
                    IslandShaper.Column c = sh.column(x, z);
                    if (c == null) throw new IllegalStateException("spawn is off the island");
                    // the player drops one block or two onto the grass
                    int ground = y - 1;
                    while (ground > y - 4 && !solid(sh, c, x, ground, z)) ground--;
                    if (!solid(sh, c, x, ground, z)) throw new IllegalStateException("nothing under the spawn " + x + " " + y + " " + z);
                    if (sh.hasFluid(c)) for (int k = ground; k <= y + 1; k++) if (sh.fluidAt(x, k, z, c) > 0) throw new IllegalStateException("spawn is in water");

                    for (int k = 0; k < 2; k++) {
                        if (solid(sh, c, x, y + k, z)) throw new IllegalStateException("a block in the player's way at spawn: " + name(sh.blockAt(x, y + k, z, c)));
                    }
                    long[] n = count(sh);
                    if (n[0] < 1000) throw new IllegalStateException("hardly any blocks: " + n[0]);
                    if (n[2] > 319 || n[3] < 0) throw new IllegalStateException("blocks outside the world: " + n[3] + " to " + n[2]);
                    boolean water = !String.valueOf(s.waterKind()).matches("NONE|DRY|FROZEN|ICE|null") && (s.riverCount() > 0 || s.lakeCount() > 0 || s.pondCount() > 0);
                    if (water) {
                        asked.incrementAndGet();
                        if (n[1] > 0) wet.incrementAndGet();
                        else System.out.println("note " + what + ": no water found, " + s);
                    }
                    if (i == 0 && hash(sh) != hash(shaper(s, 77L + i, DAY + MADE[NEW]))) throw new IllegalStateException("not the same twice");
                } catch (Exception e) {
                    bad.incrementAndGet();
                    System.out.println("FAIL " + what + ": " + e);
                    if (!(e instanceof IllegalStateException)) e.printStackTrace(System.out);
                }
            }
        });
        System.out.println((bad.get() == 0 ? "ok   " : "FAIL ") + done + " new islands in " + CuratedBiome.values().length + " biomes, " + bad + " wrong");
        System.out.println((wet.get() >= asked.get() * 9 / 10 ? "ok   " : "FAIL ") + "water on " + wet + " of the " + asked + " islands that ask for it");
        System.exit(bad.get() == 0 && wet.get() >= asked.get() * 9 / 10 ? 0 : 1);
    }

    /** Islands made by 0.12.0 (old-islands.txt) against what 0.12.0 built (old-islands-0.12.0.txt). */
    static int old() throws Exception {
        List<String> want = new ArrayList<>(Files.readAllLines(Path.of("tools/pull-22-tests/old-islands-0.12.0.txt")));
        List<String> got = new ArrayList<>(hashes(0, 4));
        int wrong = 0;
        // Pull #27: and every step up to Pull #26 on real dates, against what the 0.18.0 jar built
        want.addAll(Files.readAllLines(Path.of("tools/pull-22-tests/old-islands-0.18.0.txt")));
        dates(DAY);
        got.addAll(hashes(DAY, 5));
        for (int k = 0; k < Math.max(want.size(), got.size()); k++) {
            if (k < want.size() && k < got.size() && want.get(k).equals(got.get(k))) continue;
            wrong++;
            System.out.println("FAIL an old island changed: " + (k < got.size() ? got.get(k) : want.get(k)));
        }
        System.out.println((wrong == 0 ? "ok   " : "FAIL ") + got.size() + " older islands are the same as in 0.12.0 and 0.18.0");
        return wrong;
    }

    /** Pretends that every block name exists, so the result doesn't depend on a list of names. */
    static final class AllNames extends HashSet<String> {
        @Override
        public boolean contains(Object o) {
            return !String.valueOf(o).contains("Stalagmite");   // the game has no such block
        }
    }

    static IslandSettings random(CuratedBiome b, long seed) {
        Random r = new Random(seed);
        int w = 300 + r.nextInt(3) * 50;
        IslandSettings.Builder x = IslandSettings.random(r, w, w).toBuilder();
        x.width = w;
        x.primaryBiome = b;
        x.topElevationY = 160;
        return x.build().normalized();
    }

    static IslandShaper shaper(IslandSettings s, long seed, long made) {
        int tiles = (s.width() + 64) / SkyGrid.TILE_SIZE + 2;
        return new IslandShaper(new IslandPlot("p", "u", "n", 0, 0, tiles, s.width(), s.topElevationY(), seed, s.shape(), s.primaryBiome(),
                s.secondaryBiome(), s.hydrology(), new HashSet<>(), true, made, s, 0, 0));
    }

    static String name(int id) {
        return id >= 0 && id < BlockPalette.OFFLINE_NAMES.size() ? BlockPalette.OFFLINE_NAMES.get(id) : "?" + id;
    }

    static boolean empty(IslandShaper sh, IslandShaper.Column c, int x, int y, int z) {
        return sh.blockAt(x, y, z, c) == 0;
    }

    static boolean solid(IslandShaper sh, IslandShaper.Column c, int x, int y, int z) {
        String n = name(sh.blockAt(x, y, z, c));
        return !n.equals("Empty") && !n.startsWith("Plant_") || n.contains("Leaves");
    }

    /** {blocks, fluids, highest y, lowest y} of every 5th column. */
    static long[] count(IslandShaper sh) {
        long[] n = {0, 0, 0, 999};
        for (int x = sh.minX(); x <= sh.maxX(); x += 5) for (int z = sh.minZ(); z <= sh.maxZ(); z += 5) {
            IslandShaper.Column c = sh.column(x, z);
            if (c == null) continue;
            for (int y = c.minY; y <= c.maxY; y++) {
                if (sh.blockAt(x, y, z, c) != 0) {
                    n[0]++;
                    n[2] = Math.max(n[2], y);
                    n[3] = Math.min(n[3], y);
                } else if (sh.hasFluid(c) && sh.fluidAt(x, y, z, c) > 0) n[1]++;
            }
        }
        return n;
    }

    static long hash(IslandShaper sh) {
        long h = 17;
        for (int x = sh.minX(); x <= sh.maxX(); x += 5) for (int z = sh.minZ(); z <= sh.maxZ(); z += 3) {
            IslandShaper.Column c = sh.column(x, z);
            if (c == null) continue;
            for (int y = c.minY; y <= c.maxY; y++) {
                int id = sh.blockAt(x, y, z, c);
                h = h * 31 + (id == 0 ? 0 : name(id).hashCode());
                if (sh.hasFluid(c)) h = h * 31 + sh.fluidAt(x, y, z, c);
            }
        }
        double[] s = sh.spawnPoint();
        return h * 31 + Arrays.hashCode(s);
    }
}
