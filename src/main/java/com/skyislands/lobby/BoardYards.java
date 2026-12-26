package com.skyislands.lobby;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.Builds;
import com.skyislands.util.Clockwork;

import javax.annotation.Nonnull;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pull #21: the ground around the lobby's boards, done once per world. Every board gets a small flat yard: level grass,
 * no trees or bushes, a path in front, a few flowers behind and at the ends, and a path from each row to the landing
 * circle. Only things that grow or lie there by nature are taken away; a column where something was built is left alone.
 * World thread only.
 */
final class BoardYards {

    /** A board: centre column, floor y, and the way it faces. */
    record Spot(int x, int y, int z, int fx, int fz) {
    }

    /** Half the yard's length along the board (boards stand 11 apart since Pull #38, so the yards of a row join up). */
    private static final int ALONG = 5;
    private static final int BACK = 3, FRONT = 6;
    /** The path runs over these rows in front of the board. */
    private static final int PATH_FROM = 3, PATH_TO = 4;
    /** Ground more than this above or below the board stays as it is (a cliff or the edge, not a bump). */
    private static final int MAX_STEP = 6;
    private static final int SKY = 34;
    private static final int TREE = 9;

    private static final String[] PATH = {"Soil_Pathway", "Soil_Gravel", "Rock_Stone_Cobble"};
    private static final String[] GRASS = {"Soil_Grass", "Grass"};
    private static final String[] DIRT = {"Soil_Dirt", "Dirt"};
    private static final String[][] FLOWERS = {{"Plant_Flower_Common_Yellow", "Plant_Flower_Yellow"}, {"Plant_Flower_Common_White"},
            {"Plant_Flower_Common_Red", "Plant_Flower_Red"}, {"Plant_Flower_Common_Blue", "Plant_Flower_Blue"}, {"Plant_Flower_Common_Pink"}};

    private final ChunkStore cs;
    private final Map<Integer, String> names = new HashMap<>();
    /** Columns no tree search may touch: the boards themselves (their posts are trunks too). */
    private final Set<Long> boards = new HashSet<>();

    private BoardYards(ChunkStore cs) {
        this.cs = cs;
    }

    /** False when a chunk isn't loaded yet (nothing was changed); call again later. */
    static boolean make(@Nonnull ChunkStore cs, @Nonnull double[] spawn, @Nonnull List<Spot> spots) {
        if (spots.isEmpty()) return true;
        int cx = (int) Math.floor(spawn[0]), cz = (int) Math.floor(spawn[2]);
        int x0 = cx, x1 = cx, z0 = cz, z1 = cz, y0 = 319, y1 = 0;
        for (Spot s : spots) {
            x0 = Math.min(x0, s.x); x1 = Math.max(x1, s.x);
            z0 = Math.min(z0, s.z); z1 = Math.max(z1, s.z);
            y0 = Math.min(y0, s.y); y1 = Math.max(y1, s.y);
        }
        int m = FRONT + TREE + 6;
        if (!PortalFrames.ensureLoaded(cs, x0 - m, y0 - 14, z0 - m, x1 + m, y1 + SKY + 8, z1 + m)) return false;
        BoardYards y = new BoardYards(cs);
        for (Spot s : spots) {
            for (int[] c : under(s.x, s.z, s.fx, s.fz)) y.boards.add(key(c[0], c[1]));
        }
        for (Spot s : spots) y.yard(s);
        // one path per row, from the middle of the row to the landing circle
        Map<String, List<Spot>> rows = new HashMap<>();
        for (Spot s : spots) rows.computeIfAbsent(s.fx + "," + s.fz, k -> new ArrayList<>()).add(s);
        for (List<Spot> row : rows.values()) y.walkway(row, cx, cz);
        return true;
    }

    /** The columns a board with a roof stands on. */
    private static List<int[]> under(int x, int z, int fx, int fz) {
        List<int[]> out = new ArrayList<>();
        for (int a = -Clockwork.SHRINE_BOARD_HALF; a <= Clockwork.SHRINE_BOARD_HALF; a++) {
            for (int b = -Clockwork.SHRINE_BOARD_DEEP; b <= Clockwork.SHRINE_BOARD_DEEP; b++) {
                int[] d = Builds.facing(a, b, fx, fz);
                out.add(new int[]{x + d[0], z + d[1]});
            }
        }
        return out;
    }

    /**
     * Pull #38: is there room for a board with a roof, or did somebody build something there? {@code old}: the flat boards that stand
     * now and go away, they don't count. Everything must be loaded.
     */
    static boolean free(@Nonnull ChunkStore cs, int x, int y, int z, int fx, int fz, @Nonnull List<Spot> old) {
        BoardYards v = new BoardYards(cs);
        for (Spot s : old) for (int k = -BoardShape.HALF; k <= BoardShape.HALF; k++) v.boards.add(key(s.x + ax(s) * k, s.z + az(s) * k));
        for (int[] c : under(x, z, fx, fz)) if (!v.boards.contains(key(c[0], c[1])) && v.built(c[0], c[1], y)) return false;
        return true;
    }

    /** Takes the plants and whole trees off the spot of a board with a roof. False if not loaded yet. */
    static boolean clearFor(@Nonnull ChunkStore cs, int x, int y, int z, int fx, int fz, int top) {
        int m = Clockwork.SHRINE_BOARD_HALF + TREE + 6;
        if (!PortalFrames.ensureLoaded(cs, x - m, y - 14, z - m, x + m, top + SKY + 8, z + m)) return false;
        BoardYards v = new BoardYards(cs);
        for (int[] c : under(x, z, fx, fz)) v.clearPlants(c[0], c[1], y + 1, y + SKY);
        return true;
    }

    private static int ax(Spot s) {
        return s.fz != 0 ? 1 : 0;
    }

    private static int az(Spot s) {
        return s.fx != 0 ? 1 : 0;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static int id(String... n) {
        return PortalFrames.blockIdByName(n);
    }

    private String name(int id) {
        if (id <= 0) return "";
        return names.computeIfAbsent(id, i -> {
            BlockType t = BlockType.getAssetMap().getAsset(i);
            return t == null || t.getId() == null ? "?" : t.getId();
        });
    }

    private static boolean wood(String n) {
        return n.startsWith("Wood_") && (n.contains("_Trunk") || n.contains("_Branch") || n.contains("_Roots"));
    }

    private static boolean grows(String n) {
        return n.startsWith("Plant_") || n.contains("Leaves") || n.contains("Mushroom") || wood(n);
    }

    /** Ground and rocks as the island is made of, nothing worked by hand. */
    private static boolean ground(String n) {
        if (n.startsWith("Soil_") || n.startsWith("Ore_")) return true;
        if (!n.startsWith("Rock_")) return false;
        for (String made : new String[]{"Brick", "Cobble", "Polished", "Smooth", "Pillar", "Stairs", "Half", "Slab", "Wall", "Beam", "Roof", "Decorative"}) {
            if (n.contains(made)) return false;
        }
        return true;
    }

    /** True if someone built in this column near the ground. */
    private boolean built(int x, int z, int floor) {
        for (int y = floor - 1; y <= floor + 10; y++) {
            int b = PortalFrames.blockAt(cs, x, y, z);
            if (b > 0 && !grows(name(b)) && !ground(name(b))) return true;
        }
        return false;
    }

    private void yard(Spot s) {
        int ax = ax(s), az = az(s);
        int grass = usualGrass(s), dirt = id(DIRT), path = id(PATH);
        if (grass <= 0) return;
        if (dirt <= 0) dirt = grass;
        for (int k = -ALONG; k <= ALONG; k++) {
            for (int f = -BACK; f <= FRONT; f++) {
                int x = s.x + ax * k + s.fx * f, z = s.z + az * k + s.fz * f;
                if (boards.contains(key(x, z)) || built(x, z, s.y)) continue;
                int g = PortalFrames.groundY(cs, x, z, s.y + 12, s.y - 12);
                if (g == PortalFrames.NONE || g == PortalFrames.UNLOADED || Math.abs(g - s.y) > MAX_STEP) continue;
                clearPlants(x, z, Math.min(g, s.y) + 1, s.y + SKY);
                for (int y = g; y > s.y; y--) PortalFrames.setAt(cs, x, y, z, 0);
                for (int y = Math.min(g, s.y - 1); y < s.y; y++) PortalFrames.setAt(cs, x, y, z, dirt);
                boolean walk = f >= PATH_FROM && f <= PATH_TO;
                PortalFrames.setAt(cs, x, s.y, z, walk && path > 0 ? path : grass);
                boolean bed = f < 0 || Math.abs(k) == ALONG && f <= 1;
                if (bed) flower(x, s.y + 1, z);
            }
        }
    }

    /** The grass this part of the lobby has, so the yard doesn't stand out. */
    private int usualGrass(Spot s) {
        Map<Integer, Integer> n = new HashMap<>();
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                int g = PortalFrames.groundY(cs, s.x + dx, s.z + dz, s.y + 8, s.y - 8);
                if (g < 0) continue;
                int b = PortalFrames.blockAt(cs, s.x + dx, g, s.z + dz);
                if (name(b).startsWith("Soil_Grass")) n.merge(b, 1, Integer::sum);
            }
        }
        return n.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElseGet(() -> id(GRASS));
    }

    private void flower(int x, int y, int z) {
        int h = Math.floorMod(x * 73856093 ^ z * 19349663, 997);
        if (h % 4 != 0) return;   // one spot out of four
        int f = id(FLOWERS[h / 4 % FLOWERS.length]);
        if (f > 0) PortalFrames.setAt(cs, x, y, z, f);
    }

    /** Three blocks wide, on the ground as it lies. */
    private void walkway(List<Spot> row, int cx, int cz) {
        Spot s = row.getFirst();
        int path = id(PATH);
        if (path <= 0) return;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (Spot b : row) {
            int a = s.fz != 0 ? b.x : b.z;
            lo = Math.min(lo, a - ALONG);
            hi = Math.max(hi, a + ALONG);
        }
        int mid = Math.clamp(s.fz != 0 ? cx : cz, lo + 1, hi - 1);
        int from = PATH_TO + 1;
        int len = s.fz != 0 ? Math.abs(cz - s.z) : Math.abs(cx - s.x);
        for (int f = from; f <= len; f++) {
            for (int w = -1; w <= 1; w++) {
                int x = s.fz != 0 ? mid + w : s.x + s.fx * f, z = s.fz != 0 ? s.z + s.fz * f : mid + w;
                if (Math.hypot(x - cx, z - cz) <= BoardShape.LANDING_RADIUS || boards.contains(key(x, z))) continue;
                int g = PortalFrames.groundY(cs, x, z, s.y + 12, s.y - 12);
                if (g < 0 || built(x, z, g)) continue;
                clearPlants(x, z, g + 1, g + SKY);
                PortalFrames.setAt(cs, x, g, z, path);
            }
        }
    }

    /** Takes the plants and leaves over a column away, and the whole tree if one stands in it. */
    private void clearPlants(int x, int z, int y0, int y1) {
        for (int y = y0; y <= y1; y++) {
            int b = PortalFrames.blockAt(cs, x, y, z);
            if (b <= 0) continue;
            String n = name(b);
            if (wood(n)) fell(x, y, z);
            else if (grows(n)) PortalFrames.setAt(cs, x, y, z, 0);
        }
    }

    /**
     * A tree that stands in a yard goes completely: its joined wood, then the leaves near that wood, except leaves that
     * hang closer to another tree. So no crown is left floating and the trees next to the yard stay whole.
     */
    private void fell(int x, int y, int z) {
        ArrayDeque<int[]> todo = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        List<int[]> logs = new ArrayList<>();
        todo.add(new int[]{x, y, z});
        seen.add(x + "," + y + "," + z);
        while (!todo.isEmpty() && logs.size() < 1500) {
            int[] p = todo.poll();
            logs.add(p);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int nx = p[0] + dx, ny = p[1] + dy, nz = p[2] + dz;
                        if (Math.abs(nx - x) > TREE || Math.abs(nz - z) > TREE || ny < y - 6 || ny > y + SKY) continue;
                        if (boards.contains(key(nx, nz)) || !wood(name(PortalFrames.blockAt(cs, nx, ny, nz)))) continue;
                        if (seen.add(nx + "," + ny + "," + nz)) todo.add(new int[]{nx, ny, nz});
                    }
                }
            }
        }
        for (int[] p : logs) PortalFrames.setAt(cs, p[0], p[1], p[2], 0);
        Set<String> looked = new HashSet<>();
        for (int[] p : logs) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dy = -3; dy <= 4; dy++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        int nx = p[0] + dx, ny = p[1] + dy, nz = p[2] + dz;
                        if (!looked.add(nx + "," + ny + "," + nz) || !name(PortalFrames.blockAt(cs, nx, ny, nz)).contains("Leaves")) continue;
                        if (!otherTree(nx, ny, nz)) PortalFrames.setAt(cs, nx, ny, nz, 0);
                    }
                }
            }
        }
    }

    private boolean otherTree(int x, int y, int z) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (!boards.contains(key(x + dx, z + dz)) && wood(name(PortalFrames.blockAt(cs, x + dx, y + dy, z + dz)))) return true;
                }
            }
        }
        return false;
    }
}
