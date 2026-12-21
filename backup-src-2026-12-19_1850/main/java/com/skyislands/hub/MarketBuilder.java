package com.skyislands.hub;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;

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

    static final String[] FLOOR = {"Rock_Stone_Brick_Smooth", "Rock_Stone_Brick"};
    static final String[] BORDER = {"Rock_Stone_Brick", "Rock_Stone_Cobble"};
    static final String[] PATH = {"Rock_Stone_Cobble", "Rock_Stone_Brick"};
    static final String[] FILL = {"Rock_Stone_Cobble", "Rock_Stone_Brick"};
    static final String[] SLAB = {"Rock_Stone_Brick_Half", "Rock_Stone_Brick_Smooth_Half"};
    static final String[] POST = {"Wood_Oak_Trunk", "Wood_Hardwood_Planks"};
    static final String[] PLANKS = {"Wood_Hardwood_Planks", "Wood_Lightwood_Planks"};
    static final String[] COUNTER = {"Wood_Lightwood_Planks", "Wood_Hardwood_Planks"};
    static final String[] LANTERN = {"Deco_Lantern", "Furniture_Human_Ruins_Lantern", "Furniture_Lumberjack_Lantern"};
    static final String[] LANTERN_HANGING = {"Deco_Lantern_Ceiling", "Furniture_Temple_Light_Lantern_Ceiling"};
    static final String[] CRATE = {"Furniture_Village_Crate", "Furniture_Ancient_Crate"};
    static final String[] BARREL = {"Furniture_Tavern_Barrel", "Furniture_Ancient_Barrel"};
    static final String[] WHITE = {"Cloth_Block_Wool_White"};
    static final String[][] COLORS = {
            {"Cloth_Block_Wool_Red", "Cloth_Block_Wool_Orange"},
            {"Cloth_Block_Wool_Blue", "Cloth_Block_Wool_Cyan"},
            {"Cloth_Block_Wool_Green", "Cloth_Block_Wool_Green_Light"},
            {"Cloth_Block_Wool_Yellow", "Cloth_Block_Wool_Orange"},
    };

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
        if (!PortalFrames.ensureLoaded(cs, cx - 16, hint - 14, cz - 16, cx + 16, hint + 10, cz + 16)) return NOT_READY;
        int y0 = plazaY(cs, spawn);
        if (y0 == NOT_READY) return NOT_READY;
        int floor = id(FLOOR), border = id(BORDER), path = id(PATH), fill = id(FILL), slab = id(SLAB);
        int post = id(POST), planks = id(PLANKS), counter = id(COUNTER), lantern = id(LANTERN);
        int hanging = id(LANTERN_HANGING), crate = id(CRATE), barrel = id(BARREL), white = id(WHITE);
        if (floor <= 0 || planks <= 0 || post <= 0) {
            LOG.at(Level.WARNING).log("[SkyIslands] Market: basic blocks missing on this server; skipped.");
            return y0;
        }
        if (border <= 0) border = floor;
        if (path <= 0) path = floor;
        if (fill <= 0) fill = floor;
        if (counter <= 0) counter = planks;
        if (white <= 0) white = planks;

        // Plaza: 17x17 smooth brick with a brick ring, cobble paths out to the stalls.
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                setFloor(cs, cx + dx, y0, cz + dz, ring == 8 ? border : floor, fill);
            }
        }
        for (int[] o : OUTWARD) {
            for (int r = 9; r <= STALL_RADIUS - 2; r++) {
                for (int s = -1; s <= 1; s++) {
                    int x = cx + o[0] * r + (o[1] != 0 ? s : 0);
                    int z = cz + o[1] * r + (o[0] != 0 ? s : 0);
                    setFloor(cs, x, y0, z, path, fill);
                }
            }
        }
        // Centre: lantern post on a slab ring.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (slab > 0) PortalFrames.setAt(cs, cx + dx, y0 + 1, cz + dz, slab);
            }
        }
        for (int y = y0 + 1; y <= y0 + 3; y++) PortalFrames.setAt(cs, cx, y, cz, post);
        if (lantern > 0) PortalFrames.setAt(cs, cx, y0 + 4, cz, lantern);
        // Corner lamp posts.
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                int x = cx + sx * 6, z = cz + sz * 6;
                PortalFrames.setAt(cs, x, y0 + 1, z, post);
                PortalFrames.setAt(cs, x, y0 + 2, z, post);
                if (lantern > 0) PortalFrames.setAt(cs, x, y0 + 3, z, lantern);
            }
        }
        // Stalls.
        for (int k = 0; k < OUTWARD.length; k++) {
            int ox = OUTWARD[k][0], oz = OUTWARD[k][1];
            int color = id(COLORS[k % COLORS.length]);
            if (color <= 0) color = planks;
            // side axis perpendicular to outward
            int sx = -oz, sz = ox;
            int bx = cx + ox * STALL_RADIUS, bz = cz + oz * STALL_RADIUS;
            for (int s = -3; s <= 3; s++) {
                for (int b = -1; b <= 2; b++) {
                    int x = bx + sx * s + ox * b, z = bz + sz * s + oz * b;
                    boolean inside = Math.abs(s) <= 2 && b >= 0;
                    setFloor(cs, x, y0, z, inside ? planks : path, fill);
                    // striped awning roof
                    PortalFrames.setAt(cs, x, y0 + 4, z, (s & 1) == 0 ? color : white);
                }
            }
            for (int s = -2; s <= 2; s += 4) {
                for (int b = 0; b <= 2; b += 2) {
                    int x = bx + sx * s + ox * b, z = bz + sz * s + oz * b;
                    for (int y = y0 + 1; y <= y0 + 3; y++) PortalFrames.setAt(cs, x, y, z, post);
                }
            }
            for (int s = -1; s <= 1; s++) {
                PortalFrames.setAt(cs, bx + sx * s, y0 + 1, bz + sz * s, counter);           // counter (b = 0)
                int wx = bx + sx * s + ox * 2, wz = bz + sz * s + oz * 2;                     // back wall (b = 2)
                PortalFrames.setAt(cs, wx, y0 + 1, wz, planks);
                PortalFrames.setAt(cs, wx, y0 + 2, wz, planks);
            }
            if (crate > 0) PortalFrames.setAt(cs, bx + sx + ox, y0 + 1, bz + sz + oz, crate);
            if (barrel > 0) PortalFrames.setAt(cs, bx - sx + ox, y0 + 1, bz - sz + oz, barrel);
            if (hanging > 0) PortalFrames.setAt(cs, bx + ox, y0 + 3, bz + oz, hanging);
        }
        return y0;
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

    /** Board stands this many blocks south (+Z) of the lobby spawn, facing it. */
    static final int BOARD_OFFSET = 7;

    /** Builds the board near the lobby spawn. Returns {x, floorY, z} or null if not loaded yet. */
    @Nullable
    static int[] buildBoard(ChunkStore cs, double[] spawn) {
        int bx = (int) Math.floor(spawn[0]);
        int bz = (int) Math.floor(spawn[2]) + BOARD_OFFSET;
        int hint = (int) Math.floor(spawn[1]) - 2;
        if (!PortalFrames.ensureLoaded(cs, bx - 4, hint - 14, bz - 2, bx + 4, hint + 12, bz + 1)) return null;
        int f = PortalFrames.NONE;
        for (int dx = -3; dx <= 3; dx++) {
            int g = PortalFrames.groundY(cs, bx + dx, bz, hint + 8, hint - 12);
            if (g == PortalFrames.UNLOADED) return null;
            if (g != PortalFrames.NONE) f = Math.max(f, g);
        }
        if (f == PortalFrames.NONE) f = hint;
        int post = id(POST), planks = id(PLANKS), lantern = id(LANTERN);
        if (post <= 0 || planks <= 0) return new int[]{bx, f, bz};
        // clear the spot and a row in front
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                for (int y = f + 1; y <= f + 6; y++) {
                    if (PortalFrames.blockAt(cs, bx + dx, y, bz + dz) > 0) PortalFrames.setAt(cs, bx + dx, y, bz + dz, 0);
                }
            }
            // no floating ends on uneven ground
            for (int dy = 0; dy <= 4; dy++) {
                if (PortalFrames.blockAt(cs, bx + dx, f - dy, bz) != 0) break;
                PortalFrames.setAt(cs, bx + dx, f - dy, bz, planks);
            }
        }
        for (int side = -3; side <= 3; side += 6) {
            for (int y = f + 1; y <= f + 5; y++) PortalFrames.setAt(cs, bx + side, y, bz, post);
            if (lantern > 0) PortalFrames.setAt(cs, bx + side, f + 6, bz, lantern);
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int y = f + 1; y <= f + 4; y++) PortalFrames.setAt(cs, bx + dx, y, bz, planks);
            PortalFrames.setAt(cs, bx + dx, f + 5, bz, planks);
        }
        return new int[]{bx, f, bz};
    }
}
