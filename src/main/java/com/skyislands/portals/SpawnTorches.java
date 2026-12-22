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
        String key = sw.getName().toLowerCase(java.util.Locale.ROOT) + "#" + week + "#" + radius + "#" + spacing;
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

    private static void place(World sw, String key, int radius, int spacing, double sx, double sy, double sz) {
        int torch = torchBlock();
        int post = PortalFrames.blockIdByName(POSTS);
        if (torch <= 0 || post <= 0) {
            FINISHED.add(key);
            LOG.at(Level.INFO).log("[SkyIslands] Spawn torches: no torch or post block on this server; none placed.");
            return;
        }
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
            int g = PortalFrames.groundY(cs, x, z, hint + 60, hint - 60);
            if (g == PortalFrames.UNLOADED) continue;
            if (g == PortalFrames.NONE) {   // water or a hole: no post there
                done.add(i);
                continue;
            }
            int above = PortalFrames.blockAt(cs, x, g + 1, z);
            if (above == post) {   // already there (placed before a restart)
                done.add(i);
                continue;
            }
            if (above != 0) {   // something stands there (a tree, a plant): leave the spot
                done.add(i);
                continue;
            }
            if (PortalFrames.setAt(cs, x, g + 1, z, post) && PortalFrames.setAt(cs, x, g + 2, z, torch)) {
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
