package com.skyislands.worldgen;

import com.skyislands.grid.HydrologyMode;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.IslandShapePreset;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pull #18: the land options of the island creator. Mountains (number, size, shape, layout), ravines, cave entrances,
 * boulders, grass and flower patches, hanging plants and the spawn area. {@link CreatorTerrain} owns one of these for
 * islands made since Pull #18 (SkyGrid.TERRAIN_V18_SINCE_MILLIS) and none for older ones, whose terrain stays the same.
 *
 * Like the rest of the terrain it only depends on the seed, the settings and island-local coordinates, so the same code
 * gives the same island anywhere. Everything is planned while the CreatorTerrain is constructed and only read after.
 */
final class LandV18 {

    private final CreatorTerrain t;
    private final IslandSettings s;
    private final long seed;

    LandV18(@Nonnull CreatorTerrain t, @Nonnull IslandSettings s, long seed) {
        this.t = t;
        this.s = s;
        this.seed = seed;
        double size = s.boulderSize();
        rockMax = 1.2 + 7.3 * size;
        rockCell = (int) Math.ceil(2.3 * rockMax + 4);
    }

    private static double smooth(double v) {
        double c = Math.clamp(v, 0.0, 1.0);
        return c * c * (3 - 2 * c);
    }

    // ================================================================== mountains
    /** Centre, radius, height in blocks, and an offset that gives each its own noise. */
    private record Mountain(double x, double z, double r, double h, double off) {}

    private Mountain[] mountains = new Mountain[0];

    /**
     * Places exactly as many mountains as asked, in the chosen layout. {@code amp} is the height slider in blocks.
     * Returns the height of the tallest one (a narrow mountain can't be as tall as a wide one).
     */
    double planMountains(double amp) {
        if (amp <= 0) return 0;
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x18A0L);
        int n = s.mountainCount();
        double size = s.mountainSize();
        List<double[]> at = new ArrayList<>();   // x, z, radius
        double R = t.mainR;
        double dir = rnd.nextDouble() * Math.PI * 2, ux = Math.cos(dir), uz = Math.sin(dir);
        double r1 = R * (0.16 + 0.44 * size) / Math.pow(n, 0.3);
        IslandSettings.MountainLayout layout = s.mountainLayout();
        if (t.shape == IslandShapePreset.ARCHIPELAGO_CLUSTER) {
            planOnIslets(at, n, size, layout, ux, uz);
        } else {
            switch (layout) {
                case ONE_CENTER -> at.add(new double[]{(rnd.nextDouble() - 0.5) * 0.08 * R, (rnd.nextDouble() - 0.5) * 0.08 * R, R * (0.2 + 0.5 * size)});
                case CLUSTER_CENTER -> cluster(at, rnd, n, r1, 0, 0, 0.82 * R);
                case CLUSTER_SIDE -> cluster(at, rnd, n, r1, ux * R * 0.42, uz * R * 0.42, 0.56 * R);
                case RING -> {
                    double d = 0.55 * R, r = n < 2 ? r1 : Math.min(r1 * 1.1, Math.PI * d / n * 1.25);
                    for (int i = 0; i < n; i++) {
                        double a = dir + i * Math.PI * 2 / n + (rnd.nextDouble() - 0.5) * 0.25;
                        at.add(new double[]{Math.cos(a) * d, Math.sin(a) * d, r * (0.85 + 0.3 * rnd.nextDouble())});
                    }
                }
                case RANGE_CENTER, RANGE_SIDE -> {
                    double off = layout == IslandSettings.MountainLayout.RANGE_SIDE ? 0.45 * R : 0;
                    double half = off > 0 ? 0.58 * R : 0.66 * R;
                    double step = n > 1 ? 2 * half / (n - 1) : 0;
                    double r = n > 1 ? Math.clamp(r1, step * 0.6, Math.max(step * 0.6, step * 1.4)) : r1;
                    for (int i = 0; i < n; i++) {
                        double along = n > 1 ? -half + i * step : 0;
                        double side = off + (rnd.nextDouble() - 0.5) * 0.16 * R;
                        at.add(new double[]{ux * side - uz * along, uz * side + ux * along, Math.min(r, 0.6 * R) * (0.85 + 0.3 * rnd.nextDouble())});
                    }
                }
                case TWO_SIDES -> {
                    for (int i = 0; i < n; i++) {
                        int sideN = (n + (i % 2 == 0 ? 1 : 0)) / 2, k = i / 2;
                        double side = (i % 2 == 0 ? 1 : -1) * 0.5 * R;
                        double along = sideN < 2 ? 0 : (k / (double) (sideN - 1) - 0.5) * 0.9 * R;
                        double r = Math.min(r1, 0.42 * R);
                        at.add(new double[]{ux * side - uz * along, uz * side + ux * along, r * (0.85 + 0.3 * rnd.nextDouble())});
                    }
                }
                // Pull #21
                case NORTH_SIDE, EAST_SIDE, SOUTH_SIDE, WEST_SIDE -> {
                    double[] q = side(layout.ordinal() - IslandSettings.MountainLayout.NORTH_SIDE.ordinal());
                    cluster(at, rnd, n, r1, q[0] * R * 0.46, q[1] * R * 0.46, 0.52 * R);
                }
                case HALF_RING -> {
                    double d = 0.56 * R, r = n < 2 ? r1 : Math.clamp(Math.PI * d / n * 0.95, Math.min(r1 * 0.8, 0.3 * R), 0.42 * R);
                    for (int i = 0; i < n; i++) {
                        double a = dir + (n < 2 ? 0 : (i / (n - 1.0) - 0.5) * Math.PI * 1.02) + (rnd.nextDouble() - 0.5) * 0.12;
                        at.add(new double[]{Math.cos(a) * d, Math.sin(a) * d, r * (0.85 + 0.3 * rnd.nextDouble())});
                    }
                }
                case BIG_AND_SMALL -> {
                    double big = R * (0.24 + 0.3 * size), off = 0.12 * R * rnd.nextDouble();
                    double small = Math.min(big * 0.5, R * 0.2), bx = ux * off, bz = uz * off;
                    at.add(new double[]{bx, bz, big, 1});
                    for (int i = 1; i < n; i++) {
                        double a = dir + i * Math.PI * 2 / (n - 1) + (rnd.nextDouble() - 0.5) * 0.4;
                        double d = Math.min(0.74 * R, big + small * (0.75 + 0.6 * rnd.nextDouble()));
                        at.add(new double[]{bx + Math.cos(a) * d, bz + Math.sin(a) * d, small * (0.8 + 0.4 * rnd.nextDouble()), 0.3 + 0.2 * rnd.nextDouble()});
                    }
                }
                case TALL_TO_LOW -> {
                    double half = 0.62 * R, step = n > 1 ? 2 * half / (n - 1) : 0;
                    double r = Math.min(n > 1 ? Math.clamp(r1, step * 0.7, Math.max(step * 0.7, step * 1.3)) : r1, 0.55 * R);
                    for (int i = 0; i < n; i++) {
                        double f = n > 1 ? i / (n - 1.0) : 0, along = n > 1 ? -half + i * step : 0, side = (rnd.nextDouble() - 0.5) * 0.12 * R;
                        at.add(new double[]{ux * along - uz * side, uz * along + ux * side, r * (1.1 - 0.5 * f), 1 - 0.78 * f});
                    }
                }
                default -> {   // SCATTERED: each one goes to the emptiest of a few random spots
                    for (int i = 0; i < n; i++) {
                        double bx = 0, bz = 0, bestD = -1;
                        for (int k = 0; k < 14; k++) {
                            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * 0.66 * R;
                            double x = Math.cos(a) * d, z = Math.sin(a) * d, near = R;
                            for (double[] o : at) near = Math.min(near, Math.hypot(o[0] - x, o[1] - z));
                            if (near > bestD) { bestD = near; bx = x; bz = z; }
                            if (at.isEmpty()) break;
                        }
                        at.add(new double[]{bx, bz, r1 * (0.75 + 0.5 * rnd.nextDouble())});
                    }
                }
            }
            for (double[] m : at) {   // off the coast (crescents, ragged edges): move it in to where it fits
                m[0] += t.bodyX;
                m[1] += t.bodyZ;
                for (int k = 0; k < 12 && inland(m[0], m[1]) < 0.22; k++) {
                    m[0] += (t.bodyX - m[0]) * 0.15;
                    m[1] += (t.bodyZ - m[1]) * 0.15;
                }
            }
        }
        double steep = switch (s.mountainShape()) {
            case SHARP -> 3.4;
            case FLAT_TOP, CRATER, ROUNDED -> 1.9;
            default -> 2.4;
        };
        mountains = new Mountain[at.size()];
        double tallest = 0;
        for (int i = 0; i < mountains.length; i++) {
            double[] m = at.get(i);
            double r = Math.max(8, m[2]);
            double h = Math.min(amp * (m.length > 3 ? m[3] : i == 0 ? 1 : 0.68 + 0.3 * rnd.nextDouble()), r * steep);
            mountains[i] = new Mountain(m[0], m[1], r, h, 40 + 23.7 * i);
            tallest = Math.max(tallest, h);
        }
        return tallest;
    }

    /** {@code n} mountains shoulder to shoulder around (x, z), the whole group within {@code fit} of it. */
    private static void cluster(List<double[]> at, SplittableRandom rnd, int n, double r, double x, double z, double fit) {
        int ring = n >= 6 ? n - 1 : n;   // 6 or more: one stands in the middle of the others
        double ringR = n < 2 ? 0 : 0.95 * r / (2 * Math.sin(Math.PI / Math.max(2, ring)));
        double k = Math.min(1, fit / (ringR + r));
        double a0 = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < ring; i++) {
            double a = a0 + i * Math.PI * 2 / ring + (rnd.nextDouble() - 0.5) * 0.35;
            double d = ringR * k * (0.88 + 0.24 * rnd.nextDouble());
            at.add(new double[]{x + Math.cos(a) * d, z + Math.sin(a) * d, r * k * (0.85 + 0.3 * rnd.nextDouble())});
        }
        if (ring < n) at.add(0, new double[]{x, z, r * k * 1.1});
    }

    /** Cluster of islets: a mountain can only stand on an islet, so each takes one (at most one per islet). */
    private void planOnIslets(List<double[]> at, int n, double size, IslandSettings.MountainLayout layout, double ux, double uz) {
        List<CreatorTerrain.Blob> order = new ArrayList<>(Arrays.asList(t.blobs));
        CreatorTerrain.Blob home = t.blobs[0];
        java.util.function.ToDoubleFunction<CreatorTerrain.Blob> rank = switch (layout) {
            case CLUSTER_SIDE, RANGE_SIDE -> b -> -(b.x() * ux + b.z() * uz) - b.r();
            case TWO_SIDES -> b -> -Math.abs(b.x() * ux + b.z() * uz) - b.r();
            case RANGE_CENTER -> b -> Math.abs(b.x() * ux + b.z() * uz) - b.r();
            case CLUSTER_CENTER, ONE_CENTER -> b -> Math.hypot(b.x() - home.x(), b.z() - home.z()) - b.r();
            case NORTH_SIDE, EAST_SIDE, SOUTH_SIDE, WEST_SIDE -> {
                double[] q = side(layout.ordinal() - IslandSettings.MountainLayout.NORTH_SIDE.ordinal());
                yield b -> -(b.x() * q[0] + b.z() * q[1]) - b.r();
            }
            default -> b -> -b.r();
        };
        order.sort(java.util.Comparator.comparingDouble(rank));
        for (int i = 0; i < n && i < order.size(); i++) {
            CreatorTerrain.Blob b = order.get(i);
            at.add(new double[]{b.x(), b.z(), b.r() * (0.4 + 0.45 * size)});
        }
    }

    /** Pull #21: the direction of a side of the island as {x, z}: 0 north, 1 east, 2 south, 3 west (north is up on the map). */
    static double[] side(int k) {
        return switch (k) {
            case 0 -> new double[]{0, -1};
            case 1 -> new double[]{1, 0};
            case 2 -> new double[]{0, 1};
            default -> new double[]{-1, 0};
        };
    }

    /** Pull #21: {x, z, radius} of every mountain, for the lakes, rivers and ponds that belong to one. */
    double[][] mountainSpots() {
        return Arrays.stream(mountains).map(m -> new double[]{m.x, m.z, m.r}).toArray(double[][]::new);
    }

    private double inland(double x, double z) {
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        t.shape((int) Math.round(x), (int) Math.round(z), g);
        return g.land ? g.t : 0;
    }

    /** Height the mountains add here, in blocks, before the fade towards the coast. */
    double lift(int x, int z) {
        double best = 0;
        double rug = s.mountainRuggedness();
        for (Mountain m : mountains) {
            double dx = x - m.x, dz = z - m.z;
            if (dx * dx + dz * dz > m.r * m.r * 2) continue;
            double w = m.r * (0.2 + 0.6 * rug), ws = m.r * 0.7;
            double wx = (t.warpN.fbm(x / ws + m.off, z / ws, 2) - 0.5) * w;
            double wz = (t.warpN.fbm(x / ws + 17.3, z / ws - 9.1 - m.off, 2) - 0.5) * w;
            double u = Math.hypot(dx + wx, dz + wz) / m.r;
            if (u >= 1) continue;
            double rs = Math.max(6, m.r * 0.3);
            double ridge = 1 - Math.abs(2 * t.mountainN.fbm(x / rs + m.off, z / rs - 5, 3) - 1);
            double v, bite = 0.6 * rug;   // bite: how much the ridges and gullies cut into the shape
            switch (s.mountainShape()) {
                case SHARP -> v = 0.3 * Math.pow(1 - u, 1.2) + 0.7 * Math.pow(1 - u, 3.6);
                case ROUNDED -> { v = (1 - u * u) * (1 - u * u); bite *= 0.5; }
                case FLAT_TOP -> { v = smooth((1 - u) / 0.42); if (u < 0.6) bite *= 0.15; }
                case CRATER -> {
                    double rim = 0.3;
                    v = u > rim ? Math.pow((1 - u) / (1 - rim), 1.6) : 1 - 0.42 * smooth(1 - u / rim);
                    bite *= 0.6;
                }
                case STEPPED -> {
                    double p = Math.pow(1 - u, 1.35) * 6, q = Math.floor(p);
                    v = (q + smooth((p - q - 0.68) / 0.32)) / 6;
                    bite *= 0.25;
                }
                default -> v = Math.pow(1 - u, 1.7);
            }
            best = Math.max(best, m.h * v * (1 - bite * (1 - ridge)));
        }
        return best;
    }

    /** 0 far from any mountain, 1 at the foot of one: where fallen rocks collect. */
    private double foot(double x, double z) {
        double best = 0;
        for (Mountain m : mountains) {
            double u = Math.hypot(x - m.x, z - m.z) / m.r;
            if (u > 0.45 && u < 1.35) best = Math.max(best, Math.min(1, Math.min(u - 0.45, 1.35 - u) * 5));
        }
        return best;
    }

    // ================================================================== ravines
    /** A cut along a (winding) line: start, direction, length; str = how deep it is every 3 blocks along it (0..1). */
    private static final class Ravine {
        double x, z, ux, uz, len, halfW, amp, k, phase, wob;
        float[] str;
    }

    private static final double RAVINE_STEP = 3.0;
    private Ravine[] ravines = new Ravine[0];
    private double netScale, netW;
    private boolean anyRavines;

    boolean hasRavines() { return anyRavines; }

    /** After water, spawn and ponds: a ravine closes before it reaches water, so nothing can drain into it. */
    void planRavines() {
        int n = s.ravineCount();
        if (n <= 0) return;
        double half = s.ravineWidth() / 2.0;
        double R = t.mainR;
        if (s.ravineStyle() == IslandSettings.RavineStyle.NETWORK) {
            // the canyons of "Shattered canyon": more of them = a tighter net
            netScale = Math.clamp(R * (1.05 - 0.09 * n), 30.0, 600.0);
            netW = Math.clamp(half * 0.62 / netScale, 0.012, 0.13);
            n = (n + 1) / 2;   // on some seeds the net alone hardly shows, so a few ravines are always cut through it
        }
        half = Math.min(half, R * 0.18);
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x18B0L);
        List<Ravine> list = new ArrayList<>();
        double a0 = rnd.nextDouble() * Math.PI * 2;
        boolean straight = s.ravineStyle() == IslandSettings.RavineStyle.STRAIGHT;
        for (int i = 0; i < n; i++) {
            double jitter = (rnd.nextDouble() - 0.5) * 0.5;
            if (s.ravineStyle() == IslandSettings.RavineStyle.FROM_MIDDLE) {
                double a = a0 + i * Math.PI * 2 / n + jitter * 0.6;
                double start = t.clearR + 6 + R * 0.05;
                list.add(ravine(rnd, t.bodyX + Math.cos(a) * start, t.bodyZ + Math.sin(a) * start, a, R * 1.15, half, 0.05 * R));
                continue;
            }
            double a = a0 + i * 2.399963 + jitter;   // golden angle: no two run side by side
            double len = R * (0.9 + 0.7 * rnd.nextDouble());
            double off = (n == 1 ? 0.3 * (rnd.nextDouble() - 0.5) : (i / (n - 1.0) - 0.5) * 1.1) * R;
            double mx = t.bodyX - Math.sin(a) * off, mz = t.bodyZ + Math.cos(a) * off;
            double x = mx - Math.cos(a) * len / 2, z = mz - Math.sin(a) * len / 2;
            Ravine main = ravine(rnd, x, z, a, len, half, straight ? 0.008 * R : 0.09 * R);
            list.add(main);
            if (s.ravineStyle() == IslandSettings.RavineStyle.FORKED) {
                for (int side = -1; side <= 1; side += 2) {
                    double sv = len * (0.35 + 0.3 * rnd.nextDouble()), l = lateral(main, sv);
                    double bx = main.x + main.ux * sv - main.uz * l, bz = main.z + main.uz * sv + main.ux * l;
                    double ba = a + side * (0.6 + 0.5 * rnd.nextDouble());
                    list.add(ravine(rnd, bx, bz, ba, len * (0.3 + 0.2 * rnd.nextDouble()), half * 0.65, 0.035 * R));
                }
            }
        }
        for (Ravine r : list) strengths(r);
        ravines = list.toArray(new Ravine[0]);
        anyRavines = true;
    }

    private static Ravine ravine(SplittableRandom rnd, double x, double z, double a, double len, double half, double amp) {
        Ravine r = new Ravine();
        r.x = x;
        r.z = z;
        r.ux = Math.cos(a);
        r.uz = Math.sin(a);
        r.len = len;
        r.halfW = half;
        r.amp = amp;
        r.k = Math.PI * 2 / Math.max(40, len * (0.55 + 0.35 * rnd.nextDouble()));
        r.phase = rnd.nextDouble() * Math.PI * 2;
        r.wob = rnd.nextDouble() * 90;
        return r;
    }

    /** How far the middle of the ravine is beside its straight line; 0 at the start, so branches join up. */
    private static double lateral(Ravine r, double sv) {
        return r.amp * (Math.sin(sv * r.k + r.phase) - Math.sin(r.phase));
    }

    private void strengths(Ravine r) {
        int n = (int) Math.ceil(r.len / RAVINE_STEP) + 2;
        float[] raw = new float[n];
        for (int i = 0; i < n; i++) {
            double sv = i * RAVINE_STEP, l = lateral(r, sv);
            boolean ok = true;
            for (int k = -2; k <= 2 && ok; k++) {
                double side = l + k * (r.halfW + 5) / 2;
                CreatorTerrain.Ground g = t.eval((int) Math.round(r.x + r.ux * sv - r.uz * side), (int) Math.round(r.z + r.uz * sv + r.ux * side));
                if (g.land && g.wet) ok = false;
            }
            raw[i] = ok ? (float) Math.min(1, (r.len - sv + 2) / 14) : 0;
        }
        // first widen the gaps, then soften them: the slope up to a closed part never reaches into the water
        float[] low = new float[n];
        for (int i = 0; i < n; i++) {
            float m = 1;
            for (int k = -2; k <= 2; k++) m = Math.min(m, raw[Math.clamp(i + k, 0, n - 1)]);
            low[i] = Math.max(0, m);
        }
        r.str = new float[n];
        for (int i = 0; i < n; i++) {
            float sum = 0;
            for (int k = -2; k <= 2; k++) sum += low[Math.clamp(i + k, 0, n - 1)];
            r.str[i] = sum / 5;
        }
    }

    /** 0 = no ravine here, 1 = its floor. */
    double ravineAt(int x, int z) {
        if (!anyRavines) return 0;
        double best = 0;
        if (netScale > 0) {
            double ws = netScale * 0.5;
            double wx = (t.warpN.fbm(x / ws, z / ws, 2) - 0.5) * netScale * 0.6;
            double wz = (t.warpN.fbm(x / ws + 31.7, z / ws - 12.3, 2) - 0.5) * netScale * 0.6;
            double n1 = t.canyonN.fbm((x + wx) / netScale, (z + wz) / netScale, 2);
            double n2 = t.canyonN.fbm((z - wz) / (netScale * 1.3) + 77, (x + wx) / (netScale * 1.3) - 33, 2);
            double c = Math.max(1 - Math.abs(n1 - 0.5) / netW, 1 - Math.abs(n2 - 0.5) / (netW * 0.8));
            if (c > 0) best = smooth(c * 1.7);
        }
        for (Ravine r : ravines) {
            double dx = x - r.x, dz = z - r.z;
            double sv = dx * r.ux + dz * r.uz;
            if (sv < 0 || sv > r.len) continue;
            double lat = dz * r.ux - dx * r.uz - lateral(r, sv);
            double slope = r.amp * r.k * Math.cos(sv * r.k + r.phase);
            double dist = Math.abs(lat) / Math.sqrt(1 + slope * slope);
            if (dist > r.halfW * 1.3) continue;
            double hw = r.halfW * (0.7 + 0.6 * t.shoreN.fbm(sv / 17.0 + r.wob, lat > 0 ? 3.5 : 9.5, 2));
            if (dist >= hw) continue;
            double p = sv / RAVINE_STEP;
            int i = (int) p;
            double str = r.str[i] + (r.str[Math.min(i + 1, r.str.length - 1)] - r.str[i]) * (p - i);
            best = Math.max(best, smooth((1 - dist / hw) * 2.4) * str);
        }
        return best;
    }

    /** Share of the ground's thickness a ravine cuts away: 100% on the slider leaves a floor a tenth as thick. */
    double ravineCut() {
        return 0.15 + 0.75 * s.ravineDepth();
    }

    // ================================================================== boulders
    /** (x, z) middle, y = the ground under it, r = radius; h = random bits for lean and turn. */
    record Rock(double x, double z, int y, double r, IslandSettings.BoulderStyle style, long h, int id, int moss) {
        int top() {
            return y + (int) Math.ceil(switch (style) {
                case POINTED -> r * 2.3 + 1;
                case STACKED -> r * 2.4 + 1;
                case SLABS -> r + 4;
                default -> r + 1;
            });
        }

        int low() { return y - (int) Math.ceil(r * 0.7) - 1; }
    }

    private static final Rock NO_ROCK = new Rock(0, 0, 0, 0, IslandSettings.BoulderStyle.ROUNDED, 0, 0, 0);
    private final double rockMax;
    private final int rockCell;
    private final ConcurrentHashMap<Long, Rock> rockCache = new ConcurrentHashMap<>();

    private Rock rock(int cx, int cz) {
        long k = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        Rock b = rockCache.get(k);
        if (b == null) {
            b = makeRock(cx, cz);
            rockCache.putIfAbsent(k, b);
        }
        return b;
    }

    private Rock makeRock(int cx, int cz) {
        double amount = s.boulderDensity();
        if (amount <= 0) return NO_ROCK;
        double roll = Noise.random01(seed ^ 0x18C0L, cx, cz);
        if (roll > Math.min(0.95, amount * 0.6 * 2.6)) return NO_ROCK;   // no layout makes it likelier than this
        long h = Noise.hash(seed ^ 0x18C1L, cx, cz);
        double x = cx * rockCell + 1.5 + (h & 0xFFFF) / 65536.0 * (rockCell - 3);
        double z = cz * rockCell + 1.5 + ((h >>> 16) & 0xFFFF) / 65536.0 * (rockCell - 3);
        CreatorTerrain.Ground g = t.eval((int) Math.floor(x), (int) Math.floor(z));
        if (!g.land || g.wet || g.plaza || g.ravine) return NO_ROCK;
        double where = 1;
        switch (s.boulderPlacement()) {
            case GROUPS -> where = 0.02 + 2.6 * smooth((t.forestN.fbm(x / 34.0 + 500, z / 34.0 - 500, 2) - 0.52) / 0.1);
            case NEAR_MOUNTAINS -> { if (mountains.length > 0) where = 0.04 + 2.4 * foot(x, z); }
            case COAST -> where = g.toEdge < Math.max(16, t.mainR * 0.16) ? 2.2 : 0.04;
            default -> { }
        }
        if (roll > Math.min(0.95, amount * 0.6 * where)) return NO_ROCK;
        double small = Noise.random01(seed ^ 0x18C2L, cx, cz);
        double r = Math.max(1.2, rockMax * (0.45 + 0.55 * small));
        if (g.toEdge < r * 0.6 + 2 || Math.hypot(x - t.spawnX, z - t.spawnZ) < t.clearR + r * 1.2 + 2) return NO_ROCK;
        if (t.extras.containsKey(CreatorTerrain.key((int) x, (int) z)) || t.nearRuin(x, z, r + 2) || mouthNear(x, z, r + 3)) return NO_ROCK;
        int y = g.top;
        for (int i = 0; i < 8; i++) {   // it sits on the lowest ground under it, so it never floats
            double a = i * Math.PI / 4;
            CreatorTerrain.Ground e = t.eval((int) Math.floor(x + Math.cos(a) * r * 0.8), (int) Math.floor(z + Math.sin(a) * r * 0.8));
            if (!e.land || e.wet || e.ravine) return NO_ROCK;
            y = Math.min(y, e.top);
        }
        if (g.top - y > r + 1) return NO_ROCK;
        BlockPalette.Decor dc = g.pal.decor;
        if (dc.boulder <= 0) return NO_ROCK;
        IslandSettings.BoulderStyle st = s.boulderStyle();
        if (st == IslandSettings.BoulderStyle.MIXED) st = IslandSettings.BoulderStyle.values()[(int) ((h >>> 40) % 6)];
        return new Rock(x, z, y, r, st, h, dc.boulder, dc.lush || st == IslandSettings.BoulderStyle.MOSSY ? dc.boulderMossy : dc.boulder);
    }

    /** The boulders that may cover this column. */
    List<Rock> rocksAt(int x, int z) {
        if (s.boulderDensity() <= 0) return List.of();
        List<Rock> out = List.of();
        int cx = Math.floorDiv(x, rockCell), cz = Math.floorDiv(z, rockCell);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                Rock b = rock(cx + i, cz + j);
                if (b.r <= 0 || Math.abs(b.x - x - 0.5) > b.r * 1.15 + 1 || Math.abs(b.z - z - 0.5) > b.r * 1.15 + 1) continue;
                if (out.isEmpty()) out = new ArrayList<>(2);
                out.add(b);
            }
        }
        return out;
    }

    /** True if a boulder stands within {@code pad} blocks (trees keep off them). */
    boolean rockNear(int x, int z, double pad) {
        for (Rock b : rocksAt(x, z)) if (Math.hypot(b.x - x - 0.5, b.z - z - 0.5) < b.r + pad) return true;
        return false;
    }

    /** The boulder's block at (x, y, z), or 0. */
    int rockBlock(Rock b, int x, int y, int z) {
        int id = rockPart(b, x, y, z);
        // Pull #21: the rounding can leave one corner block that touches nothing
        if (id > 0 && t.v21 && y > b.y + 1 && rockPart(b, x, y - 1, z) == 0 && rockPart(b, x, y + 1, z) == 0 && rockPart(b, x - 1, y, z) == 0
                && rockPart(b, x + 1, y, z) == 0 && rockPart(b, x, y, z - 1) == 0 && rockPart(b, x, y, z + 1) == 0) return 0;
        return id;
    }

    private int rockPart(Rock b, int x, int y, int z) {
        double dx = x + 0.5 - b.x, dz = z + 0.5 - b.z, dy = y - b.y;   // dy 1 = the first block above the ground
        double turn = ((b.h >>> 32) & 0xFF) / 256.0 * Math.PI * 2, c = Math.cos(turn), sn = Math.sin(turn);
        double px = dx * c + dz * sn, pz = dz * c - dx * sn;
        double lump = (t.hollowN.fbm3(x / (1.5 + b.r * 0.6), y / (1.5 + b.r * 0.6), z / (1.5 + b.r * 0.6), 2) - 0.5) * 0.7;
        boolean in;
        switch (b.style) {
            case POINTED -> {
                double hgt = b.r * 2.2, f = Math.max(0, dy) / hgt;
                if (f >= 1) return 0;
                double qx = px - Math.max(0, dy) * 0.22;   // leans to one side
                double rad = b.r * 0.72 * Math.pow(1 - f, 0.75) * (1 + lump * 0.5);
                in = Math.max(Math.max(Math.abs(qx), Math.abs(pz)), (Math.abs(qx) + Math.abs(pz)) * 0.74) <= Math.max(0.55, rad);
            }
            case STACKED -> {
                in = false;
                double base = -0.2 * b.r;
                double[] part = {0.88, 0.62, 0.4};
                for (int i = 0; i < 3 && !in; i++) {
                    double rr = Math.max(0.75, b.r * part[i]), ry = rr * 0.66;
                    double ox = (((b.h >>> (8 * i + 40)) & 0xF) / 15.0 - 0.5) * rr * 0.4;
                    double qx = px - ox, qy = dy - 0.5 - base - ry;
                    in = (qx * qx + pz * pz) / (rr * rr) + qy * qy / (ry * ry) <= 1 + lump * 0.4 || i == 0 && dy < base + ry && qx * qx + pz * pz <= rr * rr * 0.8;
                    base += 2 * ry * 0.9;
                }
            }
            case SLABS -> {
                double thick = 0.8 + 0.26 * b.r, tilt = 0.16;
                double q = px * px / (b.r * b.r) + pz * pz / (b.r * b.r * 0.5);
                double yy = dy - 0.5 - px * tilt;
                in = q <= 1 + lump && yy <= thick;
                double q2 = (px + b.r * 0.25) * (px + b.r * 0.25) / (b.r * b.r * 0.4) + pz * pz / (b.r * b.r * 0.3);
                in |= q2 <= 1 + lump && yy <= thick * 2 - 0.2;
            }
            default -> {
                double ry = b.r * 0.78, qy = dy - 0.5 - 0.15 * b.r;
                in = (dx * dx + dz * dz) / (b.r * b.r) + qy * qy / (ry * ry) <= 1 + lump;
                if (b.style == IslandSettings.BoulderStyle.SPLIT && dy > 0 && Math.abs(px + dy * 0.15) < Math.max(0.55, b.r * 0.13)) in = false;
            }
        }
        if (!in) return 0;
        if (b.moss == b.id) return b.id;
        double m = t.patchN.fbm3(x / 3.5, y / 3.5, z / 3.5, 2);
        return m > (b.style == IslandSettings.BoulderStyle.MOSSY ? 0.42 - 0.1 * Math.min(1, Math.max(0, dy) / b.r) : 0.6) ? b.moss : b.id;
    }

    // ================================================================== cave entrances
    /** One sloping passage from the surface down: balls along a path. The first {@code open} of them have little or no roof. */
    private static final class Shaft {
        double[] x, y, z, r;
        int open;
        double midX, midZ, reach;
        boolean joined;
    }

    private Shaft[] shafts = new Shaft[0];

    int entranceCount() { return shafts.length; }

    int joinedEntrances() { return (int) Arrays.stream(shafts).filter(q -> q.joined).count(); }

    double[][] entranceMouths() {
        return Arrays.stream(shafts).map(q -> new double[]{q.x[0], q.y[0], q.z[0]}).toArray(double[][]::new);
    }

    /**
     * Digs the cave entrances: open to the surface, sloping down, dry, away from the spawn, water and coast. With caves
     * on, one that runs into a tunnel is preferred; otherwise it ends in a small cave of its own.
     */
    void planEntrances() {
        int n = s.caveEntrances();
        if (n <= 0) return;
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x18D0L);
        List<Shaft> list = new ArrayList<>();
        boolean caves = s.caves() != IslandSettings.Caves.NONE;
        for (int i = 0; i < n; i++) {
            Shaft best = null;
            int most = t.v21 ? 700 : 220;   // Pull #21: from try 220 on, smaller ones for thin ground, closer together
            for (int tries = 0; tries < most; tries++) {
                if (tries >= 220 && best != null) break;
                double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * t.mainR * 0.85;
                double gap = tries < 100 ? Math.max(24, t.mainR * 0.3) : tries < 220 ? 18 : 14;
                double x = t.bodyX * 0.5 + Math.cos(a) * d, z = t.bodyZ * 0.5 + Math.sin(a) * d;
                if (tries >= 220 && t.blobs.length > 0) {   // on a cluster, aim at the islets and not between them
                    CreatorTerrain.Blob b = t.blobs[rnd.nextInt(t.blobs.length)];
                    double e = Math.sqrt(rnd.nextDouble()) * b.r() * 0.6;
                    x = b.x() + Math.cos(a) * e;
                    z = b.z() + Math.sin(a) * e;
                }
                Shaft q = dig(rnd, x, z, list, gap, caves, tries >= 220);
                if (q == null) continue;
                if (best == null || q.joined) best = q;
                if (!caves || q.joined || tries > 120) break;
            }
            if (best == null) break;   // no room for more
            list.add(best);
        }
        shafts = list.toArray(new Shaft[0]);
    }

    @Nullable
    private Shaft dig(SplittableRandom rnd, double x, double z, List<Shaft> others, double gap, boolean caves, boolean small) {
        int ix = (int) Math.round(x), iz = (int) Math.round(z);
        // cheap tests first
        if (Math.hypot(x - t.spawnX, z - t.spawnZ) < Math.max(t.clearR + 12, 28)) return null;
        for (Shaft o : others) if (Math.hypot(o.x[0] - x, o.z[0] - z) < gap) return null;
        CreatorTerrain.Ground g = t.eval(ix, iz);
        if (!g.land || g.wet || g.plaza || g.ravine || g.t < (small ? 0.05 : 0.12) || g.toEdge < (small ? 6 : 10)) return null;
        if (g.top - g.bottom < (small ? 12 : 18)) return null;
        // into the hillside if there is one, so it looks like a cave mouth and not like a pit
        double gx = 0, gz = 0;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            CreatorTerrain.Ground e = t.eval((int) Math.round(x + Math.cos(a) * (small ? 5 : 7)), (int) Math.round(z + Math.sin(a) * (small ? 5 : 7)));
            if (!e.land || e.wet) return null;
            gx += Math.cos(a) * e.top;
            gz += Math.sin(a) * e.top;
        }
        double rise = Math.hypot(gx, gz) / 4 / (small ? 5 : 7);   // blocks up per block along the steepest way
        double yaw = rise > 0.15 ? Math.atan2(gz, gx) : rnd.nextDouble() * Math.PI * 2;
        double drop = Math.clamp(0.62 - rise * 0.4, 0.3, 0.62);
        double depth = small ? 6 + rnd.nextDouble() * 5 : 14 + rnd.nextDouble() * 16;
        double bend = (rnd.nextDouble() - 0.5) * 0.09;
        double size = small ? 1.9 + 0.3 * rnd.nextDouble() : 2.3 + 0.9 * rnd.nextDouble();
        double uneven = t.v21 ? 0.05 : 0.16;   // Pull #21: a floor that never drops two blocks at once
        List<double[]> path = new ArrayList<>();
        double px = x, pz = z, py = g.top + 1.2;
        int open = 0, after = -1;
        boolean joined = false;
        for (int i = 0; i < 70; i++) {
            CreatorTerrain.Ground e = t.eval((int) Math.round(px), (int) Math.round(pz));
            double r = (i < 3 ? size + (small ? 0.3 : 0.6) : size) * (1 - uneven / 2 + uneven * rnd.nextDouble());
            if (!e.land || e.wet || e.ravine || e.toEdge < r + (small ? 2.5 : 4) || py - r < e.bottom + (small ? 3 : 4)) {
                // out of rock: fine if it is already deep enough to be a cave
                if (e.land && !e.wet && !e.ravine && g.top - py > (small ? 5 : 9) && path.size() > (small ? 5 : 8)) break;
                return null;
            }
            double roof = e.top - (py + r);
            if (roof < 4) {
                if (open < i) return null;   // it came back up to the surface
                open = i + 1;
                if (open > 13) return null;  // a long ditch, not a cave
                if (t.extras.containsKey(CreatorTerrain.key((int) Math.round(px), (int) Math.round(pz)))) return null;
            }
            path.add(new double[]{px, py, pz, r});
            if (caves && after < 0 && roof > 5 && t.tunnelV9((int) Math.round(px), (int) Math.round(py), (int) Math.round(pz))) {
                joined = true;
                after = 2;   // a little further, so the opening into the tunnel is wide
            }
            if (after == 0 || after < 0 && g.top - py > depth) break;
            if (after > 0) after--;
            yaw += bend;
            px += Math.cos(yaw) * 1.5;
            pz += Math.sin(yaw) * 1.5;
            py -= drop * 1.5;
        }
        if (path.size() < (small ? 6 : 8) || open == 0 || open >= path.size() - 2) return null;
        if (!joined) {   // a cave of its own at the end
            double[] e = path.get(path.size() - 1);
            CreatorTerrain.Ground eg = t.eval((int) Math.round(e[0]), (int) Math.round(e[2]));
            double r = Math.min((small ? 3.0 : 5.0) + 2 * rnd.nextDouble(), Math.min(e[1] - eg.bottom - 3, eg.top - e[1] - 5));
            if (r > e[3] + 0.5) path.add(new double[]{e[0] + Math.cos(yaw) * r * 0.6, e[1] - e[3] * 0.8 + r * 0.8, e[2] + Math.sin(yaw) * r * 0.6, r});
        }
        Shaft q = new Shaft();
        int n = path.size();
        q.x = new double[n]; q.y = new double[n]; q.z = new double[n]; q.r = new double[n];
        for (int i = 0; i < n; i++) {
            double[] p = path.get(i);
            q.x[i] = p[0]; q.y[i] = p[1]; q.z[i] = p[2]; q.r[i] = p[3];
        }
        q.open = open;
        q.joined = joined;
        q.midX = (q.x[0] + q.x[n - 1]) / 2;
        q.midZ = (q.z[0] + q.z[n - 1]) / 2;
        for (int i = 0; i < n; i++) q.reach = Math.max(q.reach, Math.hypot(q.x[i] - q.midX, q.z[i] - q.midZ) + q.r[i] + 1);
        return t.v21 && !sound(q) ? null : q;
    }

    /**
     * Pull #21: looks at every column the entrance cuts, not only along its middle. No water beside a cut (it would drain
     * into the cave), no ruin or other building over the mouth, and a way out on foot, one block up at a time.
     */
    private boolean sound(Shaft q) {
        int x0 = (int) Math.floor(q.midX - q.reach) - 1, z0 = (int) Math.floor(q.midZ - q.reach) - 1, w = (int) Math.ceil(q.reach * 2) + 4;
        int[] lo = new int[w * w], hi = new int[w * w];
        CreatorTerrain.Ground[] at = new CreatorTerrain.Ground[w * w];
        Shaft[] one = {q};
        for (int i = 0; i < w * w; i++) {
            int x = x0 + i / w, z = z0 + i % w;
            lo[i] = Integer.MAX_VALUE;
            boolean near = false;   // cheap test first
            for (int k = 0; k < q.x.length && !near; k++) near = Math.abs(x - q.x[k]) <= q.r[k] + 2 && Math.abs(z - q.z[k]) <= q.r[k] + 2;
            if (!near) continue;
            CreatorTerrain.Ground g = at[i] = t.eval(x, z);
            if (!g.land) continue;
            int[] c = cuts(one, x, z, g.top, g.bottom);
            if (c == null) continue;
            lo[i] = c[0];
            hi[i] = c[1];
            if (c[1] >= g.top && t.extras.containsKey(CreatorTerrain.key(x, z))) return false;
        }
        for (int i = 0; i < w * w; i++) {
            if (lo[i] == Integer.MAX_VALUE) continue;
            int x = i / w, z = i % w;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (x + dx < 0 || z + dz < 0 || x + dx >= w || z + dz >= w) continue;
                    CreatorTerrain.Ground g = at[(x + dx) * w + z + dz];
                    // water from top + 1 up: it needs two blocks of rock under and beside it
                    if (g != null && g.land && g.fluidHi >= g.fluidLo && hi[i] >= g.top - 1) return false;
                    if (g != null && !g.land) return false;
                }
            }
        }
        // on foot from the deepest point of the path to open ground
        int n = q.x.length, start = -1;
        for (int k = n - 1; k >= 0 && start < 0; k--) {
            int i = ((int) Math.round(q.x[k]) - x0) * w + (int) Math.round(q.z[k]) - z0;
            if (i >= 0 && i < w * w && lo[i] != Integer.MAX_VALUE) start = i;
        }
        if (start < 0) return false;
        boolean[] seen = new boolean[w * w];
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        seen[start] = true;
        todo.add(start);
        int[] step = {w, -w, 1, -1};
        while (!todo.isEmpty()) {
            int i = todo.poll();
            for (int d : step) {
                int j = i + d;
                if (j < 0 || j >= w * w || d == 1 && j % w == 0 || d == -1 && i % w == 0 || seen[j] || at[j] == null) continue;
                if (lo[j] == Integer.MAX_VALUE) {
                    if (at[j].land && hi[i] >= at[i].top && at[j].top + 1 - lo[i] <= 1) return true;   // out on the grass
                    continue;
                }
                if (Math.abs(lo[j] - lo[i]) > 1 || Math.min(hi[i], hi[j]) - Math.max(lo[i], lo[j]) < 1) continue;
                seen[j] = true;
                todo.add(j);
            }
        }
        return false;
    }

    /** What the entrances cut out of this column as {lo, hi} pairs, or null. {@code hi == top} opens the surface. */
    @Nullable
    int[] cuts(int x, int z, int top, int bottom) {
        return cuts(shafts, x, z, top, bottom);
    }

    @Nullable
    private static int[] cuts(Shaft[] all, int x, int z, int top, int bottom) {
        int[] out = null;
        for (Shaft q : all) {
            if (Math.hypot(x - q.midX, z - q.midZ) > q.reach) continue;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < q.x.length; i++) {
                double d2 = (x - q.x[i]) * (x - q.x[i]) + (z - q.z[i]) * (z - q.z[i]), r2 = q.r[i] * q.r[i];
                if (d2 >= r2) continue;
                double v = Math.sqrt(r2 - d2);
                lo = Math.min(lo, q.y[i] - Math.min(v, q.r[i] * 0.8));   // flat floor to walk on
                hi = Math.max(hi, q.y[i] + v);
            }
            if (hi < lo) continue;
            int a = Math.max(bottom + 3, (int) Math.ceil(lo)), b = (int) Math.floor(hi);
            if (b >= top - 1) b = top;   // no roof one block thin
            if (b < a) continue;
            int n = out == null ? 0 : out.length;
            out = out == null ? new int[2] : Arrays.copyOf(out, n + 2);
            out[n] = a;
            out[n + 1] = b;
        }
        return out;
    }

    /** True if (x, z) is within {@code pad} blocks of the open part of an entrance. */
    boolean mouthNear(double x, double z, double pad) {
        for (Shaft q : shafts) {
            if (Math.hypot(x - q.midX, z - q.midZ) > q.reach + pad) continue;
            for (int i = 0; i < q.open; i++) if (Math.hypot(x - q.x[i], z - q.z[i]) < q.r[i] + pad) return true;
        }
        return false;
    }

    // ================================================================== grass and flowers
    private static final int PATCH = 15;

    /**
     * The plant on this ground block, or 0. Flowers grow in patches with one main colour, thick in the middle and thin
     * at the rim, and the patches gather in some parts of the island. Grass grows in fields: tall in the heart of a
     * field, short around it, bare ground between, with shrubs at the rim and ferns under trees.
     */
    int plantAt(int x, int z, CreatorTerrain.Ground g, BlockPalette.Decor dc) {
        double grass = s.floraDensity(), fl = s.flowerDensity();
        if (fl > 0 && dc.flowers.length > 0) {
            int id = flowerAt(x, z, fl, dc.flowers);
            if (id > 0) return id;
        }
        if (grass <= 0) return 0;
        double r = Noise.random01(seed ^ 0x18E0L, x, z);
        double field = t.floraN.fbm(x / 52.0 + 913, z / 52.0 - 377, 3);
        double clump = t.floraN.fbm(x / 8.0 - 77, z / 8.0 + 31, 2);
        double v = 0.62 * field + 0.38 * clump;                       // about 0.3 .. 0.7
        double line = 0.62 - 0.32 * grass;                            // where fields begin: 0.62 = nearly nowhere, 0.30 = nearly everywhere
        double k = smooth((v - line) / 0.16);
        if (dc.fern > 0 && t.treeDensity > 0.15) {
            double wood = t.forestN.fbm(x / 70.0, z / 70.0, 3);
            if (wood > 0.55 && clump > 0.55 && r > 0.93 - 0.05 * grass) return dc.fern;
        }
        if (k <= 0) {
            // between the fields: now and then a tuft or a small thing
            if (dc.accents.length > 0 && clump > 0.6 && r < 0.012 * grass) return any(dc.accents, x, z);
            return dc.shortGrass.length > 0 && clump > 0.56 && r < 0.05 * grass ? any(dc.shortGrass, x, z) : 0;
        }
        if (r >= k * (0.3 + 0.5 * grass)) return 0;
        double kind = Noise.random01(seed ^ 0x18E1L, x, z);
        if (dc.shrubs.length > 0 && k < 0.6 && kind < 0.035) return any(dc.shrubs, x, z);
        if (dc.meadowGrass.length > 0 && k > 0.55 + 0.35 * (kind - 0.5)) {
            // one kind of tall grass per area, with a few of the others mixed in
            double area = kind > 0.88 ? Noise.random01(seed ^ 0x18E2L, x, z) : (t.patchN.fbm(x / 37.0 + 61, z / 37.0, 2) - 0.3) / 0.4;
            return dc.meadowGrass[(int) Math.clamp(area * dc.meadowGrass.length, 0, dc.meadowGrass.length - 1)];
        }
        if (dc.shortGrass.length > 0) return any(dc.shortGrass, x, z);
        return dc.accents.length > 0 && kind < 0.3 ? any(dc.accents, x, z) : 0;
    }

    private int any(int[] ids, int x, int z) {
        return ids[(int) ((Noise.hash(seed ^ 0x18E3L, x, z) >>> 1) % ids.length)];
    }

    private int flowerAt(int x, int z, double amount, int[] kinds) {
        int gx = Math.floorDiv(x, PATCH), gz = Math.floorDiv(z, PATCH);
        double r = Noise.random01(seed ^ 0x18F0L, x, z);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                int cx = gx + i, cz = gz + j;
                long h = Noise.hash(seed ^ 0x18F1L, cx, cz);
                double px = (cx + (h & 0xFF) / 256.0) * PATCH, pz = (cz + ((h >>> 8) & 0xFF) / 256.0) * PATCH;
                double meadow = smooth((t.floraN.fbm(px / 75.0 + 211, pz / 75.0 + 87, 2) - 0.36) / 0.24);
                double there = ((h >>> 16) & 0xFFFF) / 65536.0;
                if (there >= (0.12 + 0.88 * meadow) * Math.min(1, 0.1 + 1.1 * amount)) continue;
                double rad = 2.2 + (2.6 + 5.0 * amount) * ((h >>> 32) & 0xFF) / 256.0;
                double turn = ((h >>> 40) & 0xFF) / 256.0 * Math.PI, c = Math.cos(turn), sn = Math.sin(turn);
                double dx = x - px, dz = z - pz, a = dx * c + dz * sn, b = (dz * c - dx * sn) * (1 + 0.8 * ((h >>> 48) & 0xF) / 15.0);
                double d = Math.sqrt(a * a + b * b) / rad + (t.floraN.fbm(x / 4.0, z / 4.0, 2) - 0.5) * 0.9;
                if (d >= 1) continue;
                double p = (0.8 - 0.62 * Math.max(0, d)) * (0.55 + 0.45 * amount);
                if (r >= p) continue;
                int main = (int) ((h >>> 52) % kinds.length), other = (main + 1 + (int) ((h >>> 20) % Math.max(1, kinds.length - 1))) % kinds.length;
                boolean mix = (h & 0x100) != 0 && Noise.random01(seed ^ 0x18F2L, x, z) < 0.22;   // half the patches have a second colour
                return kinds[mix ? other : main];
            }
        }
        // a few single ones that seeded themselves
        return r > 1 - 0.004 * amount ? kinds[(int) ((Noise.hash(seed ^ 0x18F3L, x, z) >>> 1) % kinds.length)] : 0;
    }

    // ================================================================== hanging plants
    /** {block, length, tip block or 0}, or null. {@code in}: 0 at the rim, 1 in the middle of the underside. */
    @Nullable
    int[] hang(int x, int z, double in, BlockPalette.Decor dc) {
        double r = Noise.random01(seed ^ 0x4A9, x, z);
        long h = Noise.hash(seed ^ 0x4AA, x, z);
        IslandSettings.HangingFlora m = s.hangingFlora();
        double amount = s.hangingAmount();
        if (m != IslandSettings.HangingFlora.NONE && amount > 0) {
            double where = switch (s.hangingPlacement()) {
                case RIM -> in < 0.24 ? 1 - in * 3 : 0;
                case EVERYWHERE -> 0.75;
                case MIDDLE -> smooth((in - 0.4) / 0.25);
                // long rows with nothing between them
                case CURTAINS -> Math.max(0, 1 - Math.abs(t.lobeN.fbm(x / 26.0 + 7, z / 26.0 + 3, 2) - 0.5) / 0.045) * 2.2;
            };
            if (r < amount * 0.32 * where) {
                if (m == IslandSettings.HangingFlora.MIXED) {   // by area, so kinds stay together
                    IslandSettings.HangingFlora[] all = {IslandSettings.HangingFlora.SPARSE_VINES, IslandSettings.HangingFlora.LEAFY_GARLANDS,
                            IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES, IslandSettings.HangingFlora.FLOWERING_VINES,
                            IslandSettings.HangingFlora.GLOWING_VINES};
                    double area = (t.patchN.fbm(x / 21.0 - 300, z / 21.0 + 300, 2) - 0.32) / 0.36;
                    m = all[(int) Math.clamp(area * all.length, 0, all.length - 1)];
                }
                int id, tip = 0;
                double stretch = 1;
                switch (m) {
                    case LUSH_ROOTS_AND_SPORES -> { id = (h & 1) == 0 ? dc.hangRoots : dc.hangVine; tip = ((h >>> 9) & 3) == 0 ? dc.hangTip : 0; }
                    case LEAFY_GARLANDS -> id = dc.hangLeaves;
                    case FLOWERING_VINES -> { id = dc.hangVine; tip = ((h >>> 9) & 3) != 0 && dc.flowers.length > 0 ? dc.flowers[(int) ((h >>> 12) % dc.flowers.length)] : dc.hangFlower; }
                    case GLOWING_VINES -> { id = dc.hangVine; tip = dc.hangGlow; }
                    case CRYSTALS -> { id = dc.crystalBlock; tip = dc.crystalTip; stretch = 0.6; }
                    case ICICLES -> { id = dc.iceBlock; tip = dc.iceTip; stretch = 0.8; }
                    case STONE_SPIKES -> { id = dc.boulder; tip = dc.dripLarge; stretch = 0.8; }
                    default -> id = dc.hangVine;
                }
                if (id > 0) {
                    // neighbours hang about as low as each other, with some ragged ends
                    double low = 0.25 + 1.1 * Math.clamp((t.fluteN.fbm(x / 11.0 + 5, z / 11.0 - 5, 2) - 0.25) / 0.5, 0, 1);
                    double len = s.hangingLength() * stretch * Math.min(1, low) * (0.45 + 0.55 * ((h >>> 24) & 0xFF) / 255.0);
                    return new int[]{id, Math.max(1, (int) Math.round(len)), tip};
                }
            }
        }
        if (in < 0.22 || dc.drip <= 0 || r < 0.997) return null;   // natural rock drips further in, as before
        return new int[]{((h >>> 5) & 3) == 0 ? dc.dripLarge : dc.drip, 1, 0};
    }

    // ================================================================== spawn area
    /** Trees planted around the "ring of trees" spawn area. */
    final List<CreatorTerrain.Tree> ringTrees = new ArrayList<>();

    boolean flatSpawn() {
        return s.spawnClearing() != IslandSettings.SpawnClearing.NATURAL;
    }

    /** Water first, then the spot: "beside the water" needs the ponds to exist. */
    boolean pondsFirst() {
        return s.spawnPlace() == IslandSettings.SpawnPlace.WATERSIDE;
    }

    void planSpawn() {
        boolean flat = flatSpawn();
        double want = flat ? Math.min(s.spawnSize() / 2.0, 0.42 * t.mainR) : 0;
        int[] p = null;
        for (double k = 1; p == null && k > 0.3; k -= flat ? 0.2 : 1) {
            double pr = want * k;
            p = switch (s.spawnPlace()) {
                case HIGHEST_POINT -> highest(pr);
                case CLIFF_EDGE -> cliff(pr);
                case WATERSIDE -> waterside(pr);
                case RANDOM -> randomSpot(pr);
                case MIDDLE -> null;
            };
            if (p != null) want = pr;
            if (s.spawnPlace() == IslandSettings.SpawnPlace.MIDDLE) break;
        }
        for (int pass = 0; p == null && pass < 6; pass++) {   // the middle, or whatever flat dry spot is closest to it
            double pr = want * (pass < 2 ? 1 : pass < 4 ? 0.7 : 0.45);
            p = middle(pr, pass % 2 == 0);
            if (p != null) want = pr;
        }
        if (p == null && t.water() != null) {   // Pull #19: so much water that no spot fits: the driest one there is
            double dry = 1;
            double step = Math.max(1, t.mainR / 80);
            for (double x = -t.mainR; x <= t.mainR; x += step) {
                for (double z = -t.mainR; z <= t.mainR; z += step) {
                    int ix = (int) Math.round(x), iz = (int) Math.round(z);
                    CreatorTerrain.Ground g = t.eval(ix, iz);
                    if (!g.land || g.wet) continue;
                    double wet = t.water().distance(ix, iz), room = Math.min(g.toEdge, wet < 0 ? 99 : wet - 3);
                    if (room <= dry) continue;
                    dry = room;
                    p = new int[]{ix, iz};
                }
            }
            if (p != null) want = Math.min(want, dry);
        }
        if (p == null) {
            p = new int[]{(int) Math.round(t.bodyX), (int) Math.round(t.bodyZ)};
            want = Math.min(want, 5);
        }
        t.spawnX = p[0];
        t.spawnZ = p[1];
        t.plazaR = flat ? Math.max(3, want) : 0;
        t.plazaY = level(p[0], p[1], t.plazaR);
        t.clearR = Math.max(7, t.plazaR + (s.spawnClearing() == IslandSettings.SpawnClearing.TREE_RING ? 9 : 4));
    }

    /** The middle height of the ground in this circle: flattening to it moves the least earth. */
    private int level(int x, int z, double r) {
        List<Integer> tops = new ArrayList<>();
        double step = Math.max(1, r / 5);
        for (double dx = -r; dx <= r; dx += step) {
            for (double dz = -r; dz <= r; dz += step) {
                if (dx * dx + dz * dz > r * r) continue;
                CreatorTerrain.Ground g = t.eval((int) Math.round(x + dx), (int) Math.round(z + dz));
                if (g.land && !g.wet) tops.add(g.top);
            }
        }
        if (tops.isEmpty()) return t.baseTop;
        java.util.Collections.sort(tops);
        return tops.get(tops.size() / 2);
    }

    /** Dry land everywhere within r + 2 (and, if asked, no mountain and at most a gentle slope). */
    private boolean fits(int x, int z, double r, boolean gentle) {
        CreatorTerrain.Ground c = t.eval(x, z);
        if (!c.land || c.wet || c.toEdge < 4 || gentle && c.lift > 4) return false;
        int lo = c.top, hi = c.top;
        for (int ring = 1; ring <= 2; ring++) {
            double d = (r + 2.5) * ring / 2;
            for (int i = 0; i < 12; i++) {
                double a = i * Math.PI / 6;
                CreatorTerrain.Ground g = t.eval((int) Math.round(x + Math.cos(a) * d), (int) Math.round(z + Math.sin(a) * d));
                if (!g.land || g.wet) return false;
                lo = Math.min(lo, g.top);
                hi = Math.max(hi, g.top);
                if (gentle && hi - lo > 5 + r * 0.35) return false;
            }
        }
        return true;
    }

    @Nullable
    private int[] middle(double r, boolean gentle) {
        double max = Math.min(0.8 * t.mainR, 320);
        for (double d = 0; d <= max; d += 4) {
            int n = d == 0 ? 1 : Math.max(6, (int) (d * 2 * Math.PI / 5));
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n;
                int x = (int) Math.round(t.bodyX + Math.cos(a) * d), z = (int) Math.round(t.bodyZ + Math.sin(a) * d);
                if (fits(x, z, r, gentle)) return new int[]{x, z};
            }
        }
        return null;
    }

    @Nullable
    private int[] highest(double r) {
        int[] best = null;
        int top = Integer.MIN_VALUE;
        double step = Math.max(2, t.mainR / 60);
        for (double x = -t.mainR; x <= t.mainR; x += step) {
            for (double z = -t.mainR; z <= t.mainR; z += step) {
                int ix = (int) Math.round(x), iz = (int) Math.round(z);
                CreatorTerrain.Ground g = t.eval(ix, iz);
                if (g.land && !g.wet && g.top > top && fits(ix, iz, r, false)) {
                    top = g.top;
                    best = new int[]{ix, iz};
                }
            }
        }
        return best;
    }

    /** As close to the rim as the area fits, in the flattest of 40 directions. */
    @Nullable
    private int[] cliff(double r) {
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x1890L);
        double a0 = rnd.nextDouble() * Math.PI * 2;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 40; i++) {
                double a = a0 + i * Math.PI / 20;
                double last = 0;
                for (double d = 0; d < t.extent; d += 1) if (t.landAt(t.bodyX + Math.cos(a) * d, t.bodyZ + Math.sin(a) * d)) last = d;
                for (double back = r + 4; back < r + 16 && back < last; back += 2) {
                    int x = (int) Math.round(t.bodyX + Math.cos(a) * (last - back)), z = (int) Math.round(t.bodyZ + Math.sin(a) * (last - back));
                    if (fits(x, z, r, pass == 0)) return new int[]{x, z};
                }
            }
        }
        return null;
    }

    @Nullable
    private int[] waterside(double r) {
        double step = Math.max(2, t.mainR / 70);
        int[] best = null;
        double bestD = Double.MAX_VALUE;
        for (double x = -t.mainR; x <= t.mainR; x += step) {
            for (double z = -t.mainR; z <= t.mainR; z += step) {
                double d = Math.hypot(x - t.bodyX, z - t.bodyZ);
                if (d >= bestD) continue;
                int ix = (int) Math.round(x), iz = (int) Math.round(z);
                boolean water = false;
                for (int i = 0; i < 16 && !water; i++) {
                    double a = i * Math.PI / 8;
                    CreatorTerrain.Ground g = t.eval((int) Math.round(x + Math.cos(a) * (r + 9)), (int) Math.round(z + Math.sin(a) * (r + 9)));
                    water = g.land && g.fluidHi >= g.fluidLo;
                }
                if (!water || !fits(ix, iz, r, false)) continue;
                bestD = d;
                best = new int[]{ix, iz};
            }
        }
        return best;
    }

    @Nullable
    private int[] randomSpot(double r) {
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x1891L);
        for (int i = 0; i < 300; i++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * t.mainR * 0.9;
            int x = (int) Math.round(Math.cos(a) * d), z = (int) Math.round(Math.sin(a) * d);
            if (fits(x, z, r, i < 200)) return new int[]{x, z};
        }
        return null;
    }

    /** The ground block inside the flat area, or 0 for the biome's own ground. {@code d} = distance from its middle. */
    int plazaFloor(int x, int z, double d, BlockPalette.Decor dc) {
        double in = t.plazaR - d;
        return switch (s.spawnClearing()) {
            case FLAT_30_BLOCK_PLAZA -> {
                if (in < Math.min(2.5, t.plazaR * 0.25)) yield 0;
                boolean trim = in >= 3 && in < 4 || d < 2.2 || (x == t.spawnX || z == t.spawnZ) && in > 3;
                yield trim ? dc.brick : dc.cobble;
            }
            case FLOWER_GARDEN -> gardenPath(x, z, d) ? dc.cobble : 0;
            case RUINED_COURT -> {
                int k = (int) ((Noise.hash(seed ^ 0x1892L, x, z) >>> 8) % 10);
                yield k < 4 ? dc.cobble : k < 7 ? dc.mossy : k < 8 ? dc.brick : 0;
            }
            case STONE_CIRCLE -> d < 1.6 ? dc.mossy : 0;
            default -> 0;
        };
    }

    private boolean gardenPath(int x, int z, double d) {
        return d < 2.6 || Math.abs(x - t.spawnX) <= 1 || Math.abs(z - t.spawnZ) <= 1 || (d + 1.4) % 6 < 1.4;
    }

    /** What grows inside the flat area (only the flower garden plants anything): one colour per bed. */
    int plazaPlant(int x, int z, BlockPalette.Decor dc) {
        if (s.spawnClearing() != IslandSettings.SpawnClearing.FLOWER_GARDEN) return 0;
        double d = Math.hypot(x - t.spawnX, z - t.spawnZ);
        if (gardenPath(x, z, d) || Noise.random01(seed ^ 0x1893L, x, z) > 0.82) return 0;
        int[] kinds = dc.flowers.length > 0 ? dc.flowers : dc.shortGrass.length > 0 ? dc.shortGrass : dc.shrubs;
        if (kinds.length == 0) return 0;
        int bed = (int) ((d + 1.4) / 6) * 4 + (x > t.spawnX ? 1 : 0) + (z > t.spawnZ ? 2 : 0);
        return kinds[(int) ((Noise.hash(seed ^ 0x1894L, bed, 0) >>> 1) % kinds.length)];
    }

    /** Stones, walls and trees around the flat area. After ponds and ravines, before anything else is placed. */
    void buildSpawn() {
        double R = t.plazaR;
        BlockPalette.Decor dc = t.eval(t.spawnX, t.spawnZ).pal == null ? null : t.eval(t.spawnX, t.spawnZ).pal.decor;
        if (dc == null || R <= 0) return;
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x1895L);
        double a0 = rnd.nextDouble() * Math.PI * 2;
        switch (s.spawnClearing()) {
            case STONE_CIRCLE -> {
                double ring = Math.max(3.2, R - 1.6);
                int pairs = Math.max(3, (int) Math.round(2 * Math.PI * ring / 9));
                for (int i = 0; i < pairs; i++) {   // stones in pairs with a flat one across, like an old stone circle
                    double a = a0 + i * Math.PI * 2 / pairs, half = Math.min(0.32 * Math.PI * 2 / pairs, 1.9 / ring);
                    int h = 4 + rnd.nextInt(2);
                    boolean whole = rnd.nextInt(4) > 0;
                    stone(ring, a - half, h, dc);
                    stone(ring, a + half, whole ? h : 1 + rnd.nextInt(3), dc);
                    if (whole) for (double k = -1; k <= 1; k += 0.2) {
                        int x = (int) Math.round(t.spawnX + Math.cos(a + half * k) * ring), z = (int) Math.round(t.spawnZ + Math.sin(a + half * k) * ring);
                        put(x, z, t.plazaY + h + 1, dc.boulder);
                    }
                }
            }
            case RUINED_COURT -> {
                int box = (int) Math.ceil(R);
                for (int dx = -box; dx <= box; dx++) {
                    for (int dz = -box; dz <= box; dz++) {
                        double d = Math.hypot(dx, dz);
                        if (d < R - 1.5 || d > R - 0.4) continue;
                        double gate = Math.abs(Math.sin(2 * (Math.atan2(dz, dx) - a0)));   // 0 in the middle of the 4 gates
                        double edge = Math.min(0.55, 3.4 / R);
                        if (gate < edge) continue;
                        boolean post = gate < edge + 2.4 / R;
                        long hsh = Noise.hash(seed ^ 0x1896L, dx, dz);
                        int h = post ? 5 : (int) Math.round(0.5 + 4.5 * t.depthN.value(dx / 3.1 + 9, dz / 3.1) - ((hsh & 7) == 0 ? 2 : 0));
                        for (int y = 1; y <= h; y++) put(t.spawnX + dx, t.spawnZ + dz, t.plazaY + y, post ? dc.pillar : ((hsh >>> (y + 8)) & 3) == 0 ? dc.mossy : dc.brick);
                        if (!post && h > 1 && dc.ruinLeaves > 0 && ((hsh >>> 20) & 3) == 0) put(t.spawnX + dx, t.spawnZ + dz, t.plazaY + h + 1, dc.ruinLeaves);
                    }
                }
            }
            case TREE_RING -> {
                double ring = R + 3.5;
                int n = Math.max(5, (int) Math.round(2 * Math.PI * ring / 7.5));
                for (int i = 0; i < n; i++) {
                    double a = a0 + i * Math.PI * 2 / n;
                    int x = (int) Math.round(t.spawnX + Math.cos(a) * ring), z = (int) Math.round(t.spawnZ + Math.sin(a) * ring);
                    CreatorTerrain.Ground g = t.eval(x, z);
                    if (!g.land || g.wet || g.toEdge < 2 || g.pal.trunk <= 0) continue;
                    ringTrees.add(new CreatorTerrain.Tree(x, z, g.top, 6 + rnd.nextInt(3), 3, g.pal));
                }
            }
            default -> { }
        }
    }

    private void stone(double ring, double a, int h, BlockPalette.Decor dc) {
        int x = (int) Math.round(t.spawnX + Math.cos(a) * ring), z = (int) Math.round(t.spawnZ + Math.sin(a) * ring);
        for (int y = 1; y <= h; y++) put(x, z, t.plazaY + y, y <= 2 && (Noise.hash(seed ^ 0x1897L, x + y, z) & 1) == 0 ? dc.boulderMossy : dc.boulder);
    }

    /** Only on the flat ground itself, so nothing floats. */
    private void put(int x, int z, int y, int id) {
        CreatorTerrain.Ground g = t.eval(x, z);
        if (id <= 0 || !g.plaza) return;
        CreatorTerrain.Extra e = t.extra(x, z);
        e.noDecor = true;
        e.point(y, id);
    }
}
