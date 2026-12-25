package com.skyislands.portals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.util.Builds;
import com.skyislands.util.Clockwork;
import com.skyislands.util.Clockwork.Part;

/**
 * Block-level helpers for the portal frames. Everything here runs on the owning world's thread.
 * <p>
 * A frame faces north/south: the opening is the 3x4 slot x-1..x+1, y+1..y+4 at z, where (x, y, z)
 * is the centre of the glowing threshold (floor). Pillars stand at x-2 and x+2, the lintel at y+5,
 * half a gear over it up to y+10 (Pull #27, {@link Clockwork#gate}). The floor is a 5x3 platform at y.
 */
public final class PortalFrames {

    /** The gate's stone until Pull #27: a gate that stands since then is still found by it. */
    static final String[] FRAME_BLOCKS = {"Rock_Basalt_Brick", "Rock_Volcanic_Brick", "Rock_Stone_Brick"};
    static final String[] GLOW_BLOCKS = {"Rock_Crystal_Void_Block", "Rock_Crystal_Purple_Block", "Rock_Crystal_Blue_Block"};
    static final String[] CAP_BLOCKS = {"Rock_Gold_Brick", "Rock_Marble_Brick"};

    /** Load flag for getChunkSectionReferenceAtBlockAsync; 4 is what IslandBuilder uses (load or generate). */
    private static final int LOAD_FLAGS = 4;
    private static final int FLAGS = SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO
            | SetBlockSettings.NO_DROP_ITEMS;
    public static final int UNLOADED = Integer.MIN_VALUE + 1;
    public static final int NONE = Integer.MIN_VALUE;

    private PortalFrames() {
    }

    public static int blockIdByName(String[] candidates) {
        var map = BlockType.getAssetMap();
        if (map == null) return -1;
        for (String n : candidates) {
            int i = map.getIndexOrDefault(n, -1);
            if (i > 0) return i;
        }
        return -1;
    }

    /** True if the needed block ids exist on this server. */
    static boolean blocksAvailable() {
        return Builds.id(Part.COPPER) > 0 && blockIdByName(GLOW_BLOCKS) > 0;
    }

    /**
     * True if every chunk section touching the box is loaded. Missing sections are requested
     * (load or generate) so a later call can succeed.
     */
    public static boolean ensureLoaded(ChunkStore cs, int x0, int y0, int z0, int x1, int y1, int z1) {
        boolean all = true;
        y0 = Math.max(0, y0);
        y1 = Math.min(319, y1);
        for (int sx = x0 >> 5; sx <= x1 >> 5; sx++) {
            for (int sz = z0 >> 5; sz <= z1 >> 5; sz++) {
                for (int sy = y0 >> 5; sy <= y1 >> 5; sy++) {
                    int bx = sx << 5, by = sy << 5, bz = sz << 5;
                    Ref<ChunkStore> r = cs.getChunkSectionReferenceAtBlock(bx, by, bz);
                    if (r == null || !r.isValid()) {
                        all = false;
                        try {
                            cs.getChunkSectionReferenceAtBlockAsync(bx, by, bz, LOAD_FLAGS);
                        } catch (RuntimeException ignored) {
                            // retried on the next attempt
                        }
                    }
                }
            }
        }
        return all;
    }

    /** Block id at a position, or -1 if its section isn't loaded. */
    public static int blockAt(ChunkStore cs, int x, int y, int z) {
        if (y < 0 || y > 319) return 0;
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        BlockSection s = cs.getStore().getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    public static boolean setAt(ChunkStore cs, int x, int y, int z, int id) {
        if (y < 0 || y > 319) return true;
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return false;
        BlockType type = id == 0 ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(id);
        if (type == null) return false;
        return BlockOperations.setBlock(cs, ref, x, y, z, id, type, 0, 0, FLAGS);
    }

    /**
     * Pull #22: like {@link #setAt}, and true when the block was already there. The server answers false for a block that
     * doesn't change, so a gate that partly stood could never be finished (it was "tried again" forever).
     */
    public static boolean put(ChunkStore cs, int x, int y, int z, int id) {
        return setAt(cs, x, y, z, id) || blockAt(cs, x, y, z) == id;
    }

    /**
     * Pull #15 (item 11): sets a block turned to face a direction (yaw quarter turns: 0, 1, 2, 3). The rotation
     * index is looked up through the server's RotationTuple by reflection; if that isn't found the block is
     * placed unturned. Unconfirmed: which index faces which way is a best guess.
     */
    public static boolean setAtRotated(ChunkStore cs, int x, int y, int z, int id, int yawQuarter) {
        if (y < 0 || y > 319) return true;
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return false;
        BlockType type = id == 0 ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(id);
        if (type == null) return false;
        return BlockOperations.setBlock(cs, ref, x, y, z, id, type, rotationIndex(yawQuarter), 0, FLAGS);
    }

    private static volatile java.lang.reflect.Method rotationGetter;
    private static volatile boolean rotationGetterMissing;

    /**
     * Pull #21: how the block at a position is turned (the server's own rotation index), or 0 when that can't be read.
     * Looked up by name, because the method's name isn't confirmed against the server: a wrong guess then costs the
     * turning, not the mod.
     */
    public static int rotationAt(ChunkStore cs, int x, int y, int z) {
        if (y < 0 || y > 319 || rotationGetterMissing) return 0;
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return 0;
        BlockSection s = cs.getStore().getComponent(ref, BlockSection.getComponentType());
        if (s == null) return 0;
        try {
            java.lang.reflect.Method m = rotationGetter;
            if (m == null) {
                for (String n : new String[]{"getRotationIndex", "getRotation"}) {
                    try {
                        java.lang.reflect.Method found = BlockSection.class.getMethod(n, int.class, int.class, int.class);
                        if (found.getReturnType() == int.class || found.getReturnType() == byte.class || found.getReturnType() == short.class) {
                            m = found;
                            break;
                        }
                    } catch (NoSuchMethodException ignored) {
                        // try the next name
                    }
                }
                if (m == null) throw new NoSuchMethodException("BlockSection.getRotationIndex(int, int, int)");
                rotationGetter = m;
            }
            return ((Number) m.invoke(s, x, y, z)).intValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            rotationGetterMissing = true;
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING)
                    .log("[SkyIslands] Can't read which way blocks are turned (" + e + "); rollbacks put blocks back facing their default way.");
            return 0;
        }
    }

    /** Pull #21: sets a block turned exactly as {@link #rotationAt} read it before. */
    public static boolean setAtIndex(ChunkStore cs, int x, int y, int z, int id, int rotation) {
        if (y < 0 || y > 319) return true;
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return false;
        BlockType type = id == 0 ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(id);
        if (type == null) return false;
        return BlockOperations.setBlock(cs, ref, x, y, z, id, type, id == 0 ? 0 : rotation, 0, FLAGS);
    }

    private static volatile boolean rotationWarned;

    /** RotationTuple.of(yaw, None, None).index() for a yaw of 0/90/180/270 degrees, or 0. */
    static int rotationIndex(int yawQuarter) {
        int q = Math.floorMod(yawQuarter, 4);
        if (q == 0) return 0;
        String base = "com.hypixel.hytale.server.core.asset.type.blocktype.config.";
        try {
            Class<?> rot = Class.forName(base + "Rotation");
            Object[] vals = rot.getEnumConstants();
            Class<?> tuple = Class.forName(base + "RotationTuple");
            java.lang.reflect.Method of = tuple.getMethod("of", rot, rot, rot);
            Object t = of.invoke(null, vals[q], vals[0], vals[0]);
            Object idx = tuple.getMethod("index").invoke(t);
            return ((Number) idx).intValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!rotationWarned) {
                rotationWarned = true;
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO)
                        .log("[SkyIslands] Block rotation lookup not found (" + e + "); turned blocks are placed facing their default way.");
            }
            return 0;
        }
    }

    /**
     * Y of the highest real ground block in the column between fromY and toY (plants, leaves, logs
     * and non-cube blocks are skipped). UNLOADED if a section isn't loaded, NONE if nothing found.
     */
    public static int groundY(ChunkStore cs, int x, int z, int fromY, int toY) {
        var map = BlockType.getAssetMap();
        for (int y = Math.min(319, fromY); y >= Math.max(0, toY); y--) {
            int id = blockAt(cs, x, y, z);
            if (id == -1) return UNLOADED;
            if (id == 0) continue;
            BlockType t = map.getAsset(id);
            if (t == null || t.getId() == null) continue;
            String n = t.getId();
            if (n.startsWith("Plant_") || n.contains("Leaves") || n.startsWith("Wood_") || !t.isCubeDrawType()) continue;
            return y;
        }
        return NONE;
    }

    /**
     * Finds the floor level for a frame centred on (x, z): the highest ground under the 5x3 footprint,
     * searched from fromY down to toY. UNLOADED / NONE as for groundY.
     */
    public static int floorFor(ChunkStore cs, int x, int z, int fromY, int toY) {
        if (!ensureLoaded(cs, x - 2, toY, z - 1, x + 2, fromY + 8, z + 1)) return UNLOADED;
        int best = NONE;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int g = groundY(cs, x + dx, z + dz, fromY, toY);
                if (g == UNLOADED) return UNLOADED;
                if (g != NONE) best = Math.max(best, g);
            }
        }
        return best;
    }

    /** The block id at a place of a column: {@code dx} from the gate's centre, at height {@code y}. */
    interface Blocks {
        int at(int dx, int y);
    }

    /**
     * Pull #22: the floor of a gate that already stands here (the lowest one, if several were stacked), or NONE. A gate's
     * own top counts as ground for {@link #floorFor}, so building it again used to put a second gate on top of the first.
     */
    static int standingFloor(Blocks b, int frame, int glow, int fromY, int toY) {
        for (int y = Math.max(0, toY); y <= Math.min(313, fromY); y++) {
            boolean gate = true;
            for (int side = -2; side <= 2 && gate; side += 4) {
                gate = b.at(side, y + 1) == frame && b.at(side, y + 2) == glow && b.at(side, y + 3) == glow && b.at(side, y + 4) == frame;
            }
            if (gate) return y;
        }
        return NONE;
    }

    /** {@link #standingFloor} in a loaded world. */
    static int standingFloor(ChunkStore cs, int x, int z, int fromY, int toY) {
        int glow = blockIdByName(GLOW_BLOCKS), best = NONE;
        for (int frame : new int[]{blockIdByName(FRAME_BLOCKS), Builds.id(Part.COPPER)}) {
            int y = frame <= 0 || glow <= 0 ? NONE : standingFloor((dx, h) -> blockAt(cs, x + dx, h, z), frame, glow, fromY, toY);
            if (y != NONE && (best == NONE || y < best)) best = y;
        }
        return best;
    }

    /**
     * Pull #27: true if a block of the half gear and the pipes may go here: air, plants, trees, plain ground, or a block of
     * an earlier gate. Something a person built beside the gate stays.
     */
    private static boolean mayReplace(int id) {
        if (id == 0 || Builds.metal(id) || Builds.natural(id)) return true;
        BlockType t = BlockType.getAssetMap().getAsset(id);
        String n = t == null || t.getId() == null ? "" : t.getId();
        return n.startsWith("Plant_") || n.contains("Leaves") || n.startsWith("Wood_") && (n.contains("Trunk") || n.contains("Branch") || n.contains("Roots"));
    }

    /** Pull #14 (item 9): why the last build() returned false, for the log and /islandadmin portals status. */
    static volatile String problem = "";

    /** Builds (or repairs) a frame with its floor at y. False if a section wasn't loaded; call again. */
    static boolean build(ChunkStore cs, int x, int y, int z) {
        if (!blocksAvailable()) {
            problem = "a block type is missing on this server (frame or glow block)";
            return false;
        }
        int half = Clockwork.GATE_HALF;
        if (!ensureLoaded(cs, x - half, y - 3, z - 1, x + half, Math.min(319, y + OLD_STACK), z + 1)) {
            problem = "the spot " + x + ", " + y + ", " + z + " isn't loaded yet (asked for it)";
            return false;
        }
        problem = "a block couldn't be placed at " + x + ", " + y + ", " + z;
        // A short skirt under the floor, so it never floats on uneven ground.
        int skirt = Builds.id(Part.RIVETS);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) == 3 && dz != 0) continue;
                for (int dy = 1; dy <= 3; dy++) {
                    int cur = blockAt(cs, x + dx, y - dy, z + dz);
                    if (cur == -1) return false;
                    if (cur != 0 || skirt <= 0) break;
                    if (!put(cs, x + dx, y - dy, z + dz, skirt)) return false;
                }
            }
        }
        // Clear the slot and the approach on both sides.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 1; dy <= 4; dy++) {
                    int cur = blockAt(cs, x + dx, y + dy, z + dz);
                    if (cur == -1) return false;
                    if (cur != 0 && !put(cs, x + dx, y + dy, z + dz, 0)) return false;
                }
            }
        }
        java.util.Set<Long> plan = new java.util.HashSet<>();
        for (Clockwork.Cell c : Clockwork.gate()) {
            int id = Builds.id(c.part());
            if (id <= 0) continue;
            boolean always = Math.abs(c.x()) <= 2 && c.y() <= 5;   // the gate itself; around it a person's blocks stay
            int cur = blockAt(cs, x + c.x(), y + c.y(), z + c.z());
            if (!always && !mayReplace(cur) && !ofOldGate(cur)) continue;
            if (!put(cs, x + c.x(), y + c.y(), z + c.z(), id)) return false;
            plan.add(spot(c.x(), c.y(), c.z()));
        }
        // What is left of basalt gates: their gold caps, and gates that were stacked on this one before Pull #22.
        for (int dy = 1, empty = 0; dy <= OLD_STACK && empty < 4; dy++) {
            boolean found = false;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (plan.contains(spot(dx, dy, dz)) || !ofOldGate(blockAt(cs, x + dx, y + dy, z + dz))) continue;
                    if (!put(cs, x + dx, y + dy, z + dz, 0)) return false;
                    found = true;
                }
            }
            empty = found || dy <= Clockwork.GATE_TOP ? 0 : empty + 1;
        }
        return true;
    }

    /** Pull #27: how far above a gate's floor old stacked gates are looked for. */
    private static final int OLD_STACK = 40;

    private static long spot(int dx, int dy, int dz) {
        return (dx + 50) * 10000L + dy * 100L + dz + 50;
    }

    /** A block that only the basalt gates from before Pull #27 were made of. */
    private static boolean ofOldGate(int id) {
        return id > 0 && (id == blockIdByName(FRAME_BLOCKS) || id == blockIdByName(GLOW_BLOCKS) || id == blockIdByName(CAP_BLOCKS));
    }

    /** Removes a frame above its floor and turns the glowing threshold into plain stone. False if not loaded. */
    static boolean clear(ChunkStore cs, int x, int y, int z) {
        int frame = Builds.id(Part.COPPER), half = Clockwork.GATE_HALF;
        if (!ensureLoaded(cs, x - half, y, z - 1, x + half, y + Clockwork.GATE_TOP, z + 1)) return false;
        for (Clockwork.Cell c : Clockwork.gate()) {   // the half gear, the pipes and the lamps, if this gate had them
            int id = Builds.id(c.part());
            if (c.y() < 1 || id <= 0 || blockAt(cs, x + c.x(), y + c.y(), z + c.z()) != id) continue;
            if (!put(cs, x + c.x(), y + c.y(), z + c.z(), 0)) return false;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 1; dy <= 6; dy++) {
                int cur = blockAt(cs, x + dx, y + dy, z);
                if (cur == -1) return false;
                if (cur != 0 && !put(cs, x + dx, y + dy, z, 0)) return false;
            }
            if (frame > 0 && Math.abs(dx) <= 1 && !put(cs, x + dx, y, z, frame)) return false;
        }
        return true;
    }

    /** True if a feet position is inside the frame's opening. */
    static boolean inside(int x, int y, int z, double px, double py, double pz) {
        return px >= x - 1 && px < x + 2
                && pz >= z - 0.25 && pz < z + 1.25
                && py >= y + 0.5 && py < y + 4.5;
    }
}
