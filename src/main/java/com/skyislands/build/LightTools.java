package com.skyislands.build;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkLightData;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Heightmap rebuild and light invalidation for chunks we change while the world is live, the same
 * steps as the engine's /chunk fixheight. Plus a probe that prints sky light around a column.
 * All methods must run on the world thread.
 */
public final class LightTools {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private LightTools() {
    }

    /** Rebuilds the heightmap of one loaded chunk column and queues its light. True if it was loaded. */
    public static boolean relightChunk(@Nonnull World world, int cx, int cz) {
        ChunkStore cs = world.getChunkStore();
        var store = cs.getStore();
        long idx = ChunkUtil.indexChunk(cx, cz);
        Ref<ChunkStore> ref = cs.getChunkReference(idx);
        if (ref == null || !ref.isValid()) return false;
        HeightmapColumn hm = store.getComponent(ref, HeightmapColumn.getComponentType());
        WorldChunk wc = store.getComponent(ref, WorldChunk.getComponentType());
        if (hm == null || wc == null) return false;
        hm.rebuild(cs);
        wc.markNeedsSaving();
        int lo = cs.lowestLoadedSectionBelow(cx, cz, Integer.MAX_VALUE);
        int hi = cs.highestLoadedSectionAbove(cx, cz, Integer.MIN_VALUE) + 1;
        if (lo < hi) world.getChunkLighting().invalidateLightInChunkSections(cs, cx, cz, lo - 1, hi + 1);
        return true;
    }

    /** Relights every loaded chunk in a block rectangle, then resends them once lighting is done. */
    public static int relightArea(@Nonnull World world, int x0, int z0, int x1, int z1) {
        List<long[]> done = new ArrayList<>();
        for (int cx = Math.floorDiv(x0, 32); cx <= Math.floorDiv(x1, 32); cx++) {
            for (int cz = Math.floorDiv(z0, 32); cz <= Math.floorDiv(z1, 32); cz++) {
                try {
                    if (relightChunk(world, cx, cz)) done.add(new long[]{cx, cz});
                } catch (RuntimeException | AssertionError e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Relight failed for chunk " + cx + ", " + cz);
                }
            }
        }
        if (!done.isEmpty()) resendWhenLit(world, done, 0);
        return done.size();
    }

    private static void resendWhenLit(World world, List<long[]> chunks, int tries) {
        CompletableFuture.delayedExecutor(1, java.util.concurrent.TimeUnit.SECONDS).execute(() -> world.execute(() -> {
            ChunkStore cs = world.getChunkStore();
            var lm = world.getChunkLighting();
            boolean busy = false;
            for (long[] c : chunks) {
                int cx = (int) c[0], cz = (int) c[1];
                if (lm.isAnyQueued(cs, cx, cz, -1, 11)) {
                    busy = true;
                    break;
                }
            }
            if (busy && tries < 60) {
                resendWhenLit(world, chunks, tries + 1);
                return;
            }
            for (long[] c : chunks) {
                try {
                    world.getNotificationHandler().updateChunk(ChunkUtil.indexChunk((int) c[0], (int) c[1]));
                } catch (RuntimeException ignored) {
                    // chunk unloaded meanwhile
                }
            }
        }));
    }

    /** Lines describing the heightmap and light around one column. */
    public static void probe(@Nonnull World world, int x, int z, @Nonnull Consumer<String> out) {
        probe(world, x, z, out, true);
    }

    private static void probe(World world, int x, int z, Consumer<String> out, boolean mayLoad) {
        ChunkStore cs = world.getChunkStore();
        var store = cs.getStore();
        int cx = Math.floorDiv(x, 32), cz = Math.floorDiv(z, 32);
        if (mayLoad) {
            List<CompletableFuture<?>> loads = new ArrayList<>();
            for (int y = 16; y < 320; y += 32) {
                Ref<ChunkStore> s = cs.getChunkSectionReferenceAtBlock(x, y, z);
                if (s == null || !s.isValid()) loads.add(cs.getChunkSectionReferenceAtBlockAsync(x, y, z));
            }
            if (!loads.isEmpty()) {
                out.accept("Loading " + loads.size() + " section(s) first...");
                CompletableFuture.allOf(loads.toArray(new CompletableFuture[0])).whenComplete((v, e) ->
                        CompletableFuture.delayedExecutor(3, java.util.concurrent.TimeUnit.SECONDS)
                                .execute(() -> world.execute(() -> probe(world, x, z, out, false))));
                return;
            }
        }
        Ref<ChunkStore> ref = cs.getChunkReference(ChunkUtil.indexChunk(cx, cz));
        if (ref == null || !ref.isValid()) {
            out.accept("Chunk " + cx + ", " + cz + " is not loaded.");
            return;
        }
        HeightmapColumn hm = store.getComponent(ref, HeightmapColumn.getComponentType());
        int h = hm == null ? Integer.MIN_VALUE : hm.getHeight(x & 31, z & 31);
        int lo = cs.lowestLoadedSectionBelow(cx, cz, Integer.MAX_VALUE);
        int hi = cs.highestLoadedSectionAbove(cx, cz, Integer.MIN_VALUE);
        out.accept(world.getName() + " " + x + ", " + z + ": heightmap top " + h + ", loaded sections " + lo + ".." + hi
                + ", light queue " + world.getChunkLighting().getQueueSize());
        int top = -1;
        for (int y = 319; y >= 0 && top < 0; y--) {
            Ref<ChunkStore> s = cs.getChunkSectionReferenceAtBlock(x, y, z);
            if (s == null || !s.isValid()) continue;
            BlockSection b = store.getComponent(s, BlockSection.getComponentType());
            if (b != null && b.get(x & 31, y & 31, z & 31) != 0) top = y;
        }
        out.accept("Highest block at Y " + top);
        int from = Math.min(319, Math.max(top, h) + 3);
        StringBuilder sb = new StringBuilder("Sky light (global/local) by Y:");
        for (int y = from; y >= Math.max(0, from - 7); y--) {
            Ref<ChunkStore> sec = cs.getChunkSectionReferenceAtBlock(x, y, z);
            String v = "-";
            if (sec != null && sec.isValid()) {
                BlockSection bs = store.getComponent(sec, BlockSection.getComponentType());
                if (bs != null) {
                    ChunkLightData g = bs.hasGlobalLight() ? bs.getGlobalLight() : null;
                    ChunkLightData l = bs.hasLocalLight() ? bs.getLocalLight() : null;
                    v = (g == null ? "x" : String.valueOf(g.getSkyLight(x & 31, y & 31, z & 31))) + "/"
                            + (l == null ? "x" : String.valueOf(l.getSkyLight(x & 31, y & 31, z & 31)));
                }
            } else {
                v = "unloaded";
            }
            sb.append(' ').append(y).append('=').append(v);
        }
        out.accept(sb.toString());
    }
}
