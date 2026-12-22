package com.skyislands.portals;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #14 (item 19): torches on posts around the edge of the survival world's protected spawn circle (Sam: "add
 * torches around the perimeter"), so players see where the protection ends. Placed bit by bit as the ground there
 * loads, again after each restart (a spot that already has its post is left alone) and in every new weekly world.
 */
final class SpawnTorches {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String[] TORCHES = {"Furniture_Crude_Torch", "Furniture_Torch", "Furniture_Village_Torch",
            "Deco_Torch", "Torch"};
    private static final String[] POSTS = {"Wood_Oak_Trunk", "Wood_Hardwood_Planks", "Rock_Stone_Brick"};
    /** Pull #15 (item 22): a stone brick base under the wooden post (base, post, torch: 3 high). */
    private static final String[] BASES = {"Rock_Stone_Brick", "Rock_Basalt_Brick", "Rock_Stone"};

    /** "world#week" -> ring points already done (or found done) since this start. */
    private static final Map<String, Set<Integer>> DONE = new ConcurrentHashMap<>();
    private static final Set<String> FINISHED = ConcurrentHashMap.newKeySet();
    private static final Set<String> BUSY = ConcurrentHashMap.newKeySet();
    private static volatile int torchId = -2;

    private SpawnTorches() {
    }

    /** Called from the portal upkeep (every couple of seconds) once the survival world's spawn is known. */
    static void upkeep(World sw, long week, double sx, double sy, double sz) {
        int radius = com.skyislands.social.SocialConfig.get().survivalSpawnRadius;
        int spacing = com.skyislands.social.SocialConfig.get().survivalSpawnTorchSpacing;
        if (radius <= 0 || spacing <= 0) return;
        String key = sw.getName().toLowerCase(java.util.Locale.ROOT) + "#" + week + "#" + radius + "#" + spacing + "#v15";
        if (FINISHED.contains(key) || !BUSY.add(key)) return;
        try {
            sw.execute(() -> {
                try {
                    place(sw, key, radius, spacing, sx, sy, sz);
                } catch (RuntimeException e) {
                    LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Spawn torches step failed");
                } finally {
                    BUSY.remove(key);
                }
            });
        } catch (RuntimeException e) {
            BUSY.remove(key);
        }
    }

    /**
     * Pull #15 (item 22): Sam saw a few posts missing, likely sunk into the terrain. The old ground search skipped
     * every block that isn't drawn as a full cube, so on some hills it went past the real surface and found a cave
     * or the inside of the hill. Now the surface is the first block from the top that isn't air, a plant, leaves or
     * a tree trunk, whatever its shape; plants on the spot are cleared. Posts are now a stone brick base, a wooden
     * post and the torch on top. Posts from Pull #14 (post and torch) are rebuilt in the new style.
     */
    private static void place(World sw, String key, int radius, int spacing, double sx, double sy, double sz) {
        int torch = torchBlock();
        int post = PortalFrames.blockIdByName(POSTS);
        int base = PortalFrames.blockIdByName(BASES);
        if (torch <= 0 || post <= 0) {
            FINISHED.add(key);
            LOG.at(Level.INFO).log("[SkyIslands] Spawn torches: no torch or post block on this server; none placed.");
            return;
        }
        if (base <= 0) base = post;
        ChunkStore cs = sw.getChunkStore();
        int count = Math.max(8, (int) Math.round(2 * Math.PI * radius / spacing));
        Set<Integer> done = DONE.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet());
        int hint = (int) Math.floor(sy);
        int placedNow = 0, tries = 0;
        for (int i = 0; i < count && tries < 6; i++) {   // a few spots per step, so a step stays short
            if (done.contains(i)) continue;
            tries++;
            double a = 2 * Math.PI * i / count;
            int x = (int) Math.floor(sx + Math.cos(a) * radius);
            int z = (int) Math.floor(sz + Math.sin(a) * radius);
            if (!PortalFrames.ensureLoaded(cs, x, hint - 60, z, x, hint + 60, z)) continue;   // asked; next time
            int g = surface(cs, x, z, hint + 60, hint - 60);
            if (g == PortalFrames.UNLOADED) continue;
            if (g == PortalFrames.NONE) {   // a hole all the way down: no post there
                done.add(i);
                continue;
            }
            int top = PortalFrames.blockAt(cs, x, g, z);
            if (top == torch) {
                // a post is already here: Pull #15 style (base, post, torch) is left alone; a Pull #14 one
                // (post, torch) gets its base: post becomes base, torch becomes post, torch goes on top
                int below = PortalFrames.blockAt(cs, x, g - 1, z);
                int below2 = PortalFrames.blockAt(cs, x, g - 2, z);
                if (below == post && below2 != base && PortalFrames.blockAt(cs, x, g + 1, z) == 0) {
                    PortalFrames.setAt(cs, x, g - 1, z, base);
                    PortalFrames.setAt(cs, x, g, z, post);
                    PortalFrames.setAt(cs, x, g + 1, z, torch);
                }
                done.add(i);
                continue;
            }
            if (top == -1) continue;
            if (isWater(cs, x, g, z)) {   // the surface is water: no post there
                done.add(i);
                continue;
            }
            boolean clear = true;
            for (int dy = 1; dy <= 3; dy++) {
                int b = PortalFrames.blockAt(cs, x, g + dy, z);
                if (b == -1) {
                    clear = false;
                    break;
                }
                if (b != 0 && !isPlant(b)) clear = false;
            }
            if (!clear) {   // something solid stands there (a rock overhang, a building): leave the spot
                done.add(i);
                continue;
            }
            if (PortalFrames.setAt(cs, x, g + 1, z, base) && PortalFrames.setAt(cs, x, g + 2, z, post)
                    && PortalFrames.setAt(cs, x, g + 3, z, torch)) {
                done.add(i);
                placedNow++;
            }
        }
        if (done.size() >= count) {
            FINISHED.add(key);
            LOG.at(Level.INFO).log("[SkyIslands] Torches stand around the survival spawn in " + sw.getName()
                    + " (" + radius + " blocks out, every " + spacing + " blocks).");
        } else if (placedNow > 0) {
            LOG.at(Level.FINE).log("[SkyIslands] Spawn torches: " + done.size() + "/" + count + " in " + sw.getName());
        }
    }

    /** Top of the ground: the first block from fromY down that isn't air, a plant, leaves or a tree trunk. */
    private static int surface(ChunkStore cs, int x, int z, int fromY, int toY) {
        var map = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap();
        for (int y = Math.min(319, fromY); y >= Math.max(0, toY); y--) {
            int id = PortalFrames.blockAt(cs, x, y, z);
            if (id == -1) return PortalFrames.UNLOADED;
            if (id == 0) {
                if (isWater(cs, x, y, z)) return y;   // a lake or sea surface
                continue;
            }
            var t = map.getAsset(id);
            String n = t == null || t.getId() == null ? "" : t.getId();
            if (n.startsWith("Plant_") || n.contains("Leaves") || n.contains("Trunk") || n.contains("Branch")) continue;
            return y;
        }
        return PortalFrames.NONE;
    }

    private static boolean isPlant(int id) {
        var t = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(id);
        return t != null && t.getId() != null && t.getId().startsWith("Plant_");
    }

    private static boolean isWater(ChunkStore cs, int x, int y, int z) {
        try {
            var ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
            if (ref == null || !ref.isValid()) return false;
            var f = cs.getStore().getComponent(ref, com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
            return f != null && f.getFluidId(x, y, z) != 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int torchBlock() {
        int id = torchId;
        if (id != -2) return id;
        id = PortalFrames.blockIdByName(TORCHES);
        if (id <= 0) {
            String found = com.skyislands.market.StallSetup.findBlockNamed("Torch");
            if (found != null) {
                id = PortalFrames.blockIdByName(new String[]{found});
                LOG.at(Level.INFO).log("[SkyIslands] Spawn torches use block " + found + ".");
            }
        }
        if (id <= 0) id = PortalFrames.blockIdByName(PortalFrames.GLOW_BLOCKS);   // a glowing crystal on the post
        torchId = id;
        return id;
    }
}
