package com.skyislands.hub;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.Builds;
import com.skyislands.util.Clockwork;

import javax.annotation.Nullable;
import java.util.logging.Level;

/**
 * Block work for the hub (world thread only): the market on the trading island and the waypoint
 * board structure at the lobby. Both return "not yet" while their chunk sections aren't loaded
 * (missing sections are requested) so the caller simply tries again on its next tick.
 */
final class MarketBuilder {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final int NOT_READY = Integer.MIN_VALUE;

    /** What a waypoint board from before Pull #27 is made of, to take it down. */
    static final String[] POST = {"Wood_Oak_Trunk", "Wood_Hardwood_Planks"};
    static final String[] PLANKS = {"Wood_Hardwood_Planks", "Wood_Lightwood_Planks"};
    static final String[] LANTERN = {"Deco_Lantern", "Furniture_Human_Ruins_Lantern", "Furniture_Lumberjack_Lantern"};

    /** Stall origins (counter centre) are this far from the plaza centre on the four axes. */
    static final int STALL_RADIUS = 11;
    /** Unit vectors toward the outside, N/E/S/W stalls (north is -Z). */
    static final int[][] OUTWARD = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    private MarketBuilder() {
    }

    private static int id(String[] names) {
        return PortalFrames.blockIdByName(names);
    }

    /** Plaza floor Y at the trading island's spawn, or NOT_READY / the hint if unknown. */
    static int plazaY(ChunkStore cs, double[] spawn) {
        int cx = (int) Math.floor(spawn[0]), cz = (int) Math.floor(spawn[2]);
        int hint = (int) Math.floor(spawn[1]) - 2;
        int g = PortalFrames.groundY(cs, cx, cz, hint + 6, hint - 12);
        if (g == PortalFrames.UNLOADED) return NOT_READY;
        return g == PortalFrames.NONE ? hint : g;
    }

    /** Builds plaza + four stalls around the spawn point. Returns the plaza Y, or NOT_READY. */
    static int buildMarket(ChunkStore cs, double[] spawn) {
        int cx = (int) Math.floor(spawn[0]), cz = (int) Math.floor(spawn[2]);
        int hint = (int) Math.floor(spawn[1]) - 2;
        if (!PortalFrames.ensureLoaded(cs, cx - 16, hint - 14, cz - 16, cx + 16, hint + TREE_CLEAR_HEIGHT + 4, cz + 16)) return NOT_READY;
        int y0 = plazaY(cs, spawn);
        if (y0 == NOT_READY) return NOT_READY;
        int fill = Builds.id(Clockwork.Part.COBBLE);
        if (Builds.id(Clockwork.Part.STONE) <= 0 || Builds.id(Clockwork.Part.WOOD_FLOOR) <= 0 || fill <= 0) {
            LOG.at(Level.WARNING).log("[SkyIslands] Market: basic blocks missing on this server; skipped.");
            return y0;
        }

        // Trees (trunks, leaves, plants) over and around the plaza go first, so nothing hangs over the market.
        clearTrees(cs, cx, cz, y0 + 1, y0 + TREE_CLEAR_HEIGHT, TREE_CLEAR_RADIUS);

        // Pull #27: a big gear in the floor, then lamps and stalls with copper roofs. The centre stays open: /i market
        // lands players right there.
        for (Clockwork.Cell c : Clockwork.marketFloor(STALL_RADIUS)) {
            int id = Builds.id(c.part());
            setFloor(cs, cx + c.x(), y0, cz + c.z(), id > 0 ? id : fill, fill);
        }
        Builds.put(cs, cx, y0, cz, Clockwork.market(STALL_RADIUS));
        return y0;
    }

    /** Trees are removed this far (blocks) around the plaza centre, and this high above the plaza floor. */
    static final int TREE_CLEAR_RADIUS = 15;
    static final int TREE_CLEAR_HEIGHT = 32;

    /** True for blocks that belong to a tree or a plant (trunks, logs, branches, leaves, plants). */
    private static boolean isTreeBlock(int id) {
        if (id <= 0) return false;
        var map = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap();
        if (map == null) return false;
        var t = map.getAsset(id);
        if (t == null || t.getId() == null) return false;
        String n = t.getId();
        if (n.startsWith("Plant_") || n.contains("Leaves")) return true;
        return n.startsWith("Wood_") && (n.contains("Trunk") || n.contains("Log") || n.contains("Branch") || n.contains("Root"));
    }

    /** Removes tree and plant blocks in a circle, from y0 to y1. False if a section isn't loaded (call again). */
    static boolean clearTrees(ChunkStore cs, int cx, int cz, int y0, int y1, int radius) {
        boolean ok = true;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                for (int y = y0; y <= y1; y++) {
                    int cur = PortalFrames.blockAt(cs, cx + dx, y, cz + dz);
                    if (cur == -1) {
                        ok = false;
                        break;
                    }
                    if (isTreeBlock(cur)) PortalFrames.setAt(cs, cx + dx, y, cz + dz, 0);
                }
            }
        }
        return ok;
    }

    /**
     * Fix for markets built by older versions (a trunk lantern post and slabs stood at the plaza centre,
     * exactly where /i market lands, and trees could hang over the plaza): empties the 3x3 centre
     * above the floor and removes tree blocks above the market roofs. False if not loaded yet.
     */
    static boolean clearArrival(ChunkStore cs, double[] spawn, int y0) {
        int cx = (int) Math.floor(spawn[0]), cz = (int) Math.floor(spawn[2]);
        if (!PortalFrames.ensureLoaded(cs, cx - TREE_CLEAR_RADIUS, y0, cz - TREE_CLEAR_RADIUS,
                cx + TREE_CLEAR_RADIUS, y0 + TREE_CLEAR_HEIGHT + 2, cz + TREE_CLEAR_RADIUS)) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = y0 + 1; y <= y0 + 5; y++) {
                    int cur = PortalFrames.blockAt(cs, cx + dx, y, cz + dz);
                    if (cur == -1) return false;
                    if (cur > 0) PortalFrames.setAt(cs, cx + dx, y, cz + dz, 0);
                }
            }
        }
        // trees: anywhere above the stall roofs (y0 + 4), and inside the open plaza at any height
        if (!clearTrees(cs, cx, cz, y0 + 5, y0 + TREE_CLEAR_HEIGHT, TREE_CLEAR_RADIUS)) return false;
        return clearTrees(cs, cx, cz, y0 + 1, y0 + 4, 5);
    }

    /** Where merchant k stands (behind the counter of stall k), feet position. */
    static double[] merchantSpot(double[] spawn, int y0, int k) {
        int cx = (int) Math.floor(spawn[0]), cz = (int) Math.floor(spawn[2]);
        int ox = OUTWARD[k][0], oz = OUTWARD[k][1];
        return new double[]{cx + ox * (STALL_RADIUS + 1) + 0.5, y0 + 1.0, cz + oz * (STALL_RADIUS + 1) + 0.5};
    }

    /** Sets a floor block, fills small gaps below and clears plants/blocks above (up to 5). */
    private static void setFloor(ChunkStore cs, int x, int y0, int z, int id, int fill) {
        PortalFrames.setAt(cs, x, y0, z, id);
        for (int dy = 1; dy <= 3; dy++) {
            int cur = PortalFrames.blockAt(cs, x, y0 - dy, z);
            if (cur != 0) break;
            PortalFrames.setAt(cs, x, y0 - dy, z, fill);
        }
        for (int y = y0 + 1; y <= y0 + 5; y++) {
            int cur = PortalFrames.blockAt(cs, x, y, z);
            if (cur > 0) PortalFrames.setAt(cs, x, y, z, 0);
        }
    }

    // ------------------------------------------------------------------ waypoint board

    /** Board stands this many blocks south (+Z) of the lobby spawn, facing it (Pull #15 item 2: 5 further out). */
    static final int BOARD_OFFSET = 12;
    /** How high the waypoint board was up to Pull #35. */
    private static final int OLD_ROWS = 4;

    /** Pull #36: how many blocks high the panel is now. */
    static int boardRows() {
        return Math.max(OLD_ROWS, com.skyislands.lobby.BoardFace.blocks(HubService.boardContent(false)));
    }

    /**
     * Pull #15 (item 2): takes down a waypoint board built by an older version ({x, floorY, z}): its posts,
     * planks and lanterns above the floor. False if the chunks aren't loaded.
     */
    static boolean clearBoard(ChunkStore cs, int[] pos) {
        int bx = pos[0], f = pos[1], bz = pos[2];
        if (!PortalFrames.ensureLoaded(cs, bx - 4, f - 2, bz - 2, bx + 4, f + Clockwork.boardTop(boardRows()) + 1, bz + 1)) return false;
        java.util.Set<Integer> ours = new java.util.HashSet<>();
        for (String[] names : new String[][]{POST, PLANKS, LANTERN}) {
            for (String n : names) {
                int i = id(new String[]{n});
                if (i > 0) ours.add(i);
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int y = f + 1; y <= f + Clockwork.boardTop(boardRows()); y++) {
                int b = PortalFrames.blockAt(cs, bx + dx, y, bz);
                if (ours.contains(b) || Builds.metal(b)) PortalFrames.setAt(cs, bx + dx, y, bz, 0);
            }
        }
        return true;
    }

    /** Builds the board near the lobby spawn. Returns {x, floorY, z} or null if not loaded yet. */
    @Nullable
    static int[] buildBoard(ChunkStore cs, double[] spawn) {
        return buildBoard(cs, spawn, 0);
    }

    /** Pull #21: the French copy stands this many blocks east of the English one, in the same row. */
    static final int FRENCH_BOARD_EAST = 11;
    private static final int OLD_FRENCH_BOARD_EAST = 9;

    /**
     * Pull #38: World thread. Gives a flat waypoint board ({x, floorY, z}) its roof; the French one moves 2 blocks, so they don't touch. Its
     * position then, the same array when somebody built something there (it stays flat), null while not loaded.
     */
    @Nullable
    static int[] giveRoof(ChunkStore cs, double[] spawn, int[] pos, boolean french) {
        int x = french && pos[0] == (int) Math.floor(spawn[0]) + OLD_FRENCH_BOARD_EAST ? pos[0] + FRENCH_BOARD_EAST - OLD_FRENCH_BOARD_EAST : pos[0];
        int y = com.skyislands.lobby.BoardShape.roofSpot(cs, x, pos[1], pos[2], 0, -1, pos);
        if (y == PortalFrames.UNLOADED) return null;
        if (y == PortalFrames.NONE) return pos;
        if (!clearBoard(cs, pos)) return null;
        return com.skyislands.lobby.BoardShape.buildRoof(cs, x, y, pos[2], 0, -1, boardRows(), french) ? new int[]{x, y, pos[2]} : null;
    }

    /** Same, {@code east} blocks further east. */
    @Nullable
    static int[] buildBoard(ChunkStore cs, double[] spawn, int east) {
        int bx = (int) Math.floor(spawn[0]) + east;
        int bz = (int) Math.floor(spawn[2]) + BOARD_OFFSET;
        int hint = (int) Math.floor(spawn[1]) - 2;
        if (!PortalFrames.ensureLoaded(cs, bx - 4, hint - 14, bz - 2, bx + 4, hint + 20, bz + 1)) return null;
        int f = PortalFrames.NONE;
        for (int dx = -4; dx <= 4; dx++) {
            int g = Builds.groundUnder(cs, bx + dx, bz, hint + 8, hint - 12);   // not a board that stands here already
            if (g == PortalFrames.UNLOADED) return null;
            if (g != PortalFrames.NONE) f = Math.max(f, g);
        }
        if (f == PortalFrames.NONE) f = hint;
        return com.skyislands.lobby.BoardShape.buildRoof(cs, bx, f, bz, 0, -1, boardRows(), east != 0) ? new int[]{bx, f, bz} : null;
    }

    /** Pull #36: puts the flat board on this very spot. The old one was taken down with {@link #clearBoard}. Null if not loaded yet. */
    @Nullable
    static int[] stand(ChunkStore cs, int bx, int f, int bz) {
        int top = f + Clockwork.boardTop(boardRows());
        if (!PortalFrames.ensureLoaded(cs, bx - 4, f - 5, bz - 2, bx + 4, top + 1, bz + 1)) return null;
        int foot = Builds.id(Clockwork.Part.RIVETS);
        // clear the spot and a row in front
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                for (int y = f + 1; y <= top; y++) {
                    if (PortalFrames.blockAt(cs, bx + dx, y, bz + dz) > 0) PortalFrames.setAt(cs, bx + dx, y, bz + dz, 0);
                }
            }
            // no floating ends on uneven ground
            for (int dy = 0; dy <= 4; dy++) {
                if (foot <= 0 || PortalFrames.blockAt(cs, bx + dx, f - dy, bz) != 0) break;
                PortalFrames.setAt(cs, bx + dx, f - dy, bz, foot);
            }
        }
        Builds.put(cs, bx, f, bz, Clockwork.nightBoard(3, boardRows(), Clockwork.Part.TEAL_TIP));
        return new int[]{bx, f, bz};
    }
}
