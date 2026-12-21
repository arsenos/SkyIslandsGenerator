package com.skyislands.build;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.grid.IslandPlot;
import com.skyislands.worldgen.BlockPalette;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.ShaperCache;
import com.hypixel.hytale.math.util.ChunkUtil;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Finishes a newly claimed island. Most of an island is drawn by the world generator the first
 * time each chunk loads, so here we only:
 *  1. place blocks live into chunks that ALREADY existed (saved on disk or loaded) when the island
 *     was claimed, because the generator never runs for those again;
 *  2. pre-load a 5x5 chunk area around the spawn point so the owner lands on solid ground.
 *
 * Work is cut into 32x32x32 chunk sections. Every 50 ms we hand the world thread a slice of
 * work capped at {@link #BUDGET_NANOS}, so the server keeps ticking. One island at a time.
 */
public final class IslandBuilder {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 50;
    private static final long BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(8);
    /** Wait this long after a claim before looking for existing chunks, so any chunk that was
     *  mid-generation when the island was registered has been saved/loaded by then. */
    private static final long SETTLE_MS = 2000;
    private static final int SPAWN_PRELOAD_RADIUS_CHUNKS = 2; // 5x5
    /**
     * Load flag passed to getChunkSectionReferenceAtBlockAsync. 4 is what the built-in
     * /block set command uses (GUESS: it means "load or generate the chunk if needed").
     */
    private static final int SECTION_LOAD_FLAGS = 4;
    private static final int SET_FLAGS = SetBlockSettings.NO_SEND_PARTICLES
            | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_DROP_ITEMS;

    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SkyIslands-Builder");
        t.setDaemon(true);
        return t;
    });
    private final ConcurrentLinkedQueue<Job> queue = new ConcurrentLinkedQueue<>();

    public void start() {
        ticker.scheduleAtFixedRate(this::tick, 200, TICK_MS, TimeUnit.MILLISECONDS);
    }

    public void shutdown() {
        ticker.shutdownNow();
    }

    public boolean isQueued(@Nonnull String plotId) {
        return queue.stream().anyMatch(j -> j.plot.id().equals(plotId));
    }

    public int queuePosition(@Nonnull String plotId) {
        int i = 0;
        for (Job j : queue) {
            if (j.plot.id().equals(plotId)) return i;
            i++;
        }
        return -1;
    }

    /** Queues an island. onDone runs on the world thread once every block is placed. */
    public void enqueue(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Consumer<IslandPlot> onDone) {
        if (isQueued(plot.id())) {
            return;
        }
        queue.add(new Job(world, plot, onDone, false));
    }

    /** Queues removal of an island: every block of it (and anything built up to 48 above it) becomes air. */
    public void enqueueClear(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Consumer<IslandPlot> onDone) {
        queue.removeIf(j -> j.plot.id().equals(plot.id()) && !j.clear);
        queue.add(new Job(world, plot, onDone, true));
    }

    /** Blocks above an island's top that a delete also clears (player builds). */
    private static final int CLEAR_ABOVE = 48;

    private void tick() {
        try {
            Job job = queue.peek();
            if (job == null || !job.idle.compareAndSet(true, false)) {
                return;
            }
            if (!job.world.isAlive()) {
                queue.poll();
                return;
            }
            if (System.currentTimeMillis() < job.notBefore) {
                job.idle.set(true);
                return;
            }
            if (job.loadedSnapshot == null) {
                // The loaded-chunk set belongs to the world thread: copy it there.
                job.world.execute(() -> {
                    try {
                        job.loadedSnapshot = new LongOpenHashSet(job.world.getChunkStore().getChunkIndexes());
                    } catch (Throwable t) {
                        LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not list loaded chunks");
                        job.loadedSnapshot = new LongOpenHashSet();
                    } finally {
                        job.idle.set(true);
                    }
                });
                return;
            }
            if (job.sections == null) {
                job.prepare(); // heavy-ish maths, done here instead of on the world thread
            }
            job.world.execute(() -> {
                try {
                    job.step();
                } catch (Throwable t) {
                    LOG.at(Level.SEVERE).withCause(t).log("[SkyIslands] Island build step failed for " + job.plot.id());
                    job.failures++;
                    job.ref = null;
                    job.pending = null;
                    if (job.failures > 20) {
                        job.notifyOwner("Building your island failed. Ask an admin to check the server log.");
                        queue.remove(job);
                    }
                } finally {
                    if (job.isDone()) {
                        queue.remove(job);
                        job.notifyOwner(job.clear ? "Your island was deleted." : "Your island is ready!");
                        try {
                            job.onDone.accept(job.plot);
                        } catch (Throwable t) {
                            LOG.at(Level.SEVERE).withCause(t).log("[SkyIslands] onDone failed for " + job.plot.id());
                        }
                    }
                    job.idle.set(true);
                }
            });
        } catch (Throwable t) {
            LOG.at(Level.SEVERE).withCause(t).log("[SkyIslands] Builder tick failed");
        }
    }

    /** One 32x32 chunk column slice, vertically limited to one 32-tall section. loadOnly = just make
     *  sure it's generated (the world generator draws the island there). */
    private record Section(int x0, int y0, int z0, boolean loadOnly) {}

    private static final class Job {
        final World world;
        final IslandPlot plot;
        final Consumer<IslandPlot> onDone;
        final boolean clear;
        final AtomicBoolean idle = new AtomicBoolean(true);
        final long notBefore = System.currentTimeMillis() + SETTLE_MS;
        volatile LongOpenHashSet loadedSnapshot;
        int liveColumns;
        IslandShaper shaper;
        List<Section> sections;
        int sectionIndex;
        int cursor;
        int failures;
        int lastReportedQuarter;
        CompletableFuture<Ref<ChunkStore>> pending;
        Ref<ChunkStore> ref;
        final BlockType[] typeCache = new BlockType[1 << 16];
        final LongOpenHashSet tinted = new LongOpenHashSet();
        boolean tintWarned;

        Job(World world, IslandPlot plot, Consumer<IslandPlot> onDone, boolean clear) {
            this.clear = clear;
            this.world = world;
            this.plot = plot;
            this.onDone = onDone;
        }

        void prepare() {
            shaper = ShaperCache.get(plot);
            LongOpenHashSet existing = new LongOpenHashSet(loadedSnapshot);
            try {
                existing.addAll(world.getChunkStore().getSaver().getIndexes());
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not list saved chunks; building the whole island live");
                existing = null;
            }
            List<Section> list = new ArrayList<>();
            int cx0 = Math.floorDiv(shaper.minX(), 32);
            int cx1 = Math.floorDiv(shaper.maxX(), 32);
            int cz0 = Math.floorDiv(shaper.minZ(), 32);
            int cz1 = Math.floorDiv(shaper.maxZ(), 32);
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int cz = cz0; cz <= cz1; cz++) {
                    if (existing != null && !existing.contains(ChunkUtil.indexChunk(cx, cz))) {
                        continue; // never generated: the world generator will draw it
                    }
                    int lo = Integer.MAX_VALUE;
                    int hi = Integer.MIN_VALUE;
                    for (int lx = 0; lx < 32; lx++) {
                        for (int lz = 0; lz < 32; lz++) {
                            IslandShaper.Column c = shaper.column(cx * 32 + lx, cz * 32 + lz);
                            if (c != null) {
                                lo = Math.min(lo, c.minY);
                                hi = Math.max(hi, c.maxY);
                            }
                        }
                    }
                    if (lo > hi) continue;
                    liveColumns++;
                    if (clear) hi += CLEAR_ABOVE;
                    lo = Math.max(0, lo);
                    hi = Math.min(319, hi);
                    for (int sy = lo >> 5; sy <= hi >> 5; sy++) {
                        list.add(new Section(cx * 32, sy * 32, cz * 32, false));
                    }
                }
            }
            if (clear) {
                sections = list;
                notifyOwner("Deleting your island...");
                return;
            }
            // Pre-generate a 5x5 chunk area around the spawn point.
            double[] sp = shaper.spawnPoint();
            int scx = Math.floorDiv((int) Math.floor(sp[0]), 32);
            int scz = Math.floorDiv((int) Math.floor(sp[2]), 32);
            int sy = Math.clamp((int) sp[1], 0, 319);
            for (int dx = -SPAWN_PRELOAD_RADIUS_CHUNKS; dx <= SPAWN_PRELOAD_RADIUS_CHUNKS; dx++) {
                for (int dz = -SPAWN_PRELOAD_RADIUS_CHUNKS; dz <= SPAWN_PRELOAD_RADIUS_CHUNKS; dz++) {
                    list.add(new Section((scx + dx) * 32, sy, (scz + dz) * 32, true));
                }
            }
            sections = list;
            LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + ": " + liveColumns
                    + " existing chunk column(s) to fill live, rest drawn by the world generator");
            notifyOwner("Building your island (" + plot.islandWidth() + " blocks wide, "
                    + pretty(plot.primaryBiome().name()) + ")... this can take a minute.");
        }

        boolean isDone() {
            return sections != null && sectionIndex >= sections.size();
        }

        /** Runs on the world thread. */
        void step() {
            ChunkStore chunkStore = world.getChunkStore();
            long deadline = System.nanoTime() + BUDGET_NANOS;
            while (System.nanoTime() < deadline && sectionIndex < sections.size()) {
                Section s = sections.get(sectionIndex);
                if (ref == null || !ref.isValid()) {
                    ref = null;
                    if (pending == null) {
                        pending = chunkStore.getChunkSectionReferenceAtBlockAsync(s.x0, s.y0, s.z0, SECTION_LOAD_FLAGS);
                    }
                    if (!pending.isDone()) {
                        return; // chunk still loading, try again next tick
                    }
                    Ref<ChunkStore> r = pending.join();
                    pending = null;
                    if (r == null || !r.isValid()) {
                        if (++failures > 20) throw new IllegalStateException("Could not load section " + s);
                        continue;
                    }
                    ref = r;
                }
                if (s.loadOnly) {
                    cursor = 32 * 32; // generated (and drawn by the world generator) by loading it
                } else if (!clear && cursor == 0 && tinted.add(ChunkUtil.indexChunk(s.x0 >> 5, s.z0 >> 5))) {
                    tintChunk(chunkStore, s);
                }
                while (cursor < 32 * 32 && System.nanoTime() < deadline) {
                    int x = s.x0 + (cursor & 31);
                    int z = s.z0 + (cursor >> 5);
                    IslandShaper.Column c = shaper.column(x, z);
                    if (c != null && clear) {
                        int yMin = Math.max(c.minY, s.y0);
                        int yMax = Math.min(Math.min(319, c.maxY + CLEAR_ABOVE), s.y0 + 31);
                        for (int y = yMin; y <= yMax; y++) {
                            BlockOperations.setBlock(chunkStore, ref, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY, 0, 0, SET_FLAGS);
                        }
                        if (shaper.hasFluid(c) && yMin <= yMax) {
                            clearFluids(chunkStore, x, z, yMin, Math.min(yMax, c.maxY));
                        }
                    } else if (c != null) {
                        int yMin = Math.max(c.minY, s.y0);
                        int yMax = Math.min(c.maxY, s.y0 + 31);
                        for (int y = yMin; y <= yMax; y++) {
                            int id = shaper.blockAt(x, y, z, c);
                            if (id > 0) {
                                BlockOperations.setBlock(chunkStore, ref, x, y, z, id, type(id), 0, 0, SET_FLAGS);
                            }
                        }
                        if (shaper.hasFluid(c)) {
                            placeFluids(chunkStore, x, z, yMin, yMax, c);
                        }
                    }
                    cursor++;
                }
                if (cursor >= 32 * 32) {
                    cursor = 0;
                    ref = null;
                    sectionIndex++;
                    reportProgress();
                }
            }
        }

        private void placeFluids(ChunkStore chunkStore, int x, int z, int yMin, int yMax, IslandShaper.Column c) {
            var store = chunkStore.getStore();
            var fsec = store.ensureAndGetComponent(ref,
                    com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
            var bsec = store.getComponent(ref,
                    com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection.getComponentType());
            var csec = store.getComponent(ref,
                    com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType());
            for (int y = yMin; y <= yMax; y++) {
                int f = shaper.fluidAt(x, y, z, c);
                if (f > 0) {
                    fsec.setFluid(x, y, z, f, shaper.fluidLevel(f));
                    if (csec != null && bsec != null) {
                        BlockOperations.updateBlockArea(chunkStore, csec, bsec, x, y, z);
                    }
                }
            }
        }

        /** Grass colour for every island column of this (already existing) chunk. */
        private void tintChunk(ChunkStore chunkStore, Section s) {
            try {
                var store = chunkStore.getStore();
                var csec = store.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType());
                if (csec == null) return;
                var col = csec.getChunkColumnReference();
                if (col == null || !col.isValid()) return;
                var wc = store.getComponent(col, com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk.getComponentType());
                var bc = store.getComponent(col, com.hypixel.hytale.server.core.universe.world.chunk.BlockChunk.getComponentType());
                if (wc == null || bc == null) return;
                for (int lx = 0; lx < 32; lx++) {
                    for (int lz = 0; lz < 32; lz++) {
                        IslandShaper.Column c = shaper.column(s.x0 + lx, s.z0 + lz);
                        if (c != null) bc.setTint(wc, lx, lz, shaper.tintAt(c));
                    }
                }
                wc.markNeedsSaving();
            } catch (Throwable t) {
                if (!tintWarned) {
                    tintWarned = true;
                    LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not set grass colour on a live chunk");
                }
            }
        }

        private void clearFluids(ChunkStore chunkStore, int x, int z, int yMin, int yMax) {
            var store = chunkStore.getStore();
            var fsec = store.getComponent(ref,
                    com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
            if (fsec == null) return;
            var bsec = store.getComponent(ref,
                    com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection.getComponentType());
            var csec = store.getComponent(ref,
                    com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType());
            for (int y = yMin; y <= yMax; y++) {
                fsec.setFluid(x, y, z, 0, (byte) 0);
                if (csec != null && bsec != null) {
                    BlockOperations.updateBlockArea(chunkStore, csec, bsec, x, y, z);
                }
            }
        }

        private BlockType type(int id) {
            BlockType t = id < typeCache.length ? typeCache[id] : null;
            if (t == null) {
                t = BlockPalette.blockType(id);
                if (id < typeCache.length) typeCache[id] = t;
            }
            return t;
        }

        private void reportProgress() {
            int quarter = sectionIndex * 4 / Math.max(1, sections.size());
            if (quarter > lastReportedQuarter && quarter < 4) {
                lastReportedQuarter = quarter;
                notifyOwner("Island " + (quarter * 25) + (clear ? "% deleted..." : "% built..."));
            }
        }

        void notifyOwner(String text) {
            if (plot.isStarter()) return;
            try {
                PlayerRef p = Universe.get().getPlayer(UUID.fromString(plot.ownerUuid()));
                if (p != null) {
                    p.sendMessage(Message.raw("[Sky Islands] " + text));
                }
            } catch (IllegalArgumentException ignored) {
                // owner id isn't a UUID
            }
        }
    }

    static String pretty(String enumName) {
        String s = enumName.toLowerCase().replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
