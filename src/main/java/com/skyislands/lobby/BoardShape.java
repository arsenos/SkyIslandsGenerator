package com.skyislands.lobby;

import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.Builds;
import com.skyislands.util.Clockwork;

/**
 * The block work for batch 12 (world thread only): the lobby boards' shape and the landing circle. A board is 9 blocks wide
 * and 5 deep, with a roof (Pull #38, {@link Clockwork#shrineBoard}), as tall as its text needs. Where that has no room it keeps
 * the flat shape of Pull #36: 7 wide, a slate post at each end, a dark back between them. The look itself is in {@link Clockwork}.
 * Methods return false while their chunk sections aren't loaded (they're requested); the caller tries again.
 */
public final class BoardShape {

    static final int HALF = 3;
    /** Landing circle radius (blocks). The arrival puts players within 3 blocks of the lobby spawn. */
    static final double LANDING_RADIUS = 5.5;
    private static final int CLEAR_ABOVE = 4;

    private BoardShape() {
    }

    /** Along-the-board axis for a board facing (fx, fz). */
    private static int ax(int fx, int fz) {
        return fz != 0 ? 1 : 0;
    }

    private static int az(int fx, int fz) {
        return fx != 0 ? 1 : 0;
    }

    /** Floor y under the board's footprint (highest ground), searched around yHint. UNLOADED if not loaded. */
    static int floorAt(ChunkStore cs, int x, int z, int fx, int fz, int yHint) {
        int ax = ax(fx, fz), az = az(fx, fz);
        int hint = yHint - 2;
        if (!PortalFrames.ensureLoaded(cs, x - HALF - 1, hint - 14, z - HALF - 1, x + HALF + 1, hint + 20, z + HALF + 1)) {
            return PortalFrames.UNLOADED;
        }
        int f = PortalFrames.NONE;
        for (int k = -HALF; k <= HALF; k++) {
            int g = PortalFrames.groundY(cs, x + ax * k, z + az * k, hint + 8, hint - 12);
            if (g == PortalFrames.UNLOADED) return PortalFrames.UNLOADED;
            if (g != PortalFrames.NONE) f = Math.max(f, g);
        }
        return f == PortalFrames.NONE ? hint : f;
    }

    // ------------------------------------------------------------------ Pull #38: the board with a roof

    private static final int WIDE = Clockwork.SHRINE_BOARD_HALF, DEEP = Clockwork.SHRINE_BOARD_DEEP;

    /** The highest natural ground under a board with a roof, looked for around yHint; UNLOADED if not loaded. */
    static int roofFloorAt(ChunkStore cs, int x, int z, int fx, int fz, int yHint) {
        int hint = yHint - 2, f = PortalFrames.NONE;
        if (!PortalFrames.ensureLoaded(cs, x - WIDE - 1, hint - 14, z - WIDE - 1, x + WIDE + 1, hint + 20, z + WIDE + 1)) return PortalFrames.UNLOADED;
        for (int a = -WIDE; a <= WIDE; a++) {
            for (int b = -DEEP; b <= DEEP; b++) {
                int[] d = Builds.facing(a, b, fx, fz);
                int g = Builds.groundUnder(cs, x + d[0], z + d[1], hint + 8, hint - 12);   // not the top of an old metal board that still stands here
                if (g == PortalFrames.UNLOADED) return g;
                if (g != PortalFrames.NONE) f = Math.max(f, g);
            }
        }
        return f == PortalFrames.NONE ? hint : f;
    }

    /** The floor for a roof where a flat board ({x, floorY, z} in {@code old}) stands now, UNLOADED, or NONE when somebody built something there. */
    public static int roofSpot(ChunkStore cs, int x, int yHint, int z, int fx, int fz, int[] old) {
        int m = 24;
        if (!PortalFrames.ensureLoaded(cs, x - m, yHint - 20, z - m, x + m, yHint + 60, z + m)) return PortalFrames.UNLOADED;
        int y = roofFloorAt(cs, x, z, fx, fz, yHint + 2);
        if (y == PortalFrames.UNLOADED) return y;
        return BoardYards.free(cs, x, y, z, fx, fz, java.util.List.of(new BoardYards.Spot(old[0], old[1], old[2], fx, fz))) ? y : PortalFrames.NONE;
    }

    /** Builds a board with a roof whose step lies in the ground at {@code y}. False if not loaded yet: nothing was changed then. */
    public static boolean buildRoof(ChunkStore cs, int x, int y, int z, int fx, int fz, int rows, boolean teal) {
        int top = y + rows + Clockwork.SHRINE_BOARD_ROOF;
        if (!BoardYards.clearFor(cs, x, y, z, fx, fz, top)) return false;
        int foot = Builds.id(Clockwork.Part.MARBLE);
        for (int a = -WIDE; a <= WIDE; a++) {
            for (int b = -DEEP; b <= DEEP + 1; b++) {
                int[] d = Builds.facing(a, b, fx, fz);
                int bx = x + d[0], bz = z + d[1];
                for (int h = y + 1; h <= top; h++) if (PortalFrames.blockAt(cs, bx, h, bz) > 0) PortalFrames.setAt(cs, bx, h, bz, 0);
                // no floating ends on uneven ground
                for (int dy = 1; dy <= 4 && b <= DEEP; dy++) {
                    if (foot <= 0 || PortalFrames.blockAt(cs, bx, y - dy, bz) != 0) break;
                    PortalFrames.setAt(cs, bx, y - dy, bz, foot);
                }
            }
        }
        Builds.putFacing(cs, x, y, z, fx, fz, Clockwork.shrineBoard(rows, teal));
        return true;
    }

    /** Takes a board with a roof down: only its own blocks, and grass where its step was. */
    static boolean clearRoof(ChunkStore cs, LobbyBoards.Placed p) {
        if (!PortalFrames.ensureLoaded(cs, p.x - WIDE - 1, p.y - 1, p.z - WIDE - 1, p.x + WIDE + 1, p.y + p.height + Clockwork.SHRINE_BOARD_ROOF + 1, p.z + WIDE + 1)) return false;
        int grass = PortalFrames.blockIdByName(new String[]{"Soil_Grass", "Grass"});
        // from the top down: a crystal or a light string would drop off when the block that holds it goes first
        java.util.List<Clockwork.Cell> cells = Clockwork.shrineBoard(p.height, false);
        cells.sort(java.util.Comparator.comparingInt((Clockwork.Cell c) -> -c.y()).thenComparingInt(c -> -Math.abs(c.z())));
        for (Clockwork.Cell c : cells) {
            int[] d = Builds.facing(c.x(), c.z(), p.fx, p.fz);
            int bx = p.x + d[0], bz = p.z + d[1], there = PortalFrames.blockAt(cs, bx, p.y + c.y(), bz);
            if (there > 0 && ourBlock(there)) PortalFrames.setAt(cs, bx, p.y + c.y(), bz, c.y() == 0 ? grass : 0);
        }
        return true;
    }

    // ------------------------------------------------------------------ a board from a file (BoardPrefabs)

    /** Every block of the design is on this server: one that is not would leave a hole. */
    private static boolean known(java.util.List<BoardPrefabs.Block> design) {
        for (BoardPrefabs.Block b : design) {
            if (PortalFrames.blockIdByName(new String[]{b.name()}) <= 0) {
                LobbyBoards.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] A board design uses a block this server doesn't have: " + b.name());
                return false;
            }
        }
        return true;
    }

    private static boolean buildDesign(ChunkStore cs, LobbyBoards.Placed p, java.util.List<BoardPrefabs.Block> design) {
        int top = p.y + p.height;
        for (BoardPrefabs.Block b : design) top = Math.max(top, p.y + b.y());
        if (!BoardYards.clearFor(cs, p.x, p.y, p.z, p.fx, p.fz, top)) return false;
        for (int a = -WIDE; a <= WIDE; a++) {
            for (int b = -DEEP; b <= DEEP + 1; b++) {
                int[] d = Builds.facing(a, b, p.fx, p.fz);
                for (int h = p.y + 1; h <= top; h++) if (PortalFrames.blockAt(cs, p.x + d[0], h, p.z + d[1]) > 0) PortalFrames.setAt(cs, p.x + d[0], h, p.z + d[1], 0);
            }
        }
        java.util.List<String> laid = new java.util.ArrayList<>();
        // from the ground up, so nothing that hangs or stands on another block falls
        java.util.List<BoardPrefabs.Block> up = new java.util.ArrayList<>(design);
        up.sort(java.util.Comparator.comparingInt(BoardPrefabs.Block::y).thenComparingInt(b -> Math.abs(b.z())));
        for (BoardPrefabs.Block b : up) {
            int[] d = Builds.facing(b.x(), b.z(), p.fx, p.fz);
            PortalFrames.setAtIndex(cs, p.x + d[0], p.y + b.y(), p.z + d[1], PortalFrames.blockIdByName(new String[]{b.name()}), Builds.turn(b.turn(), p.fx, p.fz));
            laid.add((p.x + d[0]) + " " + (p.y + b.y()) + " " + (p.z + d[1]) + " " + b.name());
        }
        p.laid = laid;
        return true;
    }

    /** Takes away only what was laid and still stands: a block somebody changed since stays. */
    private static boolean clearDesign(ChunkStore cs, LobbyBoards.Placed p) {
        if (!PortalFrames.ensureLoaded(cs, p.x - WIDE - 1, p.y - 1, p.z - WIDE - 1, p.x + WIDE + 1, p.y + BoardPrefabs.TALLEST + 1, p.z + WIDE + 1)) return false;
        int grass = PortalFrames.blockIdByName(new String[]{"Soil_Grass", "Grass"});
        for (int i = p.laid.size() - 1; i >= 0; i--) {
            String[] t = p.laid.get(i).split(" ", 4);
            int x = Integer.parseInt(t[0]), y = Integer.parseInt(t[1]), z = Integer.parseInt(t[2]), there = PortalFrames.blockAt(cs, x, y, z);
            if (there > 0 && there == PortalFrames.blockIdByName(new String[]{t[3]})) PortalFrames.setAt(cs, x, y, z, y == p.y ? grass : 0);
        }
        return true;
    }

    /** What stands at a board now, as a design, so a board restyled by hand can be kept. Null if it isn't loaded. */
    static java.util.List<BoardPrefabs.Block> read(ChunkStore cs, LobbyBoards.Placed p) {
        int tall = Math.min(BoardPrefabs.TALLEST, p.height + 8);
        if (!PortalFrames.ensureLoaded(cs, p.x - WIDE - 1, p.y - 1, p.z - WIDE - 1, p.x + WIDE + 1, p.y + tall + 1, p.z + WIDE + 1)) return null;
        java.util.List<BoardPrefabs.Block> out = new java.util.ArrayList<>();
        for (int y = 0; y <= tall; y++) for (int a = -WIDE; a <= WIDE; a++) for (int b = -DEEP; b <= DEEP; b++) {
            int[] d = Builds.facing(a, b, p.fx, p.fz);
            int x = p.x + d[0], z = p.z + d[1], id = PortalFrames.blockAt(cs, x, p.y + y, z);
            if (id <= 0) continue;
            var type = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(id);
            if (type == null || type.getId() == null) continue;
            int t = PortalFrames.rotationAt(cs, x, p.y + y, z);
            out.add(new BoardPrefabs.Block(a, y, b, type.getId(), t - t % 4 + Math.floorMod(t % 4 - Builds.quarters(p.fx, p.fz), 4)));
        }
        return out;
    }

    private static boolean ourBlock(int id) {
        for (Clockwork.Cell c : ONE) if (Builds.id(c.part()) == id) return true;
        return false;
    }

    /** One of every block both colors use. */
    private static final java.util.List<Clockwork.Cell> ONE = one();

    private static java.util.List<Clockwork.Cell> one() {
        java.util.Map<Clockwork.Part, Clockwork.Cell> m = new java.util.EnumMap<>(Clockwork.Part.class);
        for (boolean teal : new boolean[]{true, false}) for (Clockwork.Cell c : Clockwork.shrineBoard(6, teal)) m.put(c.part(), c);
        return java.util.List.copyOf(m.values());
    }

    /** Teal and purple boards alternate, so two next to each other differ. */
    static boolean teal(String board) {
        return switch (LobbyBoards.baseOf(board)) {
            case LobbyBoards.RULES, LobbyBoards.COMMANDS -> true;
            case LobbyBoards.TOP -> board.endsWith(LobbyBoards.FR);
            default -> false;
        };
    }

    // ------------------------------------------------------------------ the flat board of Pull #36

    /** Builds the board (clearing its spot and the row in front first). */
    static boolean build(ChunkStore cs, LobbyBoards.Placed p) {
        p.laid = null;
        if (p.look >= LobbyBoards.LOOK) {
            java.util.List<BoardPrefabs.Block> design = BoardPrefabs.plan(p.height);
            return design != null && known(design) ? buildDesign(cs, p, design) : buildRoof(cs, p.x, p.y, p.z, p.fx, p.fz, p.height, teal(p.board));
        }
        int ax = ax(p.fx, p.fz), az = az(p.fx, p.fz);
        int top = p.y + p.height, highest = p.y + Clockwork.boardTop(p.height);
        if (!PortalFrames.ensureLoaded(cs, p.x - HALF - 1, p.y - 6, p.z - HALF - 1, p.x + HALF + 1, highest + 1, p.z + HALF + 1)) {
            return false;
        }
        int foot = Builds.id(Clockwork.Part.RIVETS);
        for (int k = -HALF; k <= HALF; k++) {
            int bx = p.x + ax * k, bz = p.z + az * k;
            for (int y = p.y + 1; y <= highest; y++) {
                if (PortalFrames.blockAt(cs, bx, y, bz) > 0) PortalFrames.setAt(cs, bx, y, bz, 0);
                if (y <= top && PortalFrames.blockAt(cs, bx + p.fx, y, bz + p.fz) > 0) PortalFrames.setAt(cs, bx + p.fx, y, bz + p.fz, 0);
            }
            // no floating ends on uneven ground
            for (int dy = 0; dy <= 4; dy++) {
                if (foot <= 0 || PortalFrames.blockAt(cs, bx, p.y - dy, bz) != 0) break;
                PortalFrames.setAt(cs, bx, p.y - dy, bz, foot);
            }
        }
        Builds.putTurned(cs, p.x, p.y, p.z, p.fx, p.fz, Clockwork.nightBoard(HALF, p.height, Clockwork.Part.PURPLE_TIP));
        return true;
    }

    /** Clears the board's blocks (its whole 7-wide plane, whatever was built there; of a board with a roof only its own). */
    static boolean clear(ChunkStore cs, LobbyBoards.Placed p) {
        if (p.laid != null) return clearDesign(cs, p);
        if (p.look >= LobbyBoards.LOOK) return clearRoof(cs, p);
        int ax = ax(p.fx, p.fz), az = az(p.fx, p.fz);
        int top = p.y + Clockwork.boardTop(p.height);
        if (!PortalFrames.ensureLoaded(cs, p.x - HALF, p.y, p.z - HALF, p.x + HALF, top, p.z + HALF)) return false;
        for (int k = -HALF; k <= HALF; k++) {
            int bx = p.x + ax * k, bz = p.z + az * k;
            for (int y = p.y + 1; y <= top; y++) {
                if (PortalFrames.blockAt(cs, bx, y, bz) > 0) PortalFrames.setAt(cs, bx, y, bz, 0);
            }
        }
        return true;
    }

    /** Where the first text line goes: {x, y, z}, just in front of the board's face, near its top. */
    static double[] textTop(LobbyBoards.Placed p) {
        double out = p.look >= LobbyBoards.LOOK ? 1.75 : 0.75;
        return new double[]{p.x + 0.5 + p.fx * out, p.y + p.height + 0.6, p.z + 0.5 + p.fz * out};
    }

    /**
     * The landing circle: a big flat gear (Pull #27), centred on the lobby spawn, on the ground the players land on.
     * Small gaps under it are filled; plants and blocks up to 4 above it are cleared.
     */
    static boolean buildLanding(ChunkStore cs, double[] spawn) {
        int cx = (int) Math.floor(spawn[0]), cz = (int) Math.floor(spawn[2]);
        int hint = (int) Math.floor(spawn[1]) - 2;
        int r = (int) Math.ceil(LANDING_RADIUS);
        if (!PortalFrames.ensureLoaded(cs, cx - r, hint - 14, cz - r, cx + r, hint + 12, cz + r)) return false;
        int floor = PortalFrames.groundY(cs, cx, cz, hint + 6, hint - 12);
        if (floor == PortalFrames.UNLOADED) return false;
        if (floor == PortalFrames.NONE) floor = hint;
        int fill = Builds.id(Clockwork.Part.COBBLE);
        for (Clockwork.Cell c : Clockwork.landing(LANDING_RADIUS)) {
            int x = cx + c.x(), z = cz + c.z(), id = Builds.id(c.part());
            if (id > 0) PortalFrames.setAt(cs, x, floor, z, id);
            for (int dy = 1; dy <= 3 && fill > 0; dy++) {
                if (PortalFrames.blockAt(cs, x, floor - dy, z) != 0) break;
                PortalFrames.setAt(cs, x, floor - dy, z, fill);
            }
            for (int y = floor + 1; y <= floor + CLEAR_ABOVE; y++) {
                if (PortalFrames.blockAt(cs, x, y, z) > 0) PortalFrames.setAt(cs, x, y, z, 0);
            }
        }
        return true;
    }
}
