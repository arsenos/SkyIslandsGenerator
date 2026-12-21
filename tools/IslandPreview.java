package com.skyislands.worldgen;

import com.skyislands.grid.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/**
 * Offline island renderer: top-down hillshade, 3/4 view from above and 3/4 view from below,
 * coloured by block name. args: outDir prefix blockNamesFile [createdAtMillis]
 */
public class IslandPreview {

    record Case(CuratedBiome biome, int width, long seed) {}

    static final List<Case> CASES = List.of(
            new Case(CuratedBiome.EMERALD_FOREST, 400, 11L),
            new Case(CuratedBiome.TAIGA_HIGHLANDS, 700, 22L),
            new Case(CuratedBiome.DESERT_OASIS, 400, 33L),
            new Case(CuratedBiome.TROPICAL_JUNGLE, 1000, 44L),
            new Case(CuratedBiome.FROZEN_TUNDRA, 700, 55L),
            new Case(CuratedBiome.CRYSTAL_MYSTIC, 400, 66L));

    public static void main(String[] a) throws Exception {
        File out = new File(a[0]);
        out.mkdirs();
        String prefix = a[1];
        BlockPalette.OFFLINE_KNOWN = new HashSet<>(Files.readAllLines(Path.of(a[2])));
        long created = a.length > 3 ? Long.parseLong(a[3]) : System.currentTimeMillis();
        String only = System.getProperty("only");
        for (int ci = 0; ci < CASES.size(); ci++) {
            if (only != null && !only.contains(String.valueOf(ci))) continue;
            Case cs = CASES.get(ci);
            IslandSettings.Builder b = IslandSettings.random(new Random(cs.seed), cs.width, cs.width).toBuilder();
            b.width = cs.width;
            b.primaryBiome = cs.biome;
            b.topElevationY = 160;
            IslandSettings s = b.build().normalized();
            int tiles = (cs.width + 64) / SkyGrid.TILE_SIZE + 2;
            IslandPlot p = new IslandPlot("p", "u", "n", 0, 0, tiles, cs.width, 160, cs.seed,
                    s.shape(), s.primaryBiome(), null, s.hydrology(), null, false, created, s);
            long t0 = System.currentTimeMillis();
            render(new IslandShaper(p), s, out, prefix + "_" + ci + "_" + cs.biome.name().toLowerCase() + "_w" + cs.width);
            System.out.println("case " + ci + " " + cs + " shape=" + s.shape() + " rough=" + s.roughness() + " jag="
                    + s.edgeJaggedness() + " sats=" + s.satelliteCount() + " hydro=" + s.hydrology() + " mtn=" + s.mountainHeight()
                    + " spire=" + s.undersideSpireDepth() + " (" + (System.currentTimeMillis() - t0) + " ms)");
        }
    }

    static void render(IslandShaper sh, IslandSettings s, File out, String name) throws Exception {
        int x0 = sh.minX(), x1 = sh.maxX(), z0 = sh.minZ(), z1 = sh.maxZ();
        int span = Math.max(x1 - x0, z1 - z0) + 1;
        int st = Math.max(1, (int) Math.ceil(span / 420.0));
        int n = span / st + 1;
        int yLo = 0, yHi = 319;
        int ny = (yHi - yLo) / st + 1;
        short[] vox = new short[n * n * ny];
        int minJ = ny, maxJ = 0;
        int[] topJ = new int[n * n];
        int[] topY = new int[n * n];
        java.util.Arrays.fill(topJ, -1);
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < n; k++) {
                int x = x0 + i * st, z = z0 + k * st;
                IslandShaper.Column c = sh.column(x, z);
                if (c == null) continue;
                int hiY = Integer.MIN_VALUE;
                for (int y = Math.max(yLo, c.minY); y <= Math.min(yHi, c.maxY); y++) {
                    int id = sh.blockAt(x, y, z, c);
                    if (id == 0 && sh.hasFluid(c) && sh.fluidAt(x, y, z, c) > 0) id = -1;
                    if (id == 0) continue;
                    hiY = y;
                    if ((y - yLo) % st != 0 && id > 0 && !isPlant(id)) {
                        // keep thin layers visible when downsampling: snap to the nearest sampled row
                    }
                    int j = (y - yLo) / st;
                    int idx = (j * n + k) * n + i;
                    if (vox[idx] == 0 || (y - yLo) % st == 0) vox[idx] = (short) id;
                    minJ = Math.min(minJ, j);
                    maxJ = Math.max(maxJ, j);
                }
                if (hiY != Integer.MIN_VALUE) {
                    topY[k * n + i] = hiY;
                    topJ[k * n + i] = (hiY - yLo) / st;
                }
            }
        }
        int tint = BlockPalette.tintFor(s.primaryBiome());
        if (System.getProperty("underOnly") == null) {
            ImageIO.write(top(vox, topJ, topY, n, ny, tint, st), "png", new File(out, name + "_top.png"));
            ImageIO.write(iso(vox, n, ny, minJ, maxJ, tint, false), "png", new File(out, name + "_above.png"));
        }
        ImageIO.write(iso(vox, n, ny, minJ, maxJ, tint, true), "png", new File(out, name + "_below.png"));
        ImageIO.write(isoAbove(vox, n, ny, minJ, maxJ, tint, 1.0, 0xA9CCEA, 2, 1), "png", new File(out, name + "_side.png"));
        int lowest = yLo + minJ * st, highest = yLo + maxJ * st;
        System.out.println(name + ": Y " + lowest + ".." + highest + " stride " + st);
    }

    static BufferedImage top(short[] vox, int[] topJ, int[] topY, int n, int ny, int tint, int st) {
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        for (int k = 0; k < n; k++) {
            for (int i = 0; i < n; i++) {
                int j = topJ[k * n + i];
                if (j < 0) { img.setRGB(i, k, 0x9CC4E4); continue; }
                int id = vox[(j * n + k) * n + i];
                int c = color(id, tint);
                double hx = h(topY, n, i + 1, k) - h(topY, n, i - 1, k);
                double hz = h(topY, n, i, k + 1) - h(topY, n, i, k - 1);
                double nx = -hx / (2.0 * st), nz = -hz / (2.0 * st);
                double len = Math.sqrt(nx * nx + nz * nz + 1);
                double light = (nx * -0.5 + nz * -0.6 + 0.62) / len;
                img.setRGB(i, k, shade(c, Math.clamp(0.45 + 0.75 * light, 0.3, 1.25)));
            }
        }
        return img;
    }

    static double h(int[] topY, int n, int i, int k) {
        i = Math.clamp(i, 0, n - 1);
        k = Math.clamp(k, 0, n - 1);
        int v = topY[k * n + i];
        return v == 0 ? 60 : v;
    }

    static BufferedImage iso(short[] vox, int n, int ny, int minJ, int maxJ, int tint, boolean below) {
        if (below) {
            // view from below = view from above of the upside-down island, flipped back vertically
            short[] f = new short[vox.length];
            int plane = n * n;
            for (int j = 0; j < ny; j++) System.arraycopy(vox, j * plane, f, (ny - 1 - j) * plane, plane);
            BufferedImage up = isoAbove(f, n, ny, ny - 1 - maxJ, ny - 1 - minJ, tint, 0.78, 0x6F92B8);
            BufferedImage img = new BufferedImage(up.getWidth(), up.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < up.getHeight(); y++)
                for (int x = 0; x < up.getWidth(); x++) img.setRGB(x, up.getHeight() - 1 - y, up.getRGB(x, y));
            return img;
        }
        return isoAbove(vox, n, ny, minJ, maxJ, tint, 1.0, 0xA9CCEA);
    }

    static BufferedImage isoAbove(short[] vox, int n, int ny, int minJ, int maxJ, int tint, double light, int bg) {
        int P = n <= 220 ? 3 : 2;
        return isoAbove(vox, n, ny, minJ, maxJ, tint, light, bg, P, Math.max(1, P / 2));
    }

    static BufferedImage isoAbove(short[] vox, int n, int ny, int minJ, int maxJ, int tint, double light, int bg, int P, int hy) {
        int W = 2 * n * P + 4 * P;
        int yr = maxJ - minJ + 1;
        int H = n * hy * 2 + yr * P + 6 * P;
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) img.setRGB(x, y, bg);
        for (int sum = 0; sum <= 2 * (n - 1); sum++) {
            for (int j = minJ; j <= maxJ; j++) {
                for (int i = Math.max(0, sum - (n - 1)); i <= Math.min(n - 1, sum); i++) {
                    int k = sum - i;
                    int id = vox[(j * n + k) * n + i];
                    if (id == 0) continue;
                    boolean upOpen = j + 1 >= ny || vox[((j + 1) * n + k) * n + i] == 0;
                    boolean iOpen = i + 1 >= n || vox[(j * n + k) * n + i + 1] == 0;
                    boolean kOpen = k + 1 >= n || vox[(j * n + k + 1) * n + i] == 0;
                    if (!upOpen && !iOpen && !kOpen) continue;
                    int c = color(id, tint);
                    int sx = (i - k) * P + n * P + 2 * P;
                    int sy = (i + k) * hy + (maxJ - j) * P + 2 * P;
                    cube(img, sx, sy, P, hy, shade(c, light), shade(c, 0.82 * light), shade(c, 0.64 * light));
                }
            }
        }
        return img;
    }

    static void cube(BufferedImage img, int sx, int sy, int P, int hy, int top, int left, int right) {
        for (int dx = -P; dx < P; dx++) {
            double fx = Math.abs(dx + 0.5) / P;
            for (int dy = -hy; dy < hy + P; dy++) {
                int col;
                if (fx + Math.abs(dy + 0.5) / hy <= 1.0) col = top;
                else if (dy >= 0 && (dy < P || fx + Math.abs(dy + 0.5 - P) / hy <= 1.0)) col = dx < 0 ? left : right;
                else continue;
                int x = sx + dx, y = sy + dy;
                if (x >= 0 && y >= 0 && x < img.getWidth() && y < img.getHeight()) img.setRGB(x, y, col);
            }
        }
    }
    static int shade(int c, double f) {
        int r = Math.clamp((int) (((c >> 16) & 255) * f), 0, 255);
        int g = Math.clamp((int) (((c >> 8) & 255) * f), 0, 255);
        int b = Math.clamp((int) ((c & 255) * f), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    static boolean isPlant(int id) {
        String nm = name(id);
        return nm.startsWith("Plant_") && !nm.contains("Leaves");
    }

    static String name(int id) {
        return id <= 0 || id >= BlockPalette.OFFLINE_NAMES.size() ? "" : BlockPalette.OFFLINE_NAMES.get(id);
    }

    static int color(int id, int tint) {
        if (id < 0) return 0x2F6FD0;
        String nm = name(id);
        int t = tint & 0xFFFFFF;
        if (nm.contains("Leaves")) {
            if (nm.contains("Snow")) return 0xD8E8E0;
            if (nm.contains("Crystal")) return 0x60C8D8;
            if (nm.contains("Burnt")) return 0x3A3A30;
            return shade(t, 0.62);
        }
        if (nm.contains("Trunk") || nm.contains("Roots") || nm.contains("Wood_")) return 0x6A4A2C;
        if (nm.startsWith("Soil_Grass")) return t;
        if (nm.contains("Snow")) return 0xF2F6FA;
        if (nm.contains("Ice")) return 0xA6D4F0;
        if (nm.startsWith("Ore_")) return 0xC08A50;
        if (nm.contains("Crystal")) return 0xB070E0;
        if (nm.contains("Gravel")) return nm.contains("Sand") ? 0xB8A888 : nm.contains("Mossy") ? 0x7A8466 : 0x8C8680;
        if (nm.contains("Stalact")) return 0x5A5A60;
        if (nm.contains("Sandstone_Red") || nm.contains("Red")) return 0xB45A38;
        if (nm.contains("Sandstone")) return 0xD2B47C;
        if (nm.contains("Sand")) return 0xE6D49A;
        if (nm.contains("Gravel")) return 0x8C8680;
        if (nm.contains("Ash")) return 0x5A5652;
        if (nm.contains("Mud")) return 0x4E3E2E;
        if (nm.contains("Dirt")) return 0x7A5636;
        if (nm.contains("Basalt") || nm.contains("Volcanic")) return 0x3C3A3C;
        if (nm.contains("Shale") || nm.contains("Slate")) return 0x5A5E64;
        if (nm.contains("Marble") || nm.contains("Quartz")) return 0xE4E2DC;
        if (nm.contains("Mossy") || nm.contains("Moss")) return 0x5E7A46;
        if (nm.contains("Cobble") || nm.contains("Brick") || nm.contains("Pillar")) return 0x8A8A86;
        if (nm.contains("Calcite") || nm.contains("Chalk")) return 0xDAD6CC;
        if (nm.startsWith("Rock_") || nm.startsWith("Rubble")) return 0x86878A;
        if (nm.contains("Flower")) {
            if (nm.contains("Red")) return 0xD83030;
            if (nm.contains("Yellow")) return 0xF0D030;
            if (nm.contains("Blue") || nm.contains("Violet") || nm.contains("Purple")) return 0x7050E0;
            return 0xF070B0;
        }
        if (nm.contains("Cactus")) return 0x3E8A3A;
        if (nm.contains("Dead") || nm.contains("Dry") || nm.contains("Arid")) return 0xA08A58;
        if (nm.contains("Vine")) return 0x3E6E2A;
        if (nm.startsWith("Plant_")) return shade(t, 0.85);
        if (nm.contains("Barrier") || nm.contains("Glass")) return 0xBFD8F0;
        return 0xFF00FF;
    }
}
