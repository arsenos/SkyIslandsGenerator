import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.SkyGrid;
import com.skyislands.worldgen.BlockPalette;
import com.skyislands.worldgen.IslandShaper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Pull #27: makes islands without the game and draws a piece of them: one Clockwork structure, or a cliff with veins. Also
 * counts the vein blocks. Arguments: output folder. Run it with the mod's classes and the server jar on the class path.
 */
public class LandPreview {
    static final int SIDE = 44;

    public static void main(String[] a) throws Exception {
        for (String v : new String[]{"TERRAIN_V7", "CAVES_V9", "CAVE_POOLS", "TERRAIN_V17", "TERRAIN_V18", "TERRAIN_V19", "TERRAIN_V21", "TERRAIN_V27"}) {
            SkyGrid.class.getField(v + "_SINCE_MILLIS").setLong(null, 1);
        }
        BlockPalette.OFFLINE_KNOWN = new HashSet<>() {
            @Override
            public boolean contains(Object o) {
                return !String.valueOf(o).contains("Stalagmite");
            }
        };
        File out = new File(a[0]);
        out.mkdirs();
        IslandSettings.Ruins tower = IslandSettings.Ruins.CLOCKWORK_TOWERS, gears = IslandSettings.Ruins.GIANT_GEARS, none = IslandSettings.Ruins.NONE;
        List<Callable<Void>> all = List.of(
                () -> draw(new File(out, "tower.png"), CuratedBiome.EMERALD_FOREST, tower, 0, 5L, "Metal_"),
                () -> draw(new File(out, "tower-broken.png"), CuratedBiome.AUTUMN_FOREST, tower, 0.6, 6L, "Metal_"),
                () -> draw(new File(out, "gears.png"), CuratedBiome.EMERALD_FOREST, gears, 0, 7L, "Metal_"),
                () -> draw(new File(out, "gears-broken.png"), CuratedBiome.AUTUMN_FOREST, gears, 0.6, 10L, "Metal_"),
                () -> draw(new File(out, "veins.png"), CuratedBiome.EMERALD_FOREST, none, 0, 9L, "Rock_Sandstone_Red"),
                () -> draw(new File(out, "veins2.png"), CuratedBiome.TAIGA_HIGHLANDS, none, 0, 12L, "Rock_Sandstone_Red"));
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            for (Future<Void> f : pool.invokeAll(all)) f.get();
        }
    }

    static Void draw(File f, CuratedBiome biome, IslandSettings.Ruins kind, double decay, long seed, String look) throws Exception {
        IslandSettings.Builder b = IslandSettings.random(new Random(seed), 300, 300).toBuilder();
        b.width = 300;
        b.primaryBiome = biome;
        b.topElevationY = 160;
        b.ruins = kind;
        b.ruins2 = IslandSettings.Ruins.NONE;
        b.ruinAmount = 0.5;
        b.ruinDecay = decay;
        IslandSettings s = b.build().normalized();
        IslandShaper sh = new IslandShaper(new IslandPlot("p", "u", "n", 0, 0, 300 / SkyGrid.TILE_SIZE + 3, 300, 160, seed, s.shape(), s.primaryBiome(),
                null, s.hydrology(), new HashSet<>(), true, 1798200000000L, s, 0, 0));   // a real date: an older one gets the old looks
        // the 11 by 11 spot with the most of what we look for
        int w = sh.maxX() - sh.minX() + 1, d = sh.maxZ() - sh.minZ() + 1;
        int[][] n = new int[w / 11 + 1][d / 11 + 1];
        int rock = 0, crystal = 0, bx = 0, bz = 0;
        for (int x = sh.minX(); x <= sh.maxX(); x++) for (int z = sh.minZ(); z <= sh.maxZ(); z++) {
            IslandShaper.Column c = sh.column(x, z);
            if (c == null) continue;
            for (int y = c.minY; y <= c.maxY; y++) {
                String name = name(sh.blockAt(x, y, z, c));
                if (name.equals("Rock_Sandstone_Red")) rock++;
                if (name.startsWith("Rock_Crystal_") && kind == IslandSettings.Ruins.NONE) crystal++;
                if (!name.startsWith(look)) continue;
                // veins: only the ones you see from the south-east, with nothing in front
                if (look.startsWith("Rock") && !(open(sh, x + 1, y, z) && open(sh, x + 6, y, z) && open(sh, x + 14, y, z + 14)
                        || open(sh, x, y, z + 1) && open(sh, x, y, z + 6) && open(sh, x + 14, y, z + 14))) continue;
                int i = (x - sh.minX()) / 11, k = (z - sh.minZ()) / 11;
                n[i][k]++;
                if (n[i][k] > n[bx][bz]) {
                    bx = i;
                    bz = k;
                }
            }
        }
        System.out.println(f.getName() + ": " + biome + ", copper-colored rock " + rock + ", crystals " + crystal + ", most in one spot " + n[bx][bz]);
        int cx = sh.minX() + bx * 11 + 5, cz = sh.minZ() + bz * 11 + 5, p = 12;
        int lo = 400, hi = 0;
        int[][][] v = new int[SIDE][320][SIDE];
        for (int i = 0; i < SIDE; i++) for (int k = 0; k < SIDE; k++) {
            IslandShaper.Column c = sh.column(cx - SIDE / 2 + i, cz - SIDE / 2 + k);
            if (c == null) continue;
            for (int y = c.minY; y <= c.maxY; y++) {
                int id = sh.blockAt(cx - SIDE / 2 + i, y, cz - SIDE / 2 + k, c);
                String name = name(id);
                if (id == 0 || name.startsWith("Plant_") && !name.contains("Leaves")) continue;
                if (!look.startsWith("Rock") && (name.contains("Leaves") || name.contains("Trunk"))) continue;   // trees hide the building
                v[i][y][k] = id;
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
            }
        }
        lo = Math.max(lo, hi - 46);
        BufferedImage img = new BufferedImage(SIDE * 2 * p + 20, SIDE * p + (hi - lo + 2) * p + 20, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < img.getWidth(); i++) for (int k = 0; k < img.getHeight(); k++) img.setRGB(i, k, 0x7FA6D8);
        java.awt.Graphics2D g = img.createGraphics();
        for (int y = lo; y <= hi; y++) for (int i = 0; i < SIDE; i++) for (int k = 0; k < SIDE; k++) {
            int id = v[i][y][k];
            if (id == 0) continue;
            boolean top = y == hi || v[i][y + 1][k] == 0, left = k == SIDE - 1 || v[i][y][k + 1] == 0, right = i == SIDE - 1 || v[i + 1][y][k] == 0;
            if (!top && !left && !right) continue;
            int sx = (i - k) * p + SIDE * p + 10, sy = (i + k) * p / 2 + (hi - y) * p + 10, c = color(name(id));
            if (top) fill(g, c, 1, sx, sy, sx + p, sy + p / 2, sx, sy + p, sx - p, sy + p / 2);
            if (left) fill(g, c, 0.8, sx - p, sy + p / 2, sx, sy + p, sx, sy + 2 * p, sx - p, sy + p + p / 2);
            if (right) fill(g, c, 0.62, sx + p, sy + p / 2, sx, sy + p, sx, sy + 2 * p, sx + p, sy + p + p / 2);
        }
        g.dispose();
        ImageIO.write(img, "png", f);
        return null;
    }

    static boolean open(IslandShaper sh, int x, int y, int z) {
        IslandShaper.Column c = sh.column(x, z);
        return c == null || y < c.minY || y > c.maxY || sh.blockAt(x, y, z, c) == 0;
    }

    static void fill(java.awt.Graphics2D g, int c, double light, int... q) {
        g.setColor(new java.awt.Color((int) ((c >> 16 & 255) * light), (int) ((c >> 8 & 255) * light), (int) ((c & 255) * light)));
        g.fillPolygon(new int[]{q[0], q[2], q[4], q[6]}, new int[]{q[1], q[3], q[5], q[7]}, 4);
    }

    static String name(int id) {
        return id >= 0 && id < BlockPalette.OFFLINE_NAMES.size() ? BlockPalette.OFFLINE_NAMES.get(id) : "?";
    }

    static int color(String n) {
        if (n.startsWith("Metal_Orbis")) return 0x8A4030;
        if (n.startsWith("Metal_Copper_Dec")) return 0xA8582C;
        if (n.startsWith("Metal_")) return 0xD0703A;
        if (n.startsWith("Rock_Gold")) return 0xF0B848;
        if (n.contains("Crystal_Purple")) return 0xB04FE0;
        if (n.contains("Crystal_Cyan")) return 0x36C8F4;
        if (n.contains("Crystal")) return 0xD8A0F0;
        if (n.contains("Sandstone_Red")) return 0xA9522F;
        if (n.contains("Leaves")) return 0x3E7A34;
        if (n.startsWith("Soil_Grass")) return 0x6FA548;
        if (n.contains("Sand")) return 0xDCC98A;
        if (n.startsWith("Soil_Gravel")) return 0x9A9488;
        if (n.startsWith("Soil_")) return 0x7A5A3C;
        if (n.contains("Shale") || n.contains("Slate")) return 0x4A5458;
        if (n.startsWith("Rock_")) return 0x8D8F80;
        return 0x9C7B50;
    }
}
