package com.skyislands.vote;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.Builds;
import com.skyislands.util.Clockwork;
import com.skyislands.worldgen.ShaperCache;

import javax.annotation.Nonnull;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * The weekly vote winner's trophy: a small marble plinth with a gold-trimmed harvest trophy on top,
 * placed a few blocks from the island's spawn point. Earlier winners keep theirs.
 */
public final class Trophy {
    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final int MAX_TRIES = 24;

    private Trophy() {
    }

    /** Places the trophy in every loaded sky world that has this island built. */
    public static void place(@Nonnull IslandPlot plot) {
        for (World w : Universe.get().getWorlds().values()) {
            if (IslandService.isSkyWorld(w)) attempt(w, plot, 0);
        }
    }

    private static void attempt(World w, IslandPlot plot, int tries) {
        try {
            w.execute(() -> loadThenBuild(w, plot, tries));
        } catch (RuntimeException e) {
            // world shutting down
        }
    }

    /** Loads the sections around the trophy spot first (they unload quickly with nobody near), then builds. */
    private static void loadThenBuild(World w, IslandPlot plot, int tries) {
        java.util.List<CompletableFuture<?>> loads = new java.util.ArrayList<>();
        try {
            double[] sp = ShaperCache.get(plot).spawnPoint();
            int x = (int) Math.floor(sp[0]) + 4, z = (int) Math.floor(sp[2]) + 4, hint = (int) Math.floor(sp[1]);
            ChunkStore cs = w.getChunkStore();
            for (int y = Math.max(0, hint - 32); y <= Math.min(319, hint + 32); y += 16) {
                for (int dx = -2; dx <= 2; dx += 4) {
                    for (int dz = -2; dz <= 2; dz += 4) {
                        loads.add(cs.getChunkSectionReferenceAtBlockAsync(x + dx, y, z + dz));
                    }
                }
            }
        } catch (RuntimeException e) {
            // fall through: build attempt reports
        }
        CompletableFuture.allOf(loads.toArray(new CompletableFuture[0])).whenComplete((v, err) -> buildNow(w, plot, tries));
    }

    private static void buildNow(World w, IslandPlot plot, int tries) {
        try {
            w.execute(() -> {
                int r = tryBuild(w, plot);
                if (r == 1) {
                    LOG.at(Level.INFO).log("[SkyIslands] Vote trophy placed on " + plot.id() + " in " + w.getName());
                } else if (r < 0 || tries >= MAX_TRIES) {
                    LOG.at(Level.INFO).log("[SkyIslands] Vote trophy for " + plot.id() + " not placed in " + w.getName()
                            + (r < 0 ? " (no ground or trophy blocks)" : " (area never loaded)"));
                } else if (r == 0) {
                    CompletableFuture.runAsync(() -> attempt(w, plot, tries + 1),
                            CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS));
                }
            });
        } catch (RuntimeException e) {
            // world shutting down
        }
    }

    /** 1 placed, 0 not loaded yet (retry), -1 nothing to place on / blocks missing. */
    private static int tryBuild(World w, IslandPlot plot) {
        int prize = Builds.id(Clockwork.Part.PRIZE);
        if (Builds.id(Clockwork.Part.GOLD) <= 0 || prize <= 0) return -1;
        double[] sp;
        try {
            sp = ShaperCache.get(plot).spawnPoint();
        } catch (RuntimeException e) {
            return -1;
        }
        int x = (int) Math.floor(sp[0]) + 4;
        int z = (int) Math.floor(sp[2]) + 4;
        int hint = (int) Math.floor(sp[1]);
        ChunkStore cs = w.getChunkStore();
        int floor = PortalFrames.floorFor(cs, x, z, hint + 20, hint - 30);
        if (floor == PortalFrames.UNLOADED) return 0;
        if (floor == PortalFrames.NONE) return -1;
        // Pull #27: an island that wins again gets its trophy in the same place, not a second one on top of the first
        for (int y = floor; y <= floor + 4; y++) {
            if (PortalFrames.blockAt(cs, x, y, z) == prize) {
                floor = y - 4;
                break;
            }
        }
        if (!PortalFrames.ensureLoaded(cs, x - 1, floor, z - 1, x + 1, floor + 4, z + 1)) return 0;
        // a small gear, a crystal and the prize on top
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = floor + 2; y <= floor + 4; y++) {
                    if ((dx != 0 || dz != 0) && PortalFrames.blockAt(cs, x + dx, y, z + dz) > 0) PortalFrames.setAt(cs, x + dx, y, z + dz, 0);
                }
            }
        }
        Builds.put(cs, x, floor, z, Clockwork.trophy());
        // setBlock reports false when nothing changed, so check the result instead
        return PortalFrames.blockAt(cs, x, floor + 4, z) == prize ? 1 : 0;
    }
}
