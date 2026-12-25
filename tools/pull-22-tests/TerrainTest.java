package com.skyislands.worldgen;

import com.google.gson.Gson;
import com.skyislands.grid.*;

import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;

/**
 * The terrain without the game.
 *  "TerrainTest"                 new islands in every biome with random settings: no error, a safe spawn, water where asked, same twice
 *  "TerrainTest save file"       writes 3 random islands per biome to a file (run it with the classes of an older version)
 *  "TerrainTest hash file"       prints one number per island and terrain version. The same file run with two versions of
 *                                the mod must print the same: islands that exist never change, also where nobody walked yet
 */
public class TerrainTest {

    static final long[] MADE = {500, 1500, 2500, 3500, 4500};   // before Pull #17, #17, #18, #19, #21
    static final String[] ERA = {"before 17", "17", "18", "19", "21"};

    public static void main(String[] a) throws Exception {
        String[][] since = {{"17", "1000"}, {"18", "2000"}, {"19", "3000"}, {"21", "4000"}};
        for (String[] s : since) {
            try {
                Field f = SkyGrid.class.getDeclaredField("TERRAIN_V" + s[0] + "_SINCE_MILLIS");
                f.setAccessible(true);
                f.setLong(null, Long.parseLong(s[1]));
            } catch (NoSuchFieldException e) {
                // an older version of the mod
            }
        }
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
        int bad = old(), done = 0, wet = 0, asked = 0;
        for (CuratedBiome b : CuratedBiome.values()) {
            for (int i = 0; i < 4; i++) {
                IslandSettings s = random(b, 1000L + b.ordinal() * 10L + i);
                String what = b + " number " + i;
                try {
                    IslandShaper sh = shaper(s, 77L + i, MADE[4]);
                    done++;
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
                        asked++;
                        if (n[1] > 0) wet++;
                        else System.out.println("note " + what + ": no water found, " + s);
                    }
                    if (i == 0 && hash(sh) != hash(shaper(s, 77L + i, MADE[4]))) throw new IllegalStateException("not the same twice");
                } catch (Exception e) {
                    bad++;
                    System.out.println("FAIL " + what + ": " + e);
                    if (!(e instanceof IllegalStateException)) e.printStackTrace(System.out);
                }
            }
        }
        System.out.println((bad == 0 ? "ok   " : "FAIL ") + done + " new islands in " + CuratedBiome.values().length + " biomes, " + bad + " wrong");
        System.out.println((wet >= asked * 9 / 10 ? "ok   " : "FAIL ") + "water on " + wet + " of the " + asked + " islands that ask for it");
        System.exit(bad == 0 && wet >= asked * 9 / 10 ? 0 : 1);
    }

    /** Islands made by 0.12.0 (old-islands.txt) against what 0.12.0 built (old-islands-0.12.0.txt). */
    static int old() throws Exception {
        List<String> want = Files.readAllLines(Path.of("tools/pull-22-tests/old-islands-0.12.0.txt"));
        List<String> got = new ArrayList<>();
        int i = 0, wrong = 0;
        for (String line : Files.readAllLines(Path.of("tools/pull-22-tests/old-islands.txt"))) {
            IslandSettings s = new Gson().fromJson(line, IslandSettings.class).normalized();
            for (int e = 0; e < 4; e++) got.add(s.primaryBiome() + " made " + ERA[e] + ": " + Long.toHexString(hash(shaper(s, i + 7L, MADE[e]))));
            i++;
        }
        for (int k = 0; k < Math.max(want.size(), got.size()); k++) {
            if (k < want.size() && k < got.size() && want.get(k).equals(got.get(k))) continue;
            wrong++;
            System.out.println("FAIL an old island changed: " + (k < got.size() ? got.get(k) : want.get(k)));
        }
        System.out.println((wrong == 0 ? "ok   " : "FAIL ") + got.size() + " older islands are the same as in 0.12.0");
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
