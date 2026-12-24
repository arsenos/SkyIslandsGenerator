package com.skyislands.worldgen;

import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.IslandShapePreset;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Pull #19: rivers, lakes, ponds and the sea, any of them together. {@link CreatorTerrain} owns one of these for islands
 * made since Pull #19 (SkyGrid.TERRAIN_V19_SINCE_MILLIS) and none for older ones, whose water stays the same.
 *
 * Every water body is painted on a map of the island, one cell per block. Bodies that touch get one level. Then every
 * dry cell within {@link #BANK} blocks of water becomes a bank at least one block higher, so nothing can leak, whatever
 * the shapes are. Water reaches the open sky only at planned mouths (river ends, spillways of the sea).
 *
 * Since Pull #21 (CreatorTerrain.v21) every river has its own width, bends and pools, and every lake and pond its own size,
 * shape and depth; the sliders set the average. Rivers, lakes, ponds and mountains can also be placed by each other.
 *
 * It only depends on the seed, the settings and island-local coordinates, so the same code gives the same water, and a
 * new island gets its water somewhere else.
 */
final class WaterV19 {

    private static final int BANK = 3;
    /** Bodies closer than this share one level: their banks would run into each other. */
    private static final int JOIN = 2 * BANK + 1;
    private static final int REACH = 64;
    /** Bits of {@link #cell}: depth (0..15), then what the cell is, then sand and "the ponds' fluid". */
    private static final int KIND = 0x30, SHORE = 0x10, DIKE = 0x20, WATER = 0x30, SAND = 0x40, ALT = 0x80;

    private final CreatorTerrain t;
    private final IslandSettings s;
    private final long seed;
    private final double R;
    private final int off, n;
    /** Null until there is any water. */
    private byte[] cell;
    /** Water and bank: the water level. Shore: the highest the ground may be. */
    private short[] level;
    /** Places where water leaves the island: x, z, outX, outZ, level, half width. */
    final List<double[]> exits = new ArrayList<>();
    /** Distance to the nearest water, every {@link #NEAR} blocks (made when the biome mix asks for it). */
    private float[] near;
    private int nearN;
    private static final int NEAR = 3;
    int rivers, lakes, pondsMade;

    WaterV19(@Nonnull CreatorTerrain t, @Nonnull IslandSettings s, long seed) {
        this.t = t;
        this.s = s;
        this.seed = seed;
        this.R = t.mainR;
        this.off = t.extent;
        this.n = 2 * t.extent + 1;
    }

    // ================================================================== painting
    /** Depth per cell (0 = dry), which body it belongs to, and whether it may touch the open sky. */
    private byte[] depth, owner;
    private boolean[] mouth;
    private final List<Boolean> isSea = new ArrayList<>();
    private int[] parent = new int[0];

    private void startPainting() {
        depth = new byte[n * n];
        owner = new byte[n * n];
        mouth = new boolean[n * n];
        isSea.clear();
    }

    private int newBody(boolean sea) {
        isSea.add(sea);
        parent = Arrays.copyOf(parent, isSea.size());
        parent[isSea.size() - 1] = isSea.size() - 1;
        return isSea.size() - 1;
    }

    private int root(int b) {
        while (parent[b] != b) b = parent[b] = parent[parent[b]];
        return b;
    }

    private void join(int a, int b) {
        int ra = root(a), rb = root(b);
        if (ra != rb) parent[Math.max(ra, rb)] = Math.min(ra, rb);
    }

    private void paint(int x, int z, int d, int body, boolean out) {
        if (Math.abs(x) >= off || Math.abs(z) >= off) return;
        int i = (x + off) * n + z + off;
        if (depth[i] == 0) owner[i] = (byte) body;
        else join(owner[i], body);
        depth[i] = (byte) Math.max(depth[i], Math.clamp(d, 1, 12));
        mouth[i] |= out;
    }

    // ================================================================== plan
    /** Rivers, lakes and the sea. Before the spawn area, which keeps off them. */
    void planMain() {
        if (s.riverCount() <= 0 && s.lakeCount() <= 0 && s.seaAmount() <= 0) return;
        startPainting();
        if (s.seaAmount() > 0) sea();
        planRivers();
        planLakes();
        keepSomeLand();
        finish();
    }

    /** With every slider at its highest there could be water everywhere: leave an islet to arrive on. */
    private void keepSomeLand() {
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        double step = Math.max(1, R / 40), bestT = -1;
        int land = 0, wet = 0, hx = (int) Math.round(t.bodyX), hz = (int) Math.round(t.bodyZ);
        List<int[]> dry = new ArrayList<>();
        for (double x = -R; x <= R; x += step) {
            for (double z = -R; z <= R; z += step) {
                int ix = (int) Math.round(x), iz = (int) Math.round(z);
                t.shape(ix, iz, g);
                if (!g.land) continue;
                land++;
                if (depth[(ix + off) * n + iz + off] != 0) wet++;
                else if (g.toEdge > 7) dry.add(new int[]{ix, iz});
                if (g.t > bestT) { bestT = g.t; hx = ix; hz = iz; }
            }
        }
        if (wet < land * 0.45) return;
        double need = Math.max(8, R * 0.09);
        for (int[] p : dry) {   // is there a dry spot this wide somewhere?
            boolean ok = true;
            for (int i = 0; i < 24 && ok; i++) {
                double a = i * Math.PI / 12, d = need * (i % 2 == 0 ? 1 : 0.55);
                int j = ((int) Math.round(p[0] + Math.cos(a) * d) + off) * n + (int) Math.round(p[1] + Math.sin(a) * d) + off;
                ok = j >= 0 && j < depth.length && depth[j] == 0;
            }
            if (ok) return;
        }
        double r = Math.max(8, R * 0.16);
        int box = (int) Math.ceil(r * 1.3);
        for (int x = hx - box; x <= hx + box; x++) {
            for (int z = hz - box; z <= hz + box; z++) {
                if (Math.abs(x) >= off || Math.abs(z) >= off) continue;
                double d = Math.hypot(x - hx, z - hz);
                if (d < r * (0.8 + 0.4 * t.shoreN.fbm(x / 9.0, z / 9.0, 2))) depth[(x + off) * n + z + off] = 0;
            }
        }
    }

    /** Ponds. After the spawn area (they keep off it), or before it if it has to be beside water. */
    void planPonds() {
        int want = s.pondCount();
        if (want <= 0) return;
        startPainting();
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x19B0L);
        List<Lake> done = new ArrayList<>();
        IslandSettings.LakeShape[] shapes = {IslandSettings.LakeShape.NATURAL, IslandSettings.LakeShape.NATURAL,
                IslandSettings.LakeShape.ROUND, IslandSettings.LakeShape.LONG, IslandSettings.LakeShape.CURVED};
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        IslandSettings.PondPlace place = !t.v21 || !s.works(s.pondPlace()) ? IslandSettings.PondPlace.ALL_OVER : s.pondPlace();
        double[][] hills = t.land() == null ? new double[0][] : t.land().mountainSpots();
        int groups = Math.max(1, (int) Math.round(want / 5.0));
        Lake[] first = new Lake[groups];   // the pond each group gathers around
        for (int i = 0; i < want; i++) {
            for (int tries = 0; tries < (t.v21 ? 110 : 70); tries++) {
                double r = Math.min(2.6 + (1 + 9 * s.pondSize()) * (0.45 + 0.75 * rnd.nextDouble()), R * 0.14) * (tries < 40 ? 1 : 0.7);
                r = Math.max(2.4, r);
                Lake p;
                if (t.v21) {   // from a puddle to a small lake, no two alike
                    double u = rnd.nextDouble();
                    r = Math.max(2.4, Math.min(1.6 + (1 + 9 * s.pondSize()) * (0.3 + 1.5 * u * u), R * 0.15) * (tries < 40 ? 1 : 0.7));
                    IslandSettings.LakeShape shape = IslandSettings.LakeShape.values()[rnd.nextInt(r > 6 ? 6 : 4)];   // small ones have no room for arms or an islet
                    p = new Lake(0, 0, r, rnd.nextDouble() * Math.PI * 2, shape, rnd.nextDouble() * 90,
                            shape == IslandSettings.LakeShape.LONG || shape == IslandSettings.LakeShape.CURVED ? 1 : 1 + 0.6 * rnd.nextDouble(),
                            0.6 + 1.0 * rnd.nextDouble());
                } else {
                    p = new Lake(0, 0, r, rnd.nextDouble() * Math.PI * 2, shapes[rnd.nextInt(shapes.length)], rnd.nextDouble() * 90);
                }
                double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * R * 0.95;
                double x = Math.cos(a) * d, z = Math.sin(a) * d, wide = p.wide();
                if (tries < 80) {   // after that, anywhere there is room
                    double[] q = null;   // x, z to stand beside, and how far from it
                    switch (place) {
                        case AROUND_SPAWN -> q = new double[]{t.spawnX, t.spawnZ, t.plazaR + wide + 12 + rnd.nextDouble() * Math.max(18, R * 0.16)};
                        case GROUPS -> {
                            Lake o = first[i % groups];
                            if (o != null) q = new double[]{o.x, o.z, o.wide() + wide + JOIN + 3 + rnd.nextDouble() * (4 + tries * 0.5)};
                        }
                        case NEAR_EDGE -> {
                            double coast = coast(t.bodyX, t.bodyZ, a);
                            q = new double[]{t.bodyX, t.bodyZ, Math.max(0, coast - wide - 6 - rnd.nextDouble() * R * 0.12)};
                        }
                        case NEAR_WATER -> {
                            if (!beside.isEmpty()) {
                                double[] o = beside.get(rnd.nextInt(beside.size()));
                                q = new double[]{o[0], o[1], o[2] + wide + JOIN + 3 + rnd.nextDouble() * 10};
                            }
                        }
                        case MOUNTAIN_FOOT -> {
                            if (hills.length > 0) {
                                double[] o = hills[rnd.nextInt(hills.length)];
                                q = new double[]{o[0], o[1], o[2] * (0.85 + 0.2 * rnd.nextDouble()) + wide};
                            }
                        }
                        default -> { }
                    }
                    if (q != null) {
                        x = q[0] + Math.cos(a) * q[2];
                        z = q[1] + Math.sin(a) * q[2];
                    }
                }
                if (Math.hypot(x - t.spawnX, z - t.spawnZ) < t.plazaR + wide + 11) continue;
                boolean ok = true;
                for (Lake o : done) if (Math.hypot(o.x - x, o.z - z) < o.wide() + wide + JOIN + 2) { ok = false; break; }
                if (!ok) continue;
                int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                for (int k = -1; k < 24 && ok; k++) {
                    double aa = k * Math.PI / 12, dd = k < 0 ? 0 : k % 2 == 0 ? wide + 3 : wide + JOIN + 3;
                    int px = (int) Math.round(x + Math.cos(aa) * dd), pz = (int) Math.round(z + Math.sin(aa) * dd);
                    if ((at(px, pz) & KIND) >= DIKE) { ok = false; break; }
                    if (k % 2 != 0 && k >= 0) continue;
                    t.shape(px, pz, g);
                    if (!g.land || g.t < 0.07 || g.toEdge < 4) { ok = false; break; }
                    int top = groundTop(px, pz, g);
                    lo = Math.min(lo, top);
                    hi = Math.max(hi, top);
                }
                if (!ok || hi - lo > (tries < 40 ? 3 + r * 0.4 : 6 + r * 0.6)) continue;
                Lake q = new Lake(x, z, r, p.turn, p.shape, p.wob, p.long1, p.rough);
                paintLake(q, (int) Math.clamp(Math.round(r * (t.v21 ? 0.3 + 0.5 * rnd.nextDouble() : 0.5)), 1, t.v21 ? 6 : 4) + 1, newBody(false));
                done.add(q);
                if (first[i % groups] == null) first[i % groups] = q;
                break;
            }
        }
        pondsMade = done.size();
        if (!done.isEmpty()) {
            boolean alt = s.waterKind() == IslandSettings.WaterKind.WATER_LAVA_PONDS || s.waterKind() == IslandSettings.WaterKind.LAVA_WATER_PONDS;
            pondFluid = alt ? ALT : 0;
        }
        finish();
    }

    private int pondFluid;

    /** The ground here, with the slopes down to the water that is already there. */
    private int groundTop(int x, int z, CreatorTerrain.Ground g) {
        int top = t.naturalTop(x, z, g);
        return (at(x, z) & KIND) == SHORE ? Math.min(top, level[(x + off) * n + z + off]) : top;
    }

    // ------------------------------------------------------------------ sea
    /**
     * The sea takes a share of the coast and comes a share of the way inland, deepest in the middle of each piece. A low
     * rim of sand keeps it on the island, with a few spillways that fall into the sky.
     */
    private void sea() {
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x19C0L);
        double amount = s.seaAmount(), a0 = rnd.nextDouble() * Math.PI * 2;
        boolean all = amount >= 0.97;
        int pieces = all ? 1 : switch (s.seaStyle()) {
            case ONE_SIDE -> 1;
            case TWO_SIDES -> 2;
            case BAYS -> 3 + rnd.nextInt(3);
        };
        double[] mid = new double[pieces];
        double half = Math.PI * amount / pieces;
        for (int i = 0; i < pieces; i++) {
            double slack = Math.max(0, Math.PI / pieces - half);
            mid[i] = a0 + i * Math.PI * 2 / pieces + (pieces > 1 ? (rnd.nextDouble() - 0.5) * slack * 0.8 : 0);
        }
        double inland = 0.1 + 0.6 * s.seaReach();
        int body = newBody(true);
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        List<double[]> spills = new ArrayList<>();   // x, z, half width
        double hw = Math.clamp(R / 40.0, 2.0, 6.0);
        for (double m : mid) {
            double coast = 2 * half * R;
            int k = Math.clamp((int) Math.round(coast / Math.max(70, R * 0.8)), 1, 5);
            for (int i = 0; i < k; i++) {
                double span = all ? 2 * Math.PI : 1.3 * half;
                double a = m + (k == 1 ? (rnd.nextDouble() - 0.5) * 0.5 : (i + 0.2 + 0.6 * rnd.nextDouble()) / k - 0.5) * span;
                double last = -1;
                for (double d = 0; d < t.extent; d += 1) {
                    if (t.landAt(t.bodyX + Math.cos(a) * d, t.bodyZ + Math.sin(a) * d)) last = d;
                }
                if (last > 0) spills.add(new double[]{t.bodyX + Math.cos(a) * last, t.bodyZ + Math.sin(a) * last, hw * (0.7 + 0.6 * rnd.nextDouble())});
            }
        }
        for (int x = -off + 1; x < off; x++) {
            for (int z = -off + 1; z < off; z++) {
                double dx = x - t.bodyX, dz = z - t.bodyZ;
                double prof = 1;
                if (!all) {
                    double a = Math.atan2(dz, dx) + (t.shoreN.fbm(x / 46.0 + 5, z / 46.0 - 5, 2) - 0.5) * Math.min(0.9, half);
                    double u = 9;
                    for (double m : mid) u = Math.min(u, Math.abs(Math.IEEEremainder(a - m, Math.PI * 2)) / half);
                    if (u >= 1) continue;
                    prof = Math.sqrt(1 - u * u * u);
                }
                double far = inland * prof;
                if (dx * dx + dz * dz < R * R * (0.7 - far) * (0.7 - far) && far < 0.7 && t.blobs.length == 0
                        && t.shape != IslandShapePreset.CRESCENT_MOON) continue;   // too far inland for any coast
                t.shape(x, z, g);
                if (!g.land) continue;
                double line = far * (0.72 + 0.56 * t.shoreN.fbm(x / 34.0 + 71, z / 34.0 + 13, 3));
                if (g.t >= line) continue;
                boolean out = false;
                for (double[] p : spills) if (Math.hypot(x - p[0], z - p[1]) < p[2] + 1) { out = true; break; }
                paint(x, z, 1 + (int) Math.round(4 * Math.min(1, (line - g.t) / 0.2)), body, out);
            }
        }
    }

    // ------------------------------------------------------------------ rivers
    private static final double STEP = 1.5;

    /** A line through the island: points, how wide the river is there, and which ends leave the island. */
    private record Path(double[] x, double[] z, double[] w, boolean outA, boolean outB) {}

    /** Pull #21: points along the rivers and in the middle of the lakes: x, z, half width. Ponds and lakes can go beside them. */
    private final List<double[]> beside = new ArrayList<>();
    /** Pull #21: the direction rivers share when they run side by side or cross, and where the next one lies (0..count - 1). */
    private double runDir;
    private int runIndex;

    /** Pull #21: how far the land reaches from (x, z) in this direction. */
    private double coast(double x, double z, double a) {
        double last = 0;
        for (double d = 0; d < t.extent * 1.2; d += 2) if (t.landAt(x + Math.cos(a) * d, z + Math.sin(a) * d)) last = d;
        return last;
    }

    private void planRivers() {
        if (t.v21) runDir = new SplittableRandom(seed ^ 0x21A0L).nextDouble() * Math.PI * 2;
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x19A0L);
        List<double[]> used = new ArrayList<>();   // points of the rivers so far
        int blobs = t.blobs.length;
        for (int i = 0; i < s.riverCount(); i++) {
            IslandSettings.RiverShape shape = s.riverShape();
            if (shape == IslandSettings.RiverShape.RANDOM) shape = IslandSettings.RiverShape.values()[rnd.nextInt(shape.ordinal())];
            // on a cluster, each river has an islet of its own, the big ones first
            double cx = t.bodyX, cz = t.bodyZ, size = R;
            if (blobs > 0) {
                CreatorTerrain.Blob b = bigBlob(i % Math.min(blobs, 6));
                cx = b.x();
                cz = b.z();
                size = b.r() * 0.85;
            }
            double half = Math.max(1.5, Math.min(s.riverWidth() / 2.0, size * 0.16));
            if (t.v21) half = Math.max(1.5, Math.min(half * (0.55 + 0.95 * rnd.nextDouble()), size * 0.18));   // each river its own width
            runIndex = i;
            int body = newBody(false);
            boolean ok = shape == IslandSettings.RiverShape.LOOP ? loop(rnd, cx, cz, size, half, body, used)
                    : crossing(rnd, shape, cx, cz, size, half, body, used);
            if (!ok && t.v21 && shape == IslandSettings.RiverShape.LOOP) {   // no room for a ring: a river that runs across
                ok = crossing(rnd, IslandSettings.RiverShape.GENTLE, cx, cz, size, half, body, used);
            }
            if (ok) rivers++;
        }
    }

    private CreatorTerrain.Blob bigBlob(int k) {
        CreatorTerrain.Blob[] b = t.blobs.clone();
        Arrays.sort(b, java.util.Comparator.comparingDouble((CreatorTerrain.Blob q) -> -q.r()));
        return b[k];
    }

    /** A river from coast to coast (or from a spring to the coast), the best of a few tries at the asked distance from the middle. */
    private boolean crossing(SplittableRandom rnd, IslandSettings.RiverShape shape, double cx, double cz, double size,
                             double half, int body, List<double[]> used) {
        IslandSettings.RiverSpots spots = !t.v21 || t.blobs.length > 0 || !s.works(s.riverSpots()) ? IslandSettings.RiverSpots.ANY : s.riverSpots();
        double[][] hills = spots == IslandSettings.RiverSpots.FROM_MOUNTAINS ? t.land().mountainSpots() : new double[0][];
        boolean down = hills.length > 0;
        boolean spring = shape == IslandSettings.RiverShape.FROM_SPRING || down;
        double bend = switch (shape) {
            case STRAIGHT -> 0.06;
            case WINDING -> 1.15 + 0.25 * rnd.nextDouble();
            case BRAIDED -> 0.3;
            default -> 0.32 + 0.3 * rnd.nextDouble();
        };
        double wave = shape == IslandSettings.RiverShape.WINDING ? Math.max(half * 11, size * (0.5 + 0.25 * rnd.nextDouble()))
                : Math.max(half * 10, size * (0.9 + 0.6 * rnd.nextDouble()));
        if (t.v21) {   // from nearly straight to big loops, in short bends or long ones
            bend *= shape == IslandSettings.RiverShape.STRAIGHT ? 1 : shape == IslandSettings.RiverShape.WINDING ? 0.75 + 0.4 * rnd.nextDouble() : 0.5 + 1.6 * rnd.nextDouble();
            wave *= 0.6 + 0.9 * rnd.nextDouble();
        }
        double[][] best = null;
        double bestScore = -1e9, bestHead = 0;
        int start = 0;
        for (int tries = 0; tries < 16; tries++) {
            double a = rnd.nextDouble() * Math.PI * 2, side = rnd.nextBoolean() ? 1 : -1;
            // never exactly the same place: up to 8% of the island's radius beside what the slider asks for
            double d = Math.abs(size * (0.74 * s.riverPlace() + (rnd.nextDouble() - 0.5) * 0.16)) * side;
            int count = Math.max(1, s.riverCount());
            // several that run the same way share the island between them
            double lane = count > 1 && spots != IslandSettings.RiverSpots.ANY ? (runIndex - (count - 1) / 2.0) * Math.min(0.62, 1.3 / count) * size + (rnd.nextDouble() - 0.5) * 0.1 * size : d;
            switch (spots) {
                case NORTH_SOUTH -> { a = Math.PI / 2 + (rnd.nextDouble() - 0.5) * 0.3 + (side > 0 ? Math.PI : 0); d = side > 0 ? -lane : lane; }
                case EAST_WEST -> { a = (rnd.nextDouble() - 0.5) * 0.3 + (side > 0 ? Math.PI : 0); d = side > 0 ? -lane : lane; }
                case SIDE_BY_SIDE -> { a = runDir + (rnd.nextDouble() - 0.5) * 0.2; d = lane; }
                case CROSSING -> { a = runDir + runIndex * Math.PI / count + (rnd.nextDouble() - 0.5) * 0.15; d = (rnd.nextDouble() - 0.5) * 0.08 * size; }
                default -> { }
            }
            double x = cx - Math.sin(a) * d, z = cz + Math.cos(a) * d;
            if (down) {   // starts on the slope of a mountain and runs away from it, to the edge
                double[] m = hills[runIndex % hills.length];
                double away = Math.hypot(m[0] - cx, m[1] - cz) > size * 0.15 ? Math.atan2(m[1] - cz, m[0] - cx) : a;
                a = away + (rnd.nextDouble() - 0.5) * (tries < 8 ? 1.6 : 3.4);
                x = m[0] + Math.cos(a) * m[2] * 0.72;
                z = m[1] + Math.sin(a) * m[2] * 0.72;
            } else if (spring) {   // the spring may lie anywhere along the line
                double along = (rnd.nextDouble() - 0.5) * 0.5 * size;
                x += Math.cos(a) * along;
                z += Math.sin(a) * along;
            }
            double phase = rnd.nextDouble() * Math.PI * 2, wob = rnd.nextDouble() * 300;
            if (inland(x, z) < 0.1) continue;
            List<double[]> fwd = trace(x, z, a, 1, bend, wave, phase, wob, size);
            List<double[]> back = spring ? List.of() : trace(x, z, a, -1, bend, wave, phase, wob, size);
            int len = fwd.size() + back.size();
            if (len * STEP < Math.max(12, size * 0.3)) continue;
            double close = 0, lift = 0;
            double[][] line = new double[len + 1][];
            for (int k = 0; k < back.size(); k++) line[k] = back.get(back.size() - 1 - k);
            line[back.size()] = new double[]{x, z};
            for (int k = 0; k < fwd.size(); k++) line[back.size() + 1 + k] = fwd.get(k);
            for (int k = 0; k <= len; k += 6) {
                double gap = 1e9;
                for (double[] u : used) gap = Math.min(gap, Math.hypot(u[0] - line[k][0], u[1] - line[k][1]));
                if (gap < half * 3 + 12) close++;
                lift += t.mountainAmp > 0 && t.land() != null ? t.land().lift((int) line[k][0], (int) line[k][1]) : 0;
            }
            double parts = len / 6 + 1;
            double score = Math.min(1.2, len * STEP / size) * 0.5 - (spots == IslandSettings.RiverSpots.CROSSING ? 0 : close) / parts * 2 - lift / parts / 40 + rnd.nextDouble() * 0.35;
            if (score > bestScore) {
                bestScore = score;
                best = line;
                bestHead = a;
                start = back.size();
            }
        }
        if (best == null) return false;
        int len = best.length;
        double wob = rnd.nextDouble() * 90;
        if (shape == IslandSettings.RiverShape.BRAIDED) {
            double sway = half * 1.9 + 3, k = Math.PI * 2 * STEP / Math.max(half * 16, size * 0.45), ph = rnd.nextDouble() * 6;
            int strands = half > 5 ? 3 : 2;
            for (int q = 0; q < strands; q++) {
                double[][] line = new double[len][];
                for (int i = 0; i < len; i++) {
                    double[] p = best[Math.max(0, i - 2)], e = best[Math.min(len - 1, i + 2)];
                    double l = Math.max(1e-6, Math.hypot(e[0] - p[0], e[1] - p[1]));
                    double o = sway * Math.sin(i * k + ph + q * Math.PI * 2 / strands) * Math.min(1, Math.min(i, len - 1 - i) * STEP / 20 + 0.2);
                    line[i] = new double[]{best[i][0] - (e[1] - p[1]) / l * o, best[i][1] + (e[0] - p[0]) / l * o};
                }
                paintRiver(widths(line, half * 0.62, wob + 9 * q, !down, true), body);
            }
        } else {
            Path main = widths(best, half, wob, !spring, true);
            paintRiver(main, body);
            if (spring) paintLake(new Lake(best[0][0], best[0][1], Math.max(3, half * 1.7), 0, IslandSettings.LakeShape.NATURAL, wob),
                    (int) Math.clamp(half * 0.6, 2, 5), body);
            if (shape == IslandSettings.RiverShape.FORKED) {
                int arms = 1 + (size > 90 ? rnd.nextInt(2) : 0);
                double side = rnd.nextBoolean() ? 1 : -1;
                for (int q = 0; q < arms; q++) {
                    int at = Math.clamp(start + (int) ((0.1 + 0.4 * rnd.nextDouble()) * (len - start)) * (q == 0 ? 1 : -1), 2, len - 3);
                    double[] p = best[at], e = best[at + 2];
                    double head = Math.atan2(e[1] - p[1], e[0] - p[0]) + side * (0.8 + 0.4 * rnd.nextDouble()) + (q == 0 ? 0 : Math.PI);
                    List<double[]> arm = trace(p[0], p[1], head, 1, 0.22, wave, 0, wob + 50 + q, size);
                    if (arm.size() * STEP > 10) paintRiver(widths(arm.toArray(new double[0][]), half * 0.66, wob + 30, false, true), body);
                }
            }
        }
        for (int i = 0; i < len; i += 4) used.add(best[i]);
        for (int i = 6; i < len - 6; i += 4) beside.add(new double[]{best[i][0], best[i][1], half});
        return true;
    }

    /** Follows a bending line until it leaves the land (or goes round in circles). */
    private List<double[]> trace(double x, double z, double head, int dir, double bend, double wave, double phase, double wob, double size) {
        List<double[]> out = new ArrayList<>();
        int max = (int) (size * 5 / STEP);
        for (int i = 1; i <= max; i++) {
            double sv = dir * i * STEP;
            double h = head + bend * Math.sin(sv / wave * Math.PI * 2 + phase) + (t.warpN.fbm(sv / (wave * 0.7) + wob, 4.5, 2) - 0.5) * (0.25 + bend) * 0.9;
            x += Math.cos(h) * STEP * dir;
            z += Math.sin(h) * STEP * dir;
            out.add(new double[]{x, z});
            if (!t.surelyLand(x, z) && !t.landAt(x, z)) {
                for (int k = 1; k <= 3; k++) {   // a little further, so the whole mouth is painted
                    out.add(new double[]{x + Math.cos(h) * STEP * dir * k, z + Math.sin(h) * STEP * dir * k});
                }
                return out;
            }
        }
        return out;
    }

    /** The width along the river: it changes a little, and opens up towards the ends that leave the island. */
    private Path widths(double[][] line, double half, double wob, boolean outA, boolean outB) {
        int len = line.length;
        double[] x = new double[len], z = new double[len], w = new double[len];
        double open = Math.max(25, len * STEP * 0.3), top = Math.max(half, Math.min(R * 0.3, half * (1 + 4 * s.riverMouth()) + 5 * s.riverMouth()));
        // Pull #21: narrows and wide pools, at spots of their own on every river
        double uneven = 0.4, wavy = 21;
        double[] pool = new double[0], poolSize = new double[0];
        if (t.v21) {
            SplittableRandom own = new SplittableRandom(seed ^ 0x21A1L ^ Double.doubleToLongBits(wob));
            uneven = 0.35 + 0.55 * own.nextDouble();
            wavy = 14 + 26 * own.nextDouble();
            pool = new double[Math.min(4, own.nextInt(3) + (int) (len * STEP / 260))];
            poolSize = new double[pool.length];
            for (int k = 0; k < pool.length; k++) {
                pool[k] = (0.12 + 0.76 * own.nextDouble()) * len;
                poolSize[k] = 0.5 + 0.9 * own.nextDouble();
            }
        }
        for (int i = 0; i < len; i++) {
            x[i] = line[i][0];
            z[i] = line[i][1];
            double end = 1e9;
            if (outA) end = i * STEP;
            if (outB) end = Math.min(end, (len - 1 - i) * STEP);
            double q = Math.clamp(1 - end / open, 0, 1);
            w[i] = (half + (top - half) * q * q) * (1 - uneven / 2 + uneven * t.shoreN.fbm(i * STEP / wavy + wob, 5.5, 2));
            for (int k = 0; k < pool.length; k++) {
                double e = (i - pool[k]) * STEP / (half * 2.2 + 5);
                w[i] = Math.min(Math.max(w[i], R * 0.2), w[i] * (1 + poolSize[k] * Math.exp(-e * e)));
            }
        }
        return new Path(x, z, w, outA, outB);
    }

    private void paintRiver(Path p, int body) {
        int len = p.x.length;
        for (int i = 0, next; i < len; i = next) {
            double w = Math.max(1.3, p.w[i]);
            next = i == len - 1 ? len : Math.min(len - 1, i + Math.max(1, (int) (w / 7)));   // wide discs overlap enough without the ones between
            boolean out = p.outA && i * STEP < p.w[0] + 7 || p.outB && (len - 1 - i) * STEP < p.w[len - 1] + 7;
            double deep = Math.clamp(w * 0.55, 1.6, 5);
            int r = (int) Math.ceil(w), px = (int) Math.round(p.x[i]), pz = (int) Math.round(p.z[i]);
            for (int x = px - r; x <= px + r; x++) {
                for (int z = pz - r; z <= pz + r; z++) {
                    double q = Math.hypot(x - p.x[i], z - p.z[i]) / w;
                    if (q < 1) paint(x, z, (int) Math.round(1 + (deep - 1) * (1 - q * q)), body, out);
                }
            }
        }
    }

    /** A river that runs in a ring around the middle and never leaves the island. */
    private boolean loop(SplittableRandom rnd, double cx, double cz, double size, double half, int body, List<double[]> used) {
        double part = Math.clamp(0.28 + 0.5 * s.riverPlace() + (rnd.nextDouble() - 0.5) * 0.12, 0.25, 0.82);
        double wob = rnd.nextDouble() * 200;
        int dirs = 64;
        double[] coast = new double[dirs];
        for (int i = 0; i < dirs; i++) {
            double a = i * Math.PI * 2 / dirs, last = 0;
            for (double d = 0; d < size * 1.3; d += 1.5) {
                if (!t.landAt(cx + Math.cos(a) * d, cz + Math.sin(a) * d)) break;
                last = d;
            }
            coast[i] = last;
        }
        double[] rr = new double[dirs];
        for (int i = 0; i < dirs; i++) {   // the coast without its small bays, so the ring stays smooth
            double sum = 0, low = 1e9;
            for (int k = -3; k <= 3; k++) {
                double c = coast[Math.floorMod(i + k, dirs)];
                sum += c;
                low = Math.min(low, c);
            }
            double a = i * Math.PI * 2 / dirs;
            double wave = 0.86 + 0.28 * t.warpN.fbm(Math.cos(a) * 1.6 + wob, Math.sin(a) * 1.6 - wob, 2);
            rr[i] = Math.min(sum / 7 * part * wave, (low - half - 6) * 0.88);
            if (rr[i] < half * 1.6 + 3) return false;
        }
        int len = (int) (Math.PI * 2 * size * part / STEP) + 8;
        double[][] line = new double[len][];
        for (int i = 0; i < len; i++) {
            double f = i * (double) dirs / len;
            int k = (int) f;
            double r = rr[k] + (rr[(k + 1) % dirs] - rr[k]) * (f - k), a = f * Math.PI * 2 / dirs;
            double x = Math.cos(a) * r, z = Math.sin(a) * r, bend = Math.max(12, r * 0.7), far = Math.min(r * 0.42, 60);
            line[i] = new double[]{cx + x + (t.warpN.fbm(x / bend + wob, z / bend, 2) - 0.5) * far, cz + z + (t.warpN.fbm(x / bend, z / bend - wob, 2) - 0.5) * far};
        }
        paintRiver(widths(line, half, wob, false, false), body);
        for (int i = 0; i < len; i += 4) used.add(line[i]);
        for (int i = 0; i < len; i += 4) beside.add(new double[]{line[i][0], line[i][1], half});
        return true;
    }

    private double inland(double x, double z) {
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        t.shape((int) Math.round(x), (int) Math.round(z), g);
        return g.land ? g.t : 0;
    }

    // ------------------------------------------------------------------ lakes
    /** long1 = how much longer than wide, rough = how ragged its shore is (both 1 on islands from before Pull #21). */
    private record Lake(double x, double z, double r, double turn, IslandSettings.LakeShape shape, double wob, double long1, double rough) {
        Lake(double x, double z, double r, double turn, IslandSettings.LakeShape shape, double wob) {
            this(x, z, r, turn, shape, wob, 1, 1);
        }

        double wide() { return r * reach(shape) * long1; }
    }

    /** How far from its middle a lake of this shape reaches, as a share of its radius. */
    private static double reach(IslandSettings.LakeShape shape) {
        return switch (shape) {
            case ROUND -> 1.05;
            case LONG -> 1.85;
            case CURVED -> 1.45;
            case NATURAL, WITH_ISLET -> 1.35;
            default -> 1.3;
        };
    }

    private void planLakes() {
        int count = s.lakeCount();
        // a place that needs something this island doesn't have: all over, as the menu says
        IslandSettings.LakePlace place = s.works(s.lakePlace()) ? s.lakePlace() : IslandSettings.LakePlace.SCATTERED;
        double[][] hills = t.land() == null ? new double[0][] : t.land().mountainSpots();
        int riverPoints = beside.size();
        if (riverPoints == 0 && place == IslandSettings.LakePlace.ALONG_RIVERS) place = IslandSettings.LakePlace.SCATTERED;
        SplittableRandom rnd = new SplittableRandom(seed ^ 0x19D0L);
        double dir = rnd.nextDouble() * Math.PI * 2;
        List<Lake> done = new ArrayList<>();
        int blobs = t.blobs.length;
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        for (int i = 0; i < count; i++) {
            IslandSettings.LakeShape shape = s.lakeShape();
            if (shape == IslandSettings.LakeShape.RANDOM) shape = IslandSettings.LakeShape.values()[rnd.nextInt(shape.ordinal())];
            double cx = t.bodyX, cz = t.bodyZ, size = R;
            if (blobs > 0) {
                CreatorTerrain.Blob b = bigBlob(i % Math.min(blobs, 6));
                cx = b.x();
                cz = b.z();
                size = b.r() * 0.85;
            }
            double wish = Math.max(4, size * (0.07 + 0.27 * s.lakeSize()) * (blobs > 0 ? 1.1 : Math.pow(count, -0.3)) * (0.8 + 0.4 * rnd.nextDouble()));
            if (place == IslandSettings.LakePlace.HIGH_GROUND) wish = Math.max(4, wish * 0.55);   // tops are small
            double long1 = 1, rough = 1;
            if (t.v21) {   // each lake its own size and shape
                wish = Math.max(4, wish * (0.62 + 0.8 * rnd.nextDouble()));
                if (shape == IslandSettings.LakeShape.NATURAL || shape == IslandSettings.LakeShape.WITH_ISLET) long1 = 1 + 0.55 * rnd.nextDouble();
                rough = 0.65 + 0.8 * rnd.nextDouble();
            }
            double[] hill = null;
            if (place == IslandSettings.LakePlace.CRATERS) {
                if (i >= hills.length) break;   // one lake to a crater
                hill = hills[i];
                wish = Math.max(3, Math.min(wish, hill[2] * 0.3 / (reach(shape) * long1)));
            }
            Lake best = null;
            for (double r = wish; best == null && r >= 3 && r > wish * 0.3; r *= 0.82) {
                double bestScore = 1e9, wide = r * reach(shape) * long1;
                for (int tries = 0; tries < 80; tries++) {
                    double a = rnd.nextDouble() * Math.PI * 2, d;
                    switch (blobs > 0 ? IslandSettings.LakePlace.MIDDLE : place) {
                        // the middle, but never the exact same spot; more lakes gather around it
                        case MIDDLE -> d = size * Math.min(0.6, 0.16 + 0.14 * i) * Math.sqrt(rnd.nextDouble());
                        case ONE_SIDE -> { a = dir + (rnd.nextDouble() - 0.5) * 1.9; d = size * (0.3 + 0.4 * rnd.nextDouble()); }
                        case NEAR_EDGE -> d = Math.max(0, size * 0.92 - wide - 4 - rnd.nextDouble() * size * 0.12);
                        // Pull #21
                        case NORTH_SIDE, EAST_SIDE, SOUTH_SIDE, WEST_SIDE -> {
                            double[] q = LandV18.side(place.ordinal() - IslandSettings.LakePlace.NORTH_SIDE.ordinal());
                            a = Math.atan2(q[1], q[0]) + (rnd.nextDouble() - 0.5) * 1.7;
                            d = size * (0.32 + 0.4 * rnd.nextDouble());
                        }
                        case RING -> { a = dir + (i + (rnd.nextDouble() - 0.5) * 0.4) * Math.PI * 2 / count; d = size * (0.5 + 0.12 * rnd.nextDouble()); }
                        default -> d = size * 0.85 * Math.sqrt(rnd.nextDouble());
                    }
                    double x = cx + Math.cos(a) * d, z = cz + Math.sin(a) * d;
                    if (blobs == 0 && tries < 60) {
                        if (hill != null) {
                            x = hill[0] + (rnd.nextDouble() - 0.5) * 3;
                            z = hill[1] + (rnd.nextDouble() - 0.5) * 3;
                        } else if (place == IslandSettings.LakePlace.MOUNTAIN_FOOT && hills.length > 0) {
                            double[] q = hills[(i + tries / 12) % hills.length];
                            double e = q[2] * (0.88 + 0.15 * rnd.nextDouble()) + wide;
                            x = q[0] + Math.cos(a) * e;
                            z = q[1] + Math.sin(a) * e;
                        } else if (place == IslandSettings.LakePlace.ALONG_RIVERS && rivers > 0) {
                            double[] q = beside.get(rnd.nextInt(riverPoints));
                            x = q[0];
                            z = q[1];
                        }
                    }
                    if (hill != null && tries >= 60) break;   // no room up there: no lake, never one somewhere else
                    double crowd = 0;
                    for (Lake o : done) {
                        double gap = Math.hypot(o.x - x, o.z - z) - (o.wide() + wide) * 0.85 - JOIN;
                        if (gap < 0) crowd += 1 - gap / r;
                    }
                    if (crowd > 0 && tries < 45) continue;
                    int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                    boolean ok = true;
                    for (int k = -1; k < 20 && ok; k++) {
                        double aa = k * Math.PI / 10, dd = k < 0 ? 0 : wide + 3;
                        int px = (int) Math.round(x + Math.cos(aa) * dd), pz = (int) Math.round(z + Math.sin(aa) * dd);
                        t.shape(px, pz, g);
                        if (!g.land || g.toEdge < 3) { ok = false; break; }
                        int top = t.naturalTop(px, pz, g);
                        lo = Math.min(lo, top);
                        hi = Math.max(hi, top);
                    }
                    if (!ok) continue;
                    double score = (hi - lo) + 40 * crowd + rnd.nextDouble() * 10;
                    if (place == IslandSettings.LakePlace.HIGH_GROUND) score = (hi - lo) * 0.12 - lo + 40 * crowd;
                    if (score < bestScore) {
                        bestScore = score;
                        best = new Lake(x, z, r, rnd.nextDouble() * Math.PI * 2, shape, rnd.nextDouble() * 90, long1, rough);
                    }
                }
            }
            if (best == null) continue;
            paintLake(best, (int) Math.clamp(Math.round((best.r * 0.15 + 1.5) * (t.v21 ? 0.6 + 0.9 * rnd.nextDouble() : 1)), 2, t.v21 ? 11 : 8), newBody(false));
            done.add(best);
            beside.add(new double[]{best.x, best.z, best.wide() * 0.8});
        }
        lakes = done.size();
    }

    private void paintLake(Lake l, int deep, int body) {
        double far = l.r * 2.1 * l.long1;
        int box = (int) Math.ceil(far) + 1, px = (int) Math.round(l.x), pz = (int) Math.round(l.z);
        for (int x = px - box; x <= px + box; x++) {
            for (int z = pz - box; z <= pz + box; z++) {
                if (Math.hypot(x - l.x, z - l.z) > far) continue;
                double q = inLake(l, x - l.x, z - l.z);
                if (q < 1) paint(x, z, (int) Math.round(1 + (deep - 1) * (1 - q * q)), body, false);
            }
        }
    }

    /** 0 in the middle of the lake, 1 at its shore, more outside. */
    private double inLake(Lake l, double dx, double dz) {
        // bend the plane first, so shores wander in soft bays instead of straight edges and points
        double bend = switch (l.shape) {
            case ROUND -> 0.12;
            case LONG, CURVED, FINGERS -> 0.42;
            default -> 0.85;
        } * l.r * l.rough, big = Math.max(5, l.r * 0.9), small = Math.max(3, l.r * 0.32);
        double bx = (t.warpN.fbm(dx / big + l.wob, dz / big, 2) - 0.5) * bend + (t.warpN.fbm(dx / small, dz / small + l.wob, 2) - 0.5) * bend * 0.35;
        double bz = (t.warpN.fbm(dx / big - 31, dz / big - l.wob, 2) - 0.5) * bend + (t.warpN.fbm(dx / small - l.wob, dz / small + 17, 2) - 0.5) * bend * 0.35;
        dx += bx;
        dz += bz;
        double c = Math.cos(l.turn), sn = Math.sin(l.turn), x = dx * c + dz * sn, z = dz * c - dx * sn, d;
        if (l.long1 != 1) {
            x /= l.long1;
            z *= Math.sqrt(l.long1);
        }
        d = Math.hypot(x, z);
        return switch (l.shape) {
            case ROUND -> d / l.r;
            case LONG -> Math.hypot(x / 1.7, z / 0.62) / l.r;
            case CURVED -> {   // a bent band: distance to an arc
                double ax = x + l.r * 0.75, near = Math.clamp(Math.atan2(z, ax), -1.2, 1.2);
                double e = Math.hypot(ax - Math.cos(near) * l.r * 0.95, z - Math.sin(near) * l.r * 0.95);
                yield e / (l.r * 0.42 * (1 - 0.35 * Math.abs(near) / 1.2));
            }
            case FINGERS -> {
                int arms = 3 + (int) (l.wob * 7) % 3;
                double f = Math.pow(0.5 + 0.5 * Math.cos(arms * Math.atan2(z, x)), 1.6);
                yield d / (l.r * (0.42 + 0.78 * f));
            }
            case WITH_ISLET -> l.r > 7 && d < l.r * 0.36 ? 2 : d / l.r;
            default -> Math.hypot(x / 1.12, z / 0.9) / l.r;
        };
    }

    // ================================================================== finishing
    /** Turns what was painted into levels, banks and shores, and forgets the painting. */
    private void finish() {
        int bodies = isSea.size();
        if (bodies == 0) { release(); return; }
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        boolean main = cell == null;
        boolean[] dead = new boolean[bodies];
        boolean[] dry = new boolean[n * n];   // not land, for cells beside water
        int[] tops = new int[n * n];
        List<int[]> rim = new ArrayList<>();
        // 1. no water in the sky, and none beside it except at the mouths
        for (int x = 1; x < n - 1; x++) {
            for (int z = 1; z < n - 1; z++) {
                int i = x * n + z;
                if (depth[i] == 0) continue;
                if (cell != null && (cell[i] & KIND) >= DIKE) dead[owner[i]] = true;   // a pond ran into older water: leave it out
                if (main && ((x | z) & 1) != 0 && t.surelyLand(x - off, z - off)) {   // one in four is enough to find the level
                    tops[i] = Integer.MIN_VALUE;
                    continue;
                }
                t.shape(x - off, z - off, g);
                if (!g.land) { dry[i] = true; continue; }
                tops[i] = g.t > 0.07 ? groundTop(x - off, z - off, g) : Integer.MIN_VALUE;
                if (g.toEdge > 3 + t.raggedAmp()) continue;
                boolean edge = t.touchesVoid(x - off, z - off);
                if (mouth[i]) { if (edge) rim.add(new int[]{x - off, z - off, i}); }
                else if (edge || g.toEdge < 1.5) dry[i] = true;
            }
        }
        for (int i = 0; i < dry.length; i++) if (dry[i] || depth[i] != 0 && dead[owner[i]]) depth[i] = 0;
        // 2. bodies whose banks would meet share a level
        int[][] dirs = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int x = JOIN; x < n - JOIN; x++) {
            for (int z = JOIN; z < n - JOIN; z++) {
                int i = x * n + z;
                if (depth[i] == 0) continue;
                for (int[] d : dirs) {
                    for (int k = 1; k <= JOIN; k++) {
                        int j = i + k * (d[0] * n + d[1]);
                        if (depth[j] != 0 && owner[j] != owner[i]) join(owner[i], owner[j]);
                    }
                }
            }
        }
        // 3. one level per group: just under the low ground along it
        int[] count = new int[bodies];
        int[] box = new int[bodies * 4];
        for (int b = 0; b < bodies; b++) { box[4 * b] = box[4 * b + 1] = n; box[4 * b + 2] = box[4 * b + 3] = -1; }
        int[][] hist = new int[bodies][];
        boolean[] sea = new boolean[bodies];
        for (int b = 0; b < bodies; b++) if (isSea.get(b)) sea[root(b)] = true;
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                int i = x * n + z;
                if (depth[i] == 0) continue;
                int b = root(owner[i]);
                box[4 * b] = Math.min(box[4 * b], x);
                box[4 * b + 1] = Math.min(box[4 * b + 1], z);
                box[4 * b + 2] = Math.max(box[4 * b + 2], x);
                box[4 * b + 3] = Math.max(box[4 * b + 3], z);
                if (tops[i] == Integer.MIN_VALUE || isSea.get(owner[i])) continue;
                if (hist[b] == null) hist[b] = new int[320];
                hist[b][Math.clamp(tops[i], 0, 319)]++;
                count[b]++;
            }
        }
        if (cell == null) {
            cell = new byte[n * n];
            level = new short[n * n];
        }
        int[] levels = new int[bodies];
        for (int b = 0; b < bodies; b++) {
            if (box[4 * b + 2] < 0) continue;
            int lv = t.baseTop - 3;
            if (count[b] > 0) {
                int seen = 0, low = -1, y = 0;
                for (; y < 320; y++) {
                    if (hist[b][y] > 0 && low < 0) low = y;
                    seen += hist[b][y];
                    if (seen > count[b] * 0.07) break;
                }
                lv = Math.min(y - 1, low + 3);
                if (sea[b]) lv = Math.clamp(lv, t.baseTop - 9, t.baseTop - 3);
            }
            levels[b] = Math.max(lv, CreatorTerrain.FLOOR_Y + 25);
        }
        // 4. the lowest first: a lake high up keeps its hill, where the sea below would have cut the ground away around it
        Integer[] order = new Integer[bodies];
        for (int b = 0; b < bodies; b++) order[b] = b;
        Arrays.sort(order, java.util.Comparator.comparingInt((Integer b) -> levels[b]));
        for (int b : order) {
            if (box[4 * b + 2] >= 0) spread(b, levels[b], sea[b], box[4 * b], box[4 * b + 1], box[4 * b + 2], box[4 * b + 3]);
        }
        exits(rim, levels);
        near = null;
        release();
    }

    private void release() {
        depth = null;
        owner = null;
        mouth = null;
    }

    /** Writes one group: its water, the bank around it, and how high the ground may stand further out. */
    private void spread(int body, int lv, boolean sea, int x0, int z0, int x1, int z1) {
        x0 = Math.max(0, x0 - REACH);
        z0 = Math.max(0, z0 - REACH);
        x1 = Math.min(n - 1, x1 + REACH);
        z1 = Math.min(n - 1, z1 + REACH);
        int w = x1 - x0 + 1, h = z1 - z0 + 1;
        float[] d = new float[w * h];
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < h; z++) {
                int i = (x + x0) * n + z + z0;
                d[x * h + z] = depth[i] != 0 && root(owner[i]) == body ? 0 : 1e9f;
            }
        }
        distances(d, w, h);
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < h; z++) {
                double e = Math.sqrt(d[x * h + z]);
                if (e >= REACH) continue;
                int i = (x + x0) * n + z + z0, was = cell[i] & KIND;
                if (e < 0.5) {
                    cell[i] = (byte) (depth[i] | WATER | (isSea.get(owner[i]) ? SAND : 0) | pondFluid);
                    level[i] = (short) lv;
                } else if (e <= BANK + 0.2) {
                    if (was == WATER) continue;
                    if (was == DIKE && level[i] >= lv) continue;
                    cell[i] = (byte) (DIKE | (sea && besideSea(i) ? SAND : 0));
                    level[i] = (short) lv;
                } else if (was == 0 || was == SHORE) {
                    int cap = lv + 1 + (int) CreatorTerrain.shoreRise(e - 0.5);
                    if (was == SHORE) {   // lower water is near too: its slope, but no lower than the hill that holds this water
                        double down = e - BANK;
                        cap = Math.max(Math.min(cap, level[i]), lv + 1 - (int) (0.8 * down + 0.02 * down * down));
                    }
                    cell[i] = SHORE;
                    level[i] = (short) Math.min(cap, 400);
                }
            }
        }
    }

    /** Only the sea has beaches, not the rivers that run into it. */
    private boolean besideSea(int i) {
        for (int a = -BANK; a <= BANK; a++) {
            for (int b = -BANK; b <= BANK; b++) {
                int j = i + a * n + b;
                if (j >= 0 && j < depth.length && depth[j] != 0 && isSea.get(owner[j])) return true;
            }
        }
        return false;
    }

    /** Squared distance to the nearest 0, in place (Felzenszwalb): first along z, then along x. */
    private static void distances(float[] d, int w, int h) {
        int m = Math.max(w, h);
        float[] f = new float[m], out = new float[m];
        int[] v = new int[m];
        float[] c = new float[m + 1];
        for (int x = 0; x < w; x++) {
            System.arraycopy(d, x * h, f, 0, h);
            line(f, out, v, c, h);
            System.arraycopy(out, 0, d, x * h, h);
        }
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) f[x] = d[x * h + z];
            line(f, out, v, c, w);
            for (int x = 0; x < w; x++) d[x * h + z] = out[x];
        }
    }

    private static void line(float[] f, float[] out, int[] v, float[] c, int len) {
        int k = -1;
        for (int q = 0; q < len; q++) {
            if (f[q] >= 1e9f) continue;
            float at = 0;
            while (k >= 0) {
                int p = v[k];
                at = ((f[q] + (float) q * q) - (f[p] + (float) p * p)) / (2f * q - 2f * p);
                if (at > c[k]) break;
                k--;
            }
            k++;
            v[k] = q;
            c[k] = k == 0 ? Float.NEGATIVE_INFINITY : at;
        }
        if (k < 0) {
            Arrays.fill(out, 0, len, 1e9f);
            return;
        }
        int j = 0;
        for (int q = 0; q < len; q++) {
            while (j < k && c[j + 1] < q) j++;
            out[q] = (float) (q - v[j]) * (q - v[j]) + f[v[j]];
        }
    }

    /** Groups the cells where water meets the open sky into waterfalls of at most about 16 blocks. */
    private void exits(List<int[]> rim, int[] levels) {
        List<int[]> left = new ArrayList<>();
        for (int[] r : rim) if (depth[r[2]] != 0) left.add(r);
        while (!left.isEmpty()) {
            int[] first = left.get(0);
            double sx = 0, sz = 0;
            int c = 0;
            List<int[]> rest = new ArrayList<>();
            for (int[] r : left) {
                if (Math.hypot(r[0] - first[0], r[1] - first[1]) <= 7 && root(owner[r[2]]) == root(owner[first[2]])) {
                    sx += r[0];
                    sz += r[1];
                    c++;
                } else {
                    rest.add(r);
                }
            }
            double x = sx / c, z = sz / c, ox = 0, oz = 0;
            for (int i = 0; i < 16; i++) {   // out = where the sky is
                double a = i * Math.PI / 8;
                if (!t.landAt(x + Math.cos(a) * 6, z + Math.sin(a) * 6)) { ox += Math.cos(a); oz += Math.sin(a); }
            }
            double l = Math.max(1e-6, Math.hypot(ox, oz));
            exits.add(new double[]{x, z, ox / l, oz / l, levels[root(owner[first[2]])], 7});
            left = rest;
        }
    }

    // ================================================================== reading
    private int at(int x, int z) {
        return cell == null || Math.abs(x) > off || Math.abs(z) > off ? 0 : cell[(x + off) * n + z + off];
    }

    /** Puts the water, its banks and its shores into one column of ground. */
    void apply(int x, int z, @Nonnull CreatorTerrain.Ground g) {
        int c = at(x, z), kind = c & KIND;
        if (kind == 0) return;
        int lv = level[(x + off) * n + z + off];
        if (kind == SHORE) {
            if (lv < g.top) {
                g.top = Math.max(lv, CreatorTerrain.FLOOR_Y + 3);
                g.shore = true;
            }
            return;
        }
        g.wet = true;
        if (kind == WATER) {
            g.top = Math.min(g.top, lv - (c & 15));
            g.fluid(g.top + 1, lv);
            g.sand = (c & SAND) != 0;
            g.altFluid = (c & ALT) != 0;
        } else {
            g.top = Math.clamp(g.top, lv + 1, lv + 2);
            g.sand = (c & SAND) != 0;
        }
        g.caveCeil = Math.min(g.caveCeil, lv - 14);
        g.wetFloor = Math.min(g.wetFloor, Math.min(g.top - 4, lv - 10));
    }

    boolean any() { return cell != null; }

    /** Blocks to the nearest water, or -1 if the island has none. */
    double distance(int x, int z) {
        if (cell == null) return -1;
        float[] m = near;
        if (m == null) {
            int k = n / NEAR + 1;
            m = new float[k * k];
            for (int i = 0; i < k; i++) {
                for (int j = 0; j < k; j++) {
                    int px = i * NEAR, pz = j * NEAR;
                    m[i * k + j] = px < n && pz < n && (cell[px * n + pz] & KIND) == WATER ? 0 : 1e9f;
                }
            }
            distances(m, k, k);
            nearN = k;
            near = m;
        }
        double fx = Math.clamp((x + off) / (double) NEAR, 0, nearN - 1.001), fz = Math.clamp((z + off) / (double) NEAR, 0, nearN - 1.001);
        int i = (int) fx, j = (int) fz;
        fx -= i;
        fz -= j;
        double a = Math.sqrt(m[i * nearN + j]), b = Math.sqrt(m[i * nearN + j + 1]);
        double c = Math.sqrt(m[(i + 1) * nearN + j]), d = Math.sqrt(m[(i + 1) * nearN + j + 1]);
        double r = NEAR * ((a * (1 - fz) + b * fz) * (1 - fx) + (c * (1 - fz) + d * fz) * fx);
        return r > 20_000 ? -1 : r;
    }
}
