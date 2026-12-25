package com.skyislands.social;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.stream.IntStream;

import org.joml.Matrix4d;
import org.joml.Vector3d;

/**
 * Pull #30: draws "Show my border" from the player's eyes, with the very pieces the mod sends (BorderWalls). It's a drawing of
 * a made-up island, not the game: colors, places and sizes are right, the island and the light are not Hytale's.
 * Run: BorderPreview &lt;folder&gt;
 */
public class BorderPreview {
    static final int W = 1280, H = 720;
    record Ready(BorderWalls.Box box, Matrix4d back) {}

    static double noise(double x, double z, double s, int seed) {
        x /= s; z /= s;
        int xi = (int) Math.floor(x), zi = (int) Math.floor(z);
        double fx = x - xi, fz = z - zi; fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        return (r(xi, zi, seed) * (1 - fx) + r(xi + 1, zi, seed) * fx) * (1 - fz) + (r(xi, zi + 1, seed) * (1 - fx) + r(xi + 1, zi + 1, seed) * fx) * fz;
    }

    static double r(int x, int z, int s) {
        long h = x * 374761393L + z * 668265263L + s * 1274126177L; h = (h ^ (h >> 13)) * 1103515245L; h ^= h >> 16;
        return (h & 0xffff) / 65535.0;
    }

    /** The top block of the island here, or -999 for open sky. {@code half} is half the island's width. */
    static int top(int x, int z, double half) {
        double far = Math.hypot(x, z) / half, rim = 0.86 + 0.14 * noise(x, z, 22, 1);
        if (far > rim) return -999;
        int hills = (int) (noise(x, z, 26, 2) * 9 * Math.min(1, (rim - far) * 4));
        boolean tree = r(Math.floorDiv(x, 5), Math.floorDiv(z, 5), 7) > 0.93 && far < 0.8 && Math.floorMod(x, 5) < 3 && Math.floorMod(z, 5) < 3;
        return 100 + hills + (tree ? 6 : 0);
    }

    static Color mix(Color a, Color b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color((int) (a.getRed() * (1 - t) + b.getRed() * t), (int) (a.getGreen() * (1 - t) + b.getGreen() * t), (int) (a.getBlue() * (1 - t) + b.getBlue() * t));
    }

    static BufferedImage draw(int size, int margin, double px, double pz, double yaw, double pitch, boolean night) {
        double half = size / 2.0 - margin;
        int[] b = {-size / 2, -size / 2, -size / 2 + size - 1, -size / 2 + size - 1};
        int ground = top((int) Math.floor(px), (int) Math.floor(pz), half);
        double py = (ground < 0 ? 100 : ground) + 1;
        List<Ready> all = new ArrayList<>();
        for (BorderWalls.Box box : BorderWalls.around(b, px, py, pz)) all.add(new Ready(box, box.matrix().invert()));
        double ey = py + 1.62, f = W / 2.0 / Math.tan(Math.toRadians(45));
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Color up = night ? new Color(0x04051A) : new Color(0x4F93D8), low = night ? new Color(0x2A2668) : new Color(0xCFE6F5);
        IntStream.range(0, H).parallel().forEach(v -> {
            double[][] hits = new double[all.size() + 1][];
            for (int u = 0; u < W; u++) {
                double r = 0, g = 0, bl = 0;
                for (int k = 0; k < 2; k++) {
                    double dx = (u + 0.25 + 0.5 * k - W / 2.0) / f, dy = -(v + 0.25 + 0.5 * k - H / 2.0) / f, dz = 1;
                    double c = Math.cos(pitch), s = Math.sin(pitch), y1 = dy * c + dz * s, z1 = dz * c - dy * s;
                    double len = Math.sqrt(dx * dx + y1 * y1 + z1 * z1), X = (dx * Math.cos(yaw) + z1 * Math.sin(yaw)) / len, Y = y1 / len, Z = (z1 * Math.cos(yaw) - dx * Math.sin(yaw)) / len;
                    Color back = mix(low, up, Math.max(0, Y) * 1.6);
                    if (night && r((int) (u / 2), (int) (v / 2), 99) > 0.9992) back = new Color(0xFFF3D0);
                    // the island: from column to column along the ray
                    double far = 1e9;
                    int cx = (int) Math.floor(px), cz = (int) Math.floor(pz), sx = X > 0 ? 1 : -1, sz = Z > 0 ? 1 : -1;
                    double tx = Math.abs(X) < 1e-9 ? 1e9 : ((X > 0 ? cx + 1 : cx) - px) / X, tz = Math.abs(Z) < 1e-9 ? 1e9 : ((Z > 0 ? cz + 1 : cz) - pz) / Z, t = 0;
                    boolean side = false, alongX = false;
                    for (int n = 0; n < 900 && t < 700; n++) {
                        int h = top(cx, cz, half);
                        double out = Math.min(tx, tz), yIn = ey + Y * t, yOut = ey + Y * out;
                        if (h > -999) {
                            double floor = h + 1, bottom = floor - 14;
                            double at = -1; boolean onTop = false;
                            if (yIn < floor && yIn > bottom && n > 0) at = t;
                            else if (yIn >= floor && yOut < floor) { at = (floor - ey) / Y; onTop = true; }
                            if (at >= 0) {
                                far = at;
                                double yy = ey + Y * at, shade = 0.86 + 0.14 * r(cx, cz, 5);
                                boolean leaf = h - 100 >= 6 && top(cx + 3, cz, half) < h - 3 | top(cx, cz + 3, half) < h - 3;
                                Color col = leaf ? new Color(0x3F7F35) : onTop || floor - yy < 1 ? new Color(0x6FA944) : floor - yy < 4 ? new Color(0x8A6238) : new Color(0x7D7D86);
                                if (!onTop) shade *= alongX ? 0.72 : 0.84;
                                if (night) shade *= 0.38;
                                back = mix(new Color((int) (col.getRed() * shade), (int) (col.getGreen() * shade), (int) (col.getBlue() * shade)), low, far / 900);
                                break;
                            }
                        }
                        t = out;
                        if (tx < tz) { cx += sx; tx += 1 / Math.abs(X); alongX = true; } else { cz += sz; tz += 1 / Math.abs(Z); alongX = false; }
                    }
                    int count = 0;
                    Vector3d o = new Vector3d(), d = new Vector3d();
                    for (Ready q : all) {
                        q.back.transformPosition(px, ey, pz, o); q.back.transformDirection(X, Y, Z, d);
                        double in = -1e9, ex = 1e9;
                        for (int i = 0; i < 3; i++) {
                            double oo = o.get(i), dd = d.get(i);
                            if (Math.abs(dd) < 1e-12) { if (Math.abs(oo) > 0.5) in = 1e9; continue; }
                            double p1 = (-0.5 - oo) / dd, p2 = (0.5 - oo) / dd;
                            in = Math.max(in, Math.min(p1, p2)); ex = Math.min(ex, Math.max(p1, p2));
                        }
                        if (in > ex || ex < 0 || in > far) continue;
                        hits[count++] = new double[]{Math.max(0, in), q.box.color(), q.box.opacity()};
                    }
                    Arrays.sort(hits, 0, count, Comparator.comparingDouble(h -> h[0]));
                    double seen = 1;
                    for (int i = 0; i < count && seen > 0.01; i++) {
                        int col = (int) hits[i][1]; double op = hits[i][2] * seen;
                        r += (col >> 16 & 255) * op; g += (col >> 8 & 255) * op; bl += (col & 255) * op; seen -= op;
                    }
                    r += back.getRed() * seen; g += back.getGreen() * seen; bl += back.getBlue() * seen;
                }
                img.setRGB(u, v, (int) Math.min(255, r / 2) << 16 | (int) Math.min(255, g / 2) << 8 | (int) Math.min(255, bl / 2));
            }
        });
        return img;
    }

    public static void main(String[] a) throws Exception {
        long t0 = System.currentTimeMillis();
        File dir = new File(a[0]);
        dir.mkdirs();
        // near an edge (17 blocks, like Sam's own try), by day; then from the middle of the island, by night; then a corner
        ImageIO.write(draw(160, 16, 6, 63, 0.35, 0.03, false), "png", new File(dir, "border 1 near the edge.png"));
        ImageIO.write(draw(160, 16, 4, -6, 0.6, 0.02, true), "png", new File(dir, "border 2 from the middle at night.png"));
        ImageIO.write(draw(400, 24, -90, -110, -2.45, 0.02, false), "png", new File(dir, "border 3 big island.png"));
        System.out.println("3 pictures, " + (System.currentTimeMillis() - t0) / 1000 + " s");
    }
}
