package com.skyislands.worldgen;

import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.IslandSettings.Ruins;
import com.skyislands.util.Clockwork;

import javax.annotation.Nonnull;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Pull #19: old structures on the island. Up to two kinds (or a mix of all), how many, and how broken they are. Made of
 * the biome's own bricks. Each stands on dry, fairly flat ground away from the spawn area, and is filled down to the
 * ground, so nothing floats. Runs once while the CreatorTerrain is constructed; everything goes into its extras.
 */
final class StructuresV19 {

    private final CreatorTerrain t;
    private final IslandSettings s;
    private final long seed;
    private final double decay;
    private final double scale;
    private SplittableRandom rnd;

    // the structure that is being built: its middle, a quarter turn, its blocks
    private int ox, oz, turn;
    private BlockPalette.Decor dc;
    private int planks, log, bone, glow;

    StructuresV19(@Nonnull CreatorTerrain t, @Nonnull IslandSettings s, long seed) {
        this.t = t;
        this.s = s;
        this.seed = seed;
        this.decay = s.ruinDecay();
        this.scale = Math.clamp(t.mainR / 110.0, 0.55, 1.0);
    }

    private static final Ruins[] ALL = {Ruins.WEATHERED_PILLARS, Ruins.OVERGROWN_RUINS, Ruins.WATCHTOWERS, Ruins.TEMPLES,
            Ruins.PYRAMIDS, Ruins.VILLAGE, Ruins.GRAVEYARDS, Ruins.OLD_BRIDGES, Ruins.ARENAS, Ruins.STONE_GATES,
            Ruins.GIANT_HEADS, Ruins.OBELISKS, Ruins.SKY_SHIPS, Ruins.SKELETONS};
    /** Pull #27: the mix of an island made since then. The old list stays as it is, so older islands never change. */
    private static final Ruins[] ALL27 = java.util.stream.Stream.concat(java.util.Arrays.stream(ALL),
            java.util.stream.Stream.of(Ruins.CLOCKWORK_TOWERS, Ruins.GIANT_GEARS)).toArray(Ruins[]::new);

    /** Half the width it needs, in blocks. */
    private double room(Ruins k) {
        return switch (k) {
            case WEATHERED_PILLARS, GIANT_HEADS -> 5;
            case OVERGROWN_RUINS, STONE_GATES -> 6;
            case WATCHTOWERS -> 5;
            case OBELISKS -> 4;
            case TEMPLES, SKELETONS -> 4 + 7 * scale;
            case PYRAMIDS -> 2 + 9 * scale;
            case GRAVEYARDS -> 8;
            case SKY_SHIPS -> 10;
            case ARENAS -> 3 + 10 * scale;
            case VILLAGE -> 14;
            case OLD_BRIDGES -> 6;   // only its middle: the pillars reach down to any ground
            case CLOCKWORK_TOWERS -> 5.5;
            case GIANT_GEARS -> 6 + 6 * scale;
            default -> 6;
        };
    }

    /** How uneven the ground under it may be. */
    private int slope(Ruins k) {
        return switch (k) {
            case VILLAGE -> 9;   // every house looks for flat ground itself
            case OLD_BRIDGES -> 30;
            case WATCHTOWERS, OBELISKS, GIANT_HEADS, PYRAMIDS, CLOCKWORK_TOWERS, GIANT_GEARS -> 5;
            default -> 4;
        };
    }

    void plan() {
        List<Ruins> kinds = new ArrayList<>();
        if (s.ruins() != Ruins.NONE) kinds.add(s.ruins());
        if (s.ruins2() != Ruins.NONE && s.ruins2() != s.ruins()) kinds.add(s.ruins2());
        if (kinds.isEmpty()) return;
        rnd = new SplittableRandom(seed ^ 0x19F0L);
        double R = t.mainR, amount = s.ruinAmount();
        int n = Math.clamp((int) Math.round(Math.PI * R * R / 15000.0 * (0.25 + 2.4 * amount)), kinds.size(), 6 + (int) Math.round(24 * amount));
        for (int i = 0; i < n; i++) {
            Ruins k = kinds.get(i % kinds.size());
            Ruins[] all = t.v27 ? ALL27 : ALL;
            if (k == Ruins.MIXED) k = all[rnd.nextInt(all.length)];
            double need = room(k);
            for (int tries = 0; tries < 160; tries++) {
                double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * R * 0.9;
                int x = (int) Math.round(t.bodyX * 0.6 + Math.cos(a) * d), z = (int) Math.round(t.bodyZ * 0.6 + Math.sin(a) * d);
                if (Math.hypot(x - t.spawnX, z - t.spawnZ) < t.clearR + need + 5 || t.nearBasin(x, z, need * 2) || t.nearRuin(x, z, need + 4)) continue;
                if (!flat(x, z, need, slope(k) + (tries > 100 ? 2 : 0))) continue;
                if (!build(k, x, z)) continue;
                place();
                t.ruinSites.add(new double[]{x, z, need + 1});
                break;
            }
        }
    }

    private boolean flat(int x, int z, double r, int most) {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int i = -1; i < 16; i++) {
            double a = i * Math.PI / 4, d = i < 0 ? 0 : i < 8 ? r : r * 0.55;
            int px = (int) Math.round(x + Math.cos(a) * d), pz = (int) Math.round(z + Math.sin(a) * d);
            CreatorTerrain.Ground g = t.eval(px, pz);
            if (!g.land || g.wet || g.ravine || g.toEdge < 3 || t.extras.containsKey(CreatorTerrain.key(px, pz))) return false;
            lo = Math.min(lo, g.top);
            hi = Math.max(hi, g.top);
        }
        return hi - lo <= most;
    }

    private boolean build(Ruins k, int x, int z) {
        ox = x;
        oz = z;
        turn = rnd.nextInt(4);
        BlockPalette p = t.paletteAt(x, z);
        dc = p.decor;
        log = p.trunk > 0 ? p.trunk : dc.pillar;
        int w = BlockPalette.id("Wood_Softwood_Planks", "Wood_Hardwood_Planks", "Wood_Oak_Planks");
        planks = w > 0 ? w : log;
        int b = BlockPalette.id("Rock_Marble", "Rock_Quartzite");
        bone = b > 0 ? b : dc.brick;
        glow = dc.crystalBlock > 0 ? dc.crystalBlock : dc.pillar;
        switch (k) {
            case WEATHERED_PILLARS -> t.buildPillars(rnd, x, z, 3 + rnd.nextDouble() * 2, p, dc.lush);
            case OVERGROWN_RUINS -> t.buildWalls(rnd, x, z, 4 + rnd.nextInt(3), p);
            case WATCHTOWERS -> tower();
            case TEMPLES -> temple();
            case PYRAMIDS -> pyramid();
            case VILLAGE -> { return village(); }
            case GRAVEYARDS -> graveyard();
            case OLD_BRIDGES -> { return bridge(); }
            case ARENAS -> arena();
            case STONE_GATES -> gate();
            case GIANT_HEADS -> heads();
            case OBELISKS -> obelisk();
            case SKY_SHIPS -> ship();
            case SKELETONS -> skeleton();
            case CLOCKWORK_TOWERS -> clockworkTower();
            case GIANT_GEARS -> giantGears();
            default -> { return false; }
        }
        return true;
    }

    // ================================================================== small tools
    /** The blocks of the structure being built, by place; the first one put somewhere stays. */
    private final Map<Long, Integer> parts = new LinkedHashMap<>();

    private static long at(int x, int y, int z) {
        return ((long) (x + 4096) << 32) | ((long) (z + 4096) << 12) | y;
    }

    /** Puts the structure on the island, without the pieces that nothing holds up (a bit of wall above a missing one). */
    private void place() {
        ArrayDeque<Long> next = new ArrayDeque<>();
        Set<Long> held = new HashSet<>();
        for (long k : parts.keySet()) {
            CreatorTerrain.Ground g = t.eval((int) (k >> 32) - 4096, (int) (k >> 12 & 0xFFFFF) - 4096);
            if (g.land && (k & 0xFFF) <= g.top + 1 && held.add(k)) next.add(k);
        }
        long[] sides = {1L << 32, -(1L << 32), 1L << 12, -(1L << 12), 1, -1};
        while (!next.isEmpty()) {
            long k = next.poll();
            for (long d : sides) if (parts.containsKey(k + d) && held.add(k + d)) next.add(k + d);
        }
        for (Map.Entry<Long, Integer> e : parts.entrySet()) {
            long k = e.getKey();
            if (!held.contains(k)) continue;
            CreatorTerrain.Extra x = t.extra((int) (k >> 32) - 4096, (int) (k >> 12 & 0xFFFFF) - 4096);
            x.noDecor = true;
            x.point((int) (k & 0xFFF), e.getValue());
        }
        parts.clear();
    }

    /** Local (u, v) to island x, z: turned by quarters around the middle. */
    private int wx(int u, int v) {
        return ox + switch (turn) { case 0 -> u; case 1 -> -v; case 2 -> -u; default -> v; };
    }

    private int wz(int u, int v) {
        return oz + switch (turn) { case 0 -> v; case 1 -> u; case 2 -> -v; default -> -u; };
    }

    /** Ground height at (u, v), or MIN_VALUE where nothing may stand (no land, water, a ravine). */
    private int ground(int u, int v) {
        CreatorTerrain.Ground g = t.eval(wx(u, v), wz(u, v));
        return g.land && !g.wet && !g.ravine ? g.top : Integer.MIN_VALUE;
    }

    /** The highest ground in this box, so a floor on it needs no digging. */
    private int highest(int u0, int v0, int u1, int v1) {
        int y = Integer.MIN_VALUE;
        for (int u = u0; u <= u1; u++) for (int v = v0; v <= v1; v++) y = Math.max(y, ground(u, v));
        return y;
    }

    /** One block above the ground (or the ground block itself, for floors). */
    private void put(int u, int y, int v, int id) {
        int g = ground(u, v);
        if (id <= 0 || g == Integer.MIN_VALUE || y < g || y > CreatorTerrain.HARD_CAP_Y) return;
        parts.putIfAbsent(at(wx(u, v), y, wz(u, v)), id);
    }

    /** Fills from the ground up to and including {@code y}, so nothing hangs in the air. */
    private void fill(int u, int y, int v, int id) {
        int g = ground(u, v);
        if (g == Integer.MIN_VALUE) return;
        for (int yy = g + 1; yy <= y; yy++) put(u, yy, v, id);
        if (y <= g) put(u, g, v, id);
    }

    /** Old masonry: brick with some mossy and cracked stones. */
    private int stone(int u, int y, int v) {
        long h = Noise.hash3(seed ^ 0x19F1L, wx(u, v), y, wz(u, v)) >>> 9;
        int k = (int) (h % 10);
        return k < 2 ? dc.mossy : k < 4 ? dc.cobble : dc.brick;
    }

    /** 0..1, smooth over a few blocks: where a structure has fallen apart. */
    private double worn(double u, double v) {
        return Math.clamp((t.depthN.fbm((wx((int) u, (int) v)) / 3.7 + 3, (wz((int) u, (int) v)) / 3.7 - 8, 2) - 0.25) / 0.5, 0, 1);
    }

    /** How much of a wall this high still stands. */
    private int left(int u, int v, int height) {
        return (int) Math.round(height * (1 - Math.clamp(decay * 1.5 * worn(u, v) + (decay - 0.5) * 0.3, 0, 0.95)));
    }

    /** True if this part of a roof or floor is gone. */
    private boolean hole(int u, int v) {
        return worn(u + 40, v - 40) < decay * 1.05 - 0.1;
    }

    private void leaves(int u, int y, int v) {
        if (dc.ruinLeaves > 0 && Noise.random01(seed ^ 0x19F2L, wx(u, v), y, wz(u, v)) < 0.25) put(u, y, v, dc.ruinLeaves);
    }

    // ================================================================== the structures
    /** A round tower with a door, windows, and steps up the inside. */
    private void tower() {
        int base = highest(-3, -3, 3, 3), h = 9 + rnd.nextInt(6);
        for (int u = -4; u <= 4; u++) {
            for (int v = -4; v <= 4; v++) {
                double d = Math.hypot(u, v);
                if (d > 3.7) continue;
                fill(u, base, v, dc.cobble);
                if (d <= 2.4) continue;
                int top = left(u, v, h);
                for (int y = 1; y <= top; y++) {
                    boolean door = u == 0 && v < 0 && y <= 2;
                    boolean window = (u == 0 || v == 0) && (y == 6 || y == 10);
                    if (!door && !window) put(u, base + y, v, stone(u, y, v));
                }
                if (top >= h && (u + v & 1) == 0) put(u, base + h + 1, v, dc.brick);   // battlements where it's still whole
                else if (top < h) leaves(u, base + top + 1, v);
            }
        }
        int[][] ring = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};
        int up = (int) Math.round((h - 1) * (1 - 0.6 * decay));
        for (int y = 1; y <= up; y++) {   // one step up per block around a middle post
            int[] q = ring[(y + 1) % 8];
            put(q[0], base + y, q[1], dc.cobble);
            put(0, base + y, 0, dc.pillar);
        }
    }

    /** Steps up to a floor with columns all around, and what's left of the roof. */
    private void temple() {
        int hu = Math.max(3, (int) Math.round(5 * scale)), hv = Math.max(5, (int) Math.round(8 * scale)), h = 6;
        hu -= (hu + 1) % 2 == 0 ? 0 : 1;   // odd, so columns stand every other block
        hv -= hv % 2;
        int floor = highest(-hu - 1, -hv - 1, hu + 1, hv + 1) + 1;
        for (int u = -hu - 1; u <= hu + 1; u++) {
            for (int v = -hv - 1; v <= hv + 1; v++) {
                boolean step = Math.abs(u) > hu || Math.abs(v) > hv;
                fill(u, floor - 1, v, dc.cobble);
                if (!step) put(u, floor, v, hole(u, v) ? dc.mossy : dc.brick);
            }
        }
        for (int v = -hv; v <= hv; v++) {
            boolean row = v % 2 == 0;
            for (int u = -hu; u <= hu; u++) {
                boolean side = Math.abs(u) == hu && row, end = Math.abs(v) == hv && (u + hu) % 2 == 0 && u != 0;
                if (!side && !end) continue;
                int top = left(u, v, h);
                put(u, floor + 1, v, dc.pillarBase);
                for (int y = 2; y <= top; y++) put(u, floor + y, v, dc.pillar);
                if (top < h) leaves(u, floor + top + 1, v);
            }
            // a strip of roof stays up only where both of its columns do
            int a = v - Math.floorMod(v, 2), b = Math.min(hv, a + (row ? 0 : 2));
            boolean held = left(-hu, a, h) >= h && left(hu, a, h) >= h && left(-hu, b, h) >= h && left(hu, b, h) >= h;
            if (!held) continue;
            for (int u = -hu; u <= hu; u++) {
                put(u, floor + h + 1, v, dc.brick);
                int rise = (hu - Math.abs(u)) / 2;
                for (int y = 1; y <= rise; y++) put(u, floor + h + 1 + y, v, Math.abs(v) == hv || y == rise ? dc.brick : 0);
            }
        }
        int altar = hv - 2;
        put(0, floor + 1, altar, dc.pillarBase);
        put(0, floor + 2, altar, glow);
    }

    /** A pyramid in steps of one block, with a passage to a small room in the middle. */
    private void pyramid() {
        int half = Math.max(5, (int) Math.round(10 * scale)), base = highest(-half, -half, half, half);
        for (int u = -half; u <= half; u++) {
            for (int v = -half; v <= half; v++) {
                int k = half - Math.max(Math.abs(u), Math.abs(v));
                int gone = (int) Math.round(Math.max(0, worn(u, v) - 0.45) * 7 * decay);
                int top = Math.min(k + 1, half + 1 - (int) Math.round(3 * decay)) - Math.min(gone, k);
                fill(u, base, v, dc.cobble);
                boolean room = Math.abs(u) <= 1 && Math.abs(v) <= 1, way = u == 0 && v < 0;
                for (int y = 1; y <= top; y++) {
                    if ((room || way) && y <= (room ? 3 : 2) && half > 5) continue;
                    put(u, base + y, v, stone(u, y, v));
                }
            }
        }
        if (half > 5) put(0, base + 1, 1, glow);
    }

    /** A few small houses around a well. */
    private boolean village() {
        int houses = 0, mx = ox, mz = oz, n = 3 + rnd.nextInt(3);
        double a0 = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < n; i++) {
            double a = a0 + i * Math.PI * 2 / n;
            int d = 9 + rnd.nextInt(3);
            ox = mx + (int) Math.round(Math.cos(a) * d);
            oz = mz + (int) Math.round(Math.sin(a) * d);
            turn = Math.abs(Math.cos(a)) > Math.abs(Math.sin(a)) ? Math.cos(a) > 0 ? 3 : 1 : Math.sin(a) > 0 ? 0 : 2;   // the door faces the well
            if (!flat(ox, oz, 4, 4)) continue;
            house();
            houses++;
        }
        ox = mx;
        oz = mz;
        if (houses == 0) return false;
        int base = highest(-1, -1, 1, 1);
        for (int u = -1; u <= 1; u++) {
            for (int v = -1; v <= 1; v++) {
                fill(u, base, v, dc.cobble);
                if (u != 0 || v != 0) put(u, base + 1, v, stone(u, 1, v));
            }
        }
        boolean roof = decay < 0.6;
        for (int u = -1; u <= 1; u += 2) for (int y = 2; y <= (roof ? 4 : 2 + rnd.nextInt(3)); y++) put(u, base + y, 0, log);
        if (roof) for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) put(u, base + 5, v, planks);
        return true;
    }

    private void house() {
        int hu = 2 + rnd.nextInt(2), hv = 3, base = highest(-hu, -hv, hu, hv), h = 3;
        for (int u = -hu; u <= hu; u++) {
            for (int v = -hv; v <= hv; v++) {
                boolean wall = Math.abs(u) == hu || Math.abs(v) == hv, corner = Math.abs(u) == hu && Math.abs(v) == hv;
                fill(u, base, v, wall ? dc.cobble : hole(u, v) ? dc.mossy : planks);
                int top = corner ? h : left(u, v, h);
                if (wall) for (int y = 1; y <= top; y++) {
                    if (u == 0 && v == -hv && y <= 2) continue;   // door
                    if (y == 2 && Math.abs(u) == hu && v == 0) continue;   // window
                    put(u, base + y, v, corner ? log : y == 1 || decay > 0.6 ? stone(u, y, v) : planks);
                }
            }
        }
        for (int v = -hv; v <= hv; v++) {   // the roof in strips from wall to wall, some of them gone
            if (left(-hu, v, h) < h || left(hu, v, h) < h || hole(0, v)) continue;
            for (int u = -hu; u <= hu; u++) put(u, base + h + 1 + (hu - Math.abs(u)) / 2, v, planks);
        }
    }

    /** Rows of old gravestones inside a low wall, with a dead tree. */
    private void graveyard() {
        int hu = 6, hv = 5;
        for (int u = -hu; u <= hu; u++) {
            for (int v = -hv; v <= hv; v++) {
                int g = ground(u, v);
                if (g == Integer.MIN_VALUE) continue;
                boolean wall = Math.abs(u) == hu || Math.abs(v) == hv, corner = Math.abs(u) == hu && Math.abs(v) == hv;
                if (wall && !(v == -hv && Math.abs(u) <= 1)) {
                    if (corner || v == -hv && Math.abs(u) == 2) { put(u, g + 1, v, dc.pillar); put(u, g + 2, v, dc.brick); }
                    else if (worn(u, v) > decay * 0.8) put(u, g + 1, v, stone(u, 1, v));
                } else if (!wall && Math.floorMod(u, 2) == 0 && u != 0 && Math.floorMod(v, 3) == 0) {
                    double k = rnd.nextDouble();
                    if (k < 0.12 + 0.2 * decay) continue;   // an empty place
                    put(u, g + 1, v, stone(u, 7, v));
                    if (k > 0.75) put(u, g + 2, v, dc.brick);
                    put(u, ground(u, v - 1), v - 1, dc.gravel);
                }
            }
        }
        int g = ground(0, 3);
        if (g == Integer.MIN_VALUE) return;
        for (int y = 1; y <= 5; y++) put(0, g + y, 3, log);
        put(1, g + 4, 3, log);
        put(-1, g + 5, 3, log);
        put(0, g + 5, 2, log);
    }

    /** A long stone bridge on arches that leads nowhere now. Its pillars reach down to whatever ground is there. */
    private boolean bridge() {
        int gap = 7, spans = Math.max(3, (int) Math.round((3 + rnd.nextInt(3)) * scale)), half = gap * spans / 2;
        int high = Integer.MIN_VALUE, posts = 0;
        for (int v = -half; v <= half; v++) {
            if (Math.hypot(wx(0, v) - t.spawnX, wz(0, v) - t.spawnZ) < t.clearR + 6 || t.nearRuin(wx(0, v), wz(0, v), 4)) return false;
            int g = ground(0, v);
            if (g != Integer.MIN_VALUE && t.extras.containsKey(CreatorTerrain.key(wx(0, v), wz(0, v)))) return false;
            high = Math.max(high, g);
        }
        int[] post = new int[spans + 1];
        int deck = high + 6;
        for (int i = 0; i <= spans; i++) {
            int v = -half + i * gap;
            boolean ok = true;
            for (int u = -1; u <= 1; u++) for (int q = 0; q <= 1; q++) if (ground(u, v + q) == Integer.MIN_VALUE || deck - ground(u, v + q) > 26) ok = false;
            post[i] = ok ? deck : Integer.MIN_VALUE;
            if (ok) posts++;
        }
        if (posts < 3) return false;
        for (int i = 0; i <= spans; i++) {
            if (post[i] == Integer.MIN_VALUE) continue;
            int v = -half + i * gap;
            boolean cut = rnd.nextDouble() < decay * 0.35;   // a pillar that broke off
            int top = cut ? deck - 3 - rnd.nextInt(3) : deck;
            for (int u = -1; u <= 1; u++) for (int q = 0; q <= 1; q++) for (int y = ground(u, v + q) + 1; y <= top; y++) put(u, y, v + q, stone(u, y, v + q));
            if (cut) { post[i] = Integer.MIN_VALUE; continue; }
            for (int q = 0; q <= 1; q++) { put(-1, deck + 1, v + q, dc.brick); put(1, deck + 1, v + q, dc.brick); }
        }
        for (int i = 0; i <= spans; i++) {
            if (post[i] == Integer.MIN_VALUE) continue;
            for (int dir = -1; dir <= 1; dir += 2) {
                boolean on = i + dir >= 0 && i + dir <= spans && post[i + dir] != Integer.MIN_VALUE && worn(9, -half + (2 * i + dir) * gap / 2) > decay * 0.75;
                int reach = on ? 3 : rnd.nextInt(3);   // a broken arch still sticks out a little
                for (int k = 1; k <= reach; k++) {
                    int v = -half + i * gap + (dir > 0 ? 1 + k : -k);
                    int low = deck - (k == 1 ? 3 : k == 2 ? 1 : 0);
                    for (int u = -1; u <= 1; u++) for (int y = low; y <= deck; y++) over(u, y, v, stone(u, y, v));
                    if (on && worn(k, v) > decay * 0.6) { over(-1, deck + 1, v, dc.brick); over(1, deck + 1, v, dc.brick); }
                }
            }
        }
        for (int v = -half; v <= half + 1; v += 6) t.ruinSites.add(new double[]{wx(0, v), wz(0, v), 5});
        return true;
    }

    /** Like put, but also over water, ravines and the open sky (for the arches of a bridge). */
    private void over(int u, int y, int v, int id) {
        int x = wx(u, v), z = wz(u, v);
        CreatorTerrain.Ground g = t.eval(x, z);
        if (id <= 0 || g.land && y <= Math.max(g.top, g.fluidHi) || Math.abs(x) > t.extent || Math.abs(z) > t.extent) return;
        parts.putIfAbsent(at(x, y, z), id);
    }

    /** Rings of stone seats around a sand floor, with four gates. */
    private void arena() {
        int R = Math.max(8, (int) Math.round(12 * scale)), in = R - 5, base = highest(-R, -R, R, R);
        for (int u = -R; u <= R; u++) {
            for (int v = -R; v <= R; v++) {
                double d = Math.hypot(u, v);
                if (d > R + 0.3) continue;
                boolean gate = Math.abs(u) <= 1 || Math.abs(v) <= 1;
                fill(u, base, v, d <= in ? dc.sand : dc.cobble);
                if (d <= in || gate) continue;
                boolean wall = d > R - 0.8;
                int h = wall ? 6 : 1 + (int) ((d - in) / 1.5);
                int top = wall ? Math.max(3, left(u, v, h)) : Math.max(1, h - (worn(u, v) < decay * 0.5 ? 1 : 0));
                for (int y = 1; y <= top; y++) put(u, base + y, v, stone(u, y, v));
                if (wall && top < h) leaves(u, base + top + 1, v);
            }
        }
    }

    /** A great gate that stands alone, with steps on both sides. */
    private void gate() {
        int base = highest(-5, -2, 5, 2), h = 7 + rnd.nextInt(3);
        boolean whole = rnd.nextDouble() > decay * 0.7;
        for (int u = -5; u <= 5; u++) for (int v = -2; v <= 2; v++) fill(u, base, v, dc.cobble);
        for (int side = -1; side <= 1; side += 2) {
            int top = whole || side < 0 ? h : 3 + rnd.nextInt(3);
            for (int k = 3; k <= 4; k++) for (int v = -1; v <= 1; v++) for (int y = 1; y <= top - (whole ? 0 : k == 4 ? 1 : 0); y++) put(side * k, base + y, v, stone(side * k, y, v));
            put(side * 5, base + 1, 0, dc.pillarBase);
            put(side * 5, base + 2, 0, glow);
        }
        for (int u = -4; u <= (whole ? 4 : -1); u++) {
            for (int v = -1; v <= 1; v++) {
                put(u, base + h + 1, v, stone(u, h, v));
                if (whole && Math.abs(u) <= 3) put(u, base + h + 2, v, dc.brick);
            }
            if (whole && Math.abs(u) == 2) for (int v = -1; v <= 1; v++) put(u, base + h, v, dc.brick);   // rounds the corners
        }
        if (whole) put(0, base + h + 3, 0, glow);
    }

    /** One to three huge stone heads that look the same way. */
    private void heads() {
        int n = scale > 0.8 ? 1 + rnd.nextInt(3) : 1;
        for (int i = 0; i < n; i++) {
            int u0 = n == 1 ? 0 : n == 2 ? -3 + 6 * i : -5 + 5 * i;
            int h = 6 + rnd.nextInt(3) - (int) Math.round(decay * 2 * rnd.nextDouble()), base = highest(u0 - 1, -1, u0 + 1, 1);
            for (int u = -1; u <= 1; u++) {
                for (int v = -1; v <= 1; v++) {
                    fill(u0 + u, base, v, dc.boulder);
                    for (int y = 1; y <= h; y++) {
                        if (v == -1 && Math.abs(u) == 1 && y == h - 2) continue;   // eyes
                        put(u0 + u, base + y, v, Noise.random01(seed ^ 0x19F3L, u0 + u, y, v) < 0.2 ? dc.boulderMossy : dc.boulder);
                    }
                }
                int f = ground(u0 + u, -2);
                if (f != Integer.MIN_VALUE) put(u0 + u, base + h - 1, -2, dc.boulder);   // brow
            }
            put(u0, base + h - 2, -2, dc.boulder);   // nose
            put(u0, base + h - 3, -2, dc.boulder);
            put(u0 - 2, base + h - 2, 0, dc.boulder);   // ears
            put(u0 + 2, base + h - 2, 0, dc.boulder);
        }
    }

    /** A tall stone needle with glowing crystal in it, on a small square. */
    /** Pull #27: a copper tower with a gear for a clock on every side, a stair inside and a crystal on its roof. */
    private void clockworkTower() {
        int base = highest(-4, -4, 4, 4), h = 12 + rnd.nextInt(4), foot = BlockPalette.id(Clockwork.Part.STONE.names);
        for (int u = -4; u <= 4; u++) for (int v = -4; v <= 4; v++) if (Math.hypot(u, v) <= 3.7) fill(u, base, v, foot);
        for (Clockwork.Cell c : Clockwork.tower(h)) {
            // a wall broken off here takes the roof and the clock over it along
            if (c.y() > left(Math.clamp(c.x(), -3, 3), Math.clamp(c.z(), -3, 3), h) && (c.y() <= h || decay > 0.2 && worn(c.x(), c.z()) > 1 - decay)) continue;
            put(c.x(), base + c.y(), c.z(), BlockPalette.id(c.part().names));
        }
    }

    /** Pull #27: two huge gears that stand half in the ground, tooth in tooth, and a small one that lies beside them. */
    private void giantGears() {
        double r1 = Math.round(4.4 + 4 * scale), r2 = Math.round(2.4 + 2 * scale);
        int m1 = (int) -r2, m2 = (int) (r1 - 1);
        int y1 = highest(m1 - 2, 0, m1 + 2, 1) + (int) Math.round(r1 * 0.45), y2 = highest(m2 - 1, 0, m2 + 1, 1) + (int) Math.round(r2 * 0.5);
        wheel(m1, y1, r1 + 0.4, Clockwork.Part.PURPLE);
        wheel(m2, y2, r2 + 0.4, Clockwork.Part.TEAL);
        int fv = -4, flat = highest(-3, fv - 3, 3, fv + 3) + 1, under = BlockPalette.id(Clockwork.Part.RIVETS.names);
        for (int u = -3; u <= 3; u++) {
            for (int v = -3; v <= 3; v++) {
                Clockwork.Part p = Clockwork.gear(u, v, 3.7, Clockwork.Part.GOLD);
                if (p == null || gone(u, v)) continue;
                fill(u, flat - 1, fv + v, under);
                put(u, flat, fv + v, BlockPalette.id(p.names));
            }
        }
    }

    private void wheel(int u, int y, double radius, Clockwork.Part crystal) {
        for (Clockwork.Cell c : Clockwork.wheel(radius, crystal)) {
            if (gone(c.x() + u, c.y())) continue;
            boolean old = c.part() == Clockwork.Part.COPPER && Noise.random01(seed ^ 0x27C2L, wx(c.x() + u, c.z()), c.y(), wz(c.x() + u, c.z())) < 0.3;
            put(u + c.x(), y + c.y(), c.z(), BlockPalette.id((old ? Clockwork.Part.RIVETS : c.part()).names));
        }
    }

    /** True where a piece of a gear has broken off. */
    private boolean gone(int a, int b) {
        return worn(a, b) > 1.12 - 0.62 * decay;
    }

    private void obelisk() {
        int base = highest(-3, -3, 3, 3), h = 9 + rnd.nextInt(6);
        int top = h - (int) Math.round(decay * h * 0.45 * rnd.nextDouble());
        for (int u = -3; u <= 3; u++) {
            for (int v = -3; v <= 3; v++) {
                int m = Math.max(Math.abs(u), Math.abs(v));
                fill(u, base, v, m == 3 ? dc.cobble : dc.brick);
                if (m <= 1) for (int y = 1; y <= (u == 0 && v == 0 ? top : Math.abs(u) + Math.abs(v) == 1 ? Math.min(top, h * 2 / 3) : 1); y++) {
                    boolean mark = u == 0 != (v == 0) && y % 4 == 3;
                    put(u, base + y, v, mark ? glow : dc.brick);
                }
                if (Math.abs(u) == 3 && Math.abs(v) == 3) { put(u, base + 1, v, dc.pillar); if (worn(u, v) > decay * 0.7) put(u, base + 2, v, dc.pillar); }
            }
        }
        if (top >= h - 1) put(0, base + top + 1, 0, glow);
    }

    /** The wreck of a wooden sky ship, broken in the middle, its bow in the ground. */
    private void ship() {
        int base = highest(-3, -9, 3, 9);
        int broken = -1 + rnd.nextInt(3), wide = (int) Math.round(decay * 3);
        for (int v = -9; v <= 9; v++) {
            if (v >= broken && v < broken + wide) continue;
            double q = v < 0 ? (v + 3) / 7.0 : (v - 3) / 9.0;   // pointed bow, wide stern
            int hw = (int) Math.round(3 * Math.sqrt(Math.max(0.04, 1 - (v < -3 || v > 3 ? q * q : 0))));
            int up = v > 6 ? 5 : v < -7 ? 4 : 3;
            for (int u = -hw; u <= hw; u++) {
                boolean side = Math.abs(u) == hw;
                fill(u, base, v, planks);
                put(u, base + 1, v, Math.abs(u) == 0 ? log : planks);
                int top = side || Math.abs(v) == 9 ? Math.max(1, left(u, v, up)) : v > 5 && !hole(u, v) ? 3 : 1;
                if (side || Math.abs(v) == 9) for (int y = 2; y <= top; y++) put(u, base + y, v, (v & 3) == 0 ? log : planks);
                else if (top == 3) { put(u, base + 2, v, planks); put(u, base + 3, v, planks); }   // the raised deck at the stern
            }
        }
        int mast = broken > 0 ? -4 : 4, h = 5 + rnd.nextInt(5);
        for (int y = 2; y <= h; y++) put(0, base + y, mast, log);
        if (h > 7) for (int u = -2; u <= 2; u++) put(u, base + h - 1, mast, log);
        for (int k = 3; k <= 6; k++) fill(k, base, broken, log);   // the other mast lies beside it
    }

    /** The bones of something huge: a skull, a spine and ribs. */
    private void skeleton() {
        int len = Math.max(8, (int) Math.round(14 * scale)), half = len / 2;
        int base = highest(-4, -half - 3, 4, half);
        int before = 0;
        for (int v = -half; v <= half; v++) {
            double q = (v + half) / (double) len;   // 0 at the skull, 1 at the tail
            int spine = base + Math.max(1, (int) Math.round(5.4 * Math.sin(Math.PI * Math.min(1, 0.28 + 0.78 * q))));
            int r = (int) Math.round(3.6 * Math.sin(Math.PI * Math.min(1, 0.2 + 0.8 * q)));
            boolean rib = Math.floorMod(v, 2) == 0 && r >= 2;
            put(0, spine, v, bone);
            if (v > -half && before != spine) for (int y = Math.min(before, spine); y <= Math.max(before, spine); y++) put(0, y, v, bone);
            before = spine;
            if (!rib) { if (spine - base <= 1) fill(0, spine, v, bone); continue; }
            for (int side = -1; side <= 1; side += 2) {
                boolean cut = worn(side * 3, v) < decay * 0.55;
                for (int k = 1, last = spine; k <= r; k++) {
                    int y = spine - (int) Math.round((spine - base) * (1 - Math.sqrt(Math.max(0, 1 - (double) k * k / ((r + 0.4) * (r + 0.4))))));
                    for (int yy = y; yy <= last; yy++) put(side * k, yy, v, bone);
                    last = y;
                    if (k == r && !cut) for (int yy = ground(side * k, v) + 1; yy < y; yy++) put(side * k, yy, v, bone);
                }
            }
        }
        for (int u = -2; u <= 2; u++) {   // skull, with a long snout
            for (int v = -half - 4; v <= -half - 1; v++) {
                if (v < -half - 2 && Math.abs(u) == 2) continue;
                int top = v < -half - 2 ? 2 : 4;
                for (int y = 1; y <= top; y++) {
                    if (Math.abs(u) == 2 && v == -half - 2 && y == 3) continue;   // eyes
                    if (y == 1 && v == -half - 4 && u == 0) continue;
                    put(u, base + y, v, bone);
                }
                fill(u, base, v, bone);
            }
        }
    }
}
