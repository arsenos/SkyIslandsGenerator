package com.skyislands.build;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.portals.PortalFrames;
import com.skyislands.worldgen.ShaperCache;
import com.skyislands.worldgen.SkyIslandsWorldGen;

import javax.annotation.Nonnull;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * One-time fill of the cloud bed into chunks generated before it existed. Only chunks that already
 * exist are touched (never generates new ones: those get the clouds from the world generator), and
 * only empty air at the cloud layer is filled. Covers every island's footprint plus a margin.
 */
public final class CloudFill {
    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final int NO_GENERATE = 2;
    private static final int IN_FLIGHT = 6;

    private CloudFill() {
    }

    public static String start(@Nonnull IslandService service, @Nonnull World world, int margin) {
        int cloud = PortalFrames.blockIdByName(SkyIslandsWorldGen.CLOUD_BLOCKS);
        if (cloud <= 0) return "The cloud block is missing on this server.";
        Set<Long> chunks = new LinkedHashSet<>();
        for (IslandPlot p : service.registry().allPlots()) {
            if (!p.built() && !p.isStarter()) continue;
            int x0, z0, x1, z1;
            try {
                var sh = ShaperCache.get(p);
                x0 = sh.minX(); z0 = sh.minZ(); x1 = sh.maxX(); z1 = sh.maxZ();
            } catch (RuntimeException e) {
                continue;
            }
            for (int cx = (x0 - margin) >> 5; cx <= (x1 + margin) >> 5; cx++) {
                for (int cz = (z0 - margin) >> 5; cz <= (z1 + margin) >> 5; cz++) {
                    chunks.add(((long) cx << 32) ^ (cz & 0xffffffffL));
                }
            }
        }
        Deque<Long> queue = new ArrayDeque<>(chunks);
        AtomicInteger filled = new AtomicInteger(), skipped = new AtomicInteger(), blocks = new AtomicInteger();
        int total = queue.size();
        LOG.at(Level.INFO).log("[SkyIslands] Cloud fill in " + world.getName() + ": " + total + " chunk(s) to check");
        for (int i = 0; i < IN_FLIGHT; i++) next(world, cloud, queue, total, filled, skipped, blocks);
        return "Cloud fill started in " + world.getName() + ": " + total + " chunk(s) to check (see the log).";
    }

    private static void next(World w, int cloud, Deque<Long> queue, int total,
                             AtomicInteger filled, AtomicInteger skipped, AtomicInteger blocks) {
        Long key;
        synchronized (queue) {
            key = queue.poll();
        }
        if (key == null) {
            if (filled.get() + skipped.get() >= total) {
                LOG.at(Level.INFO).log("[SkyIslands] Cloud fill in " + w.getName() + " done: " + filled.get()
                        + " old chunk(s) got clouds (" + blocks.get() + " blocks), " + skipped.get() + " not generated yet");
            }
            return;
        }
        int cx = (int) (key >> 32), cz = (int) (long) key;
        int bx = cx << 5, bz = cz << 5;
        CompletableFuture<Ref<ChunkStore>> f;
        try {
            f = w.getChunkStore().getChunkSectionReferenceAtBlockAsync(bx, 0, bz, NO_GENERATE);
        } catch (RuntimeException e) {
            skipped.incrementAndGet();
            next(w, cloud, queue, total, filled, skipped, blocks);
            return;
        }
        f.whenComplete((ref, err) -> {
            try {
                w.execute(() -> {
                    int n = 0;
                    boolean ok = false;
                    int wool = PortalFrames.blockIdByName(SkyIslandsWorldGen.OLD_CLOUD_BLOCKS);
                    try {
                        if (ref != null && ref.isValid()) {
                            ChunkStore cs = w.getChunkStore();
                            BlockSection bs = cs.getStore().getComponent(ref, BlockSection.getComponentType());
                            ChunkSection sec = cs.getStore().getComponent(ref, ChunkSection.getComponentType());
                            if (bs != null && sec != null) {
                                ok = true;
                                for (int lx = 0; lx < 32; lx++) {
                                    for (int lz = 0; lz < 32; lz++) {
                                        int x = bx + lx, z = bz + lz;
                                        // strip the old visible wool cloud bed, keep one invisible Barrier layer
                                        for (int y = SkyIslandsWorldGen.CLOUD_BASE_Y; y <= SkyIslandsWorldGen.CLOUD_MAX_TOP_Y; y++) {
                                            if (wool > 0 && bs.get(x, y, z) == wool
                                                    && BlockOperations.setBlockPreLoad(sec, bs, x, y, z, 0, 0, 0)) n++;
                                        }
                                        int y = SkyIslandsWorldGen.CLOUD_BASE_Y;
                                        if (bs.get(x, y, z) == 0 && BlockOperations.setBlockPreLoad(sec, bs, x, y, z, cloud, 0, 0)) n++;
                                    }
                                }
                                sec.markNeedsSaving();
                            }
                        }
                    } catch (RuntimeException e) {
                        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Cloud fill failed at chunk " + cx + ", " + cz);
                    }
                    if (ok) {
                        filled.incrementAndGet();
                        blocks.addAndGet(n);
                    } else {
                        skipped.incrementAndGet();
                    }
                    int done = filled.get() + skipped.get();
                    if (done % 500 == 0) {
                        LOG.at(Level.INFO).log("[SkyIslands] Cloud fill " + w.getName() + ": " + done + " / " + total);
                    }
                    next(w, cloud, queue, total, filled, skipped, blocks);
                });
            } catch (RuntimeException e) {
                skipped.incrementAndGet();
            }
        });
    }
}
