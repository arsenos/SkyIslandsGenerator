package com.skyislands.worldgen;

import com.skyislands.grid.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/** Offline side-silhouette renderer. args: outDir prefix createdAtMillis */
public class UndersidePreview {
    public static void main(String[] a) throws Exception {
        String out = a[0], prefix = a[1];
        long created = Long.parseLong(a[2]);
        int[] widths = {400, 700, 1000};
        long[] seeds = {12345L, 987654321L, 4242L};
        double[] spires = {0.5, 0.2, 0.9};
        for (int w : widths) {
            for (int si = 0; si < seeds.length; si++) {
                long seed = seeds[si];
                IslandSettings s = IslandSettings.defaults(w, CuratedBiome.EMERALD_FOREST, 108).toBuilder().build();
                IslandSettings.Builder b = s.toBuilder();
                b.undersideSpireDepth = spires[si];
                b.mountainHeight = si == 1 ? 0.0 : 0.6;
                b.edgeJaggedness = 0.5;
                s = b.build().normalized();
                int tiles = (w + 64) / SkyGrid.TILE_SIZE + 2;
                IslandPlot p = new IslandPlot("p", "u", "n", 0, 0, tiles, w, 108, seed,
                        s.shape(), s.primaryBiome(), null, s.hydrology(), null, false, created, s);
                CreatorTerrain t = new CreatorTerrain(p, s);
                int x0 = t.minX(), x1 = t.maxX(), z0 = t.minZ(), z1 = t.maxZ();
                int W = x1 - x0 + 1, H = 300;
                int[] lo = new int[W], hi = new int[W], clo = new int[W], chi = new int[W];
                java.util.Arrays.fill(lo, Integer.MAX_VALUE); java.util.Arrays.fill(hi, Integer.MIN_VALUE);
                java.util.Arrays.fill(clo, Integer.MAX_VALUE); java.util.Arrays.fill(chi, Integer.MIN_VALUE);
                int czc = (z0 + z1) / 2;
                int minB = 999;
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z += 2) {
                        int[] g = t.debugGround(x, z);
                        if (g[0] == 0) continue;
                        int i = x - x0;
                        lo[i] = Math.min(lo[i], g[2]); hi[i] = Math.max(hi[i], g[1]);
                        minB = Math.min(minB, g[2]);
                        if (Math.abs(z - czc) <= 1) { clo[i] = Math.min(clo[i], g[2]); chi[i] = Math.max(chi[i], g[1]); }
                    }
                }
                BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) {
                    int wy = H - 1 - y;
                    int c = 0xBFD8F0;
                    if (wy <= CreatorTerrain.FLOOR_Y) c = 0x808080;
                    if (lo[x] <= wy && wy <= hi[x]) c = 0x6B5B4B;
                    if (clo[x] <= wy && wy <= chi[x]) c = 0x3A2F25;
                    img.setRGB(x, y, c);
                }
                String name = prefix + "_w" + w + "_s" + si + ".png";
                ImageIO.write(img, "png", new File(out, name));
                System.out.println(name + " minBottom=" + minB);
            }
        }
    }
}
