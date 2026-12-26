package com.skyislands.lobby;

import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.Builds;
import com.skyislands.util.Clockwork;

/**
 * The block work for batch 12 (world thread only): the lobby boards' shape and the landing circle. A board is
 * 7 blocks wide: a slate post at each end with a crystal on top and a dark back between them (Pull #36), as tall as its text
 * needs. The look itself is in {@link Clockwork} (Pull #27).
 * Methods return false while their chunk sections aren't loaded (they're requested); the caller tries again.
 */
final class BoardShape {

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

    /** Builds the board (clearing its spot and the row in front first). */
    static boolean build(ChunkStore cs, LobbyBoards.Placed p) {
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

    /** Clears the board's blocks (its whole 7-wide plane, whatever was built there). */
    static boolean clear(ChunkStore cs, LobbyBoards.Placed p) {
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
        return new double[]{p.x + 0.5 + p.fx * 0.75, p.y + p.height + 0.6, p.z + 0.5 + p.fz * 0.75};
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
