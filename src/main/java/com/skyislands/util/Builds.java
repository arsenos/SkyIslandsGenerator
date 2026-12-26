package com.skyislands.util;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.Clockwork.Cell;
import com.skyislands.util.Clockwork.Part;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pull #27: puts the plans of {@link Clockwork} into a world. Every method runs on the world's own thread. */
public final class Builds {

    private static final int[] IDS = new int[Part.values().length];
    private static volatile Set<Integer> ours;

    private Builds() {
    }

    /** The block of a material on this server, or -1. */
    public static int id(Part p) {
        int i = IDS[p.ordinal()];
        if (i == 0) {
            i = PortalFrames.blockIdByName(p.names);
            if (i > 0) IDS[p.ordinal()] = i;
        }
        return i;
    }

    /** Where a cell of a board goes when the board's front looks at (fx, fz): its x runs along the board. */
    public static int[] turned(Cell c, int fx, int fz) {
        return fz != 0 ? new int[]{c.x(), c.y(), c.z()} : new int[]{c.z(), c.y(), c.x()};
    }

    /** Places a plan around (x, y, z). False if a spot wasn't loaded: call again later, what stands already stays. */
    public static boolean put(ChunkStore cs, int x, int y, int z, List<Cell> plan) {
        boolean all = true;
        for (Cell c : plan) {
            int id = id(c.part());
            if (id > 0) all &= PortalFrames.put(cs, x + c.x(), y + c.y(), z + c.z(), id);
        }
        return all;
    }

    /** Same for a board that faces (fx, fz). */
    public static boolean putTurned(ChunkStore cs, int x, int y, int z, int fx, int fz, List<Cell> plan) {
        boolean all = true;
        for (Cell c : plan) {
            int id = id(c.part());
            int[] d = turned(c, fx, fz);
            if (id > 0) all &= PortalFrames.put(cs, x + d[0], y + d[1], z + d[2], id);
        }
        return all;
    }

    /** Where a cell of a plan goes when the plan's front (south) looks to (fx, fz) instead: turned as a whole, not mirrored. */
    public static int[] facing(int x, int z, int fx, int fz) {
        for (int q = quarters(fx, fz); q > 0; q--) {
            int t = x;
            x = z;
            z = -t;
        }
        return new int[]{x, z};
    }

    /** Quarter turns from south to (fx, fz), as the server counts them: south 0, east 1, north 2, west 3. */
    public static int quarters(int fx, int fz) {
        return fz > 0 ? 0 : fx > 0 ? 1 : fz < 0 ? 2 : 3;
    }

    /** How a block of a plan is turned when the whole plan looks to (fx, fz). */
    public static int turn(int turn, int fx, int fz) {
        return turn - turn % 4 + (turn % 4 + quarters(fx, fz)) % 4;
    }

    /** Pull #38: places a plan with turned blocks, its front to (fx, fz). False if a spot wasn't loaded. */
    public static boolean putFacing(ChunkStore cs, int x, int y, int z, int fx, int fz, List<Cell> plan) {
        boolean all = true;
        for (Cell c : plan) {
            int id = id(c.part());
            if (id <= 0) continue;
            int[] d = facing(c.x(), c.z(), fx, fz);
            all &= PortalFrames.setAtIndex(cs, x + d[0], y + c.y(), z + d[1], id, turn(c.turn(), fx, fz))
                    || PortalFrames.blockAt(cs, x + d[0], y + c.y(), z + d[1]) == id;
        }
        return all;
    }

    /** True for a worked metal or gold block, or the dark face of a board: never part of the ground of an island. */
    public static boolean metal(int id) {
        if (id <= 0) return false;
        Set<Integer> s = ours;
        if (s == null) {
            s = new HashSet<>();
            for (Part p : Part.values()) {
                boolean stone = p == Part.STONE || p == Part.COBBLE;
                for (String n : p.names) {
                    if (stone || !(n.startsWith("Metal_") || n.startsWith("Rock_Gold_") || n.startsWith("Rock_Crystal_") || n.startsWith("Rock_Slate_Brick"))) continue;
                    int i = PortalFrames.blockIdByName(new String[]{n});
                    if (i > 0) s.add(i);
                }
            }
            ours = s;
        }
        return s.contains(id);
    }

    /**
     * The ground under a board that may already stand there. {@link PortalFrames#groundY} skips wood, so a wooden board was
     * never taken for the ground; the new metal ones would be, and a board built again would climb on top of itself.
     */
    public static int groundUnder(ChunkStore cs, int x, int z, int fromY, int toY) {
        int y = PortalFrames.groundY(cs, x, z, fromY, toY);
        while (y != PortalFrames.NONE && y != PortalFrames.UNLOADED && metal(PortalFrames.blockAt(cs, x, y, z))) {
            y = PortalFrames.groundY(cs, x, z, y - 1, toY);
        }
        return y;
    }

    /** True if this block is ground an island is made of (soil, sand, plain rock): nothing a player built. */
    public static boolean natural(int id) {
        if (id <= 0) return false;
        BlockType t = BlockType.getAssetMap().getAsset(id);
        if (t == null || t.getId() == null || !t.isCubeDrawType()) return false;
        String n = t.getId();
        if (n.startsWith("Soil_")) return !n.contains("Pathway") && !n.contains("Brick");
        return n.matches("Rock_[A-Za-z]+(_Mossy)?");
    }
}
