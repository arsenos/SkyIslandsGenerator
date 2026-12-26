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
 * Work is cut into 32x32x32 chunk sections, loaded a few sections ahead. Every 40 ms we hand the world thread a slice of
 * work, as big as {@link BuildPace} allows (at most 12 ms, less on a busy server, none when it can't keep up), so the server keeps ticking. One island at a time (builds and
 * deletes share this queue), server-wide; whose turn it is says {@link BuildOrder}.
 */
public final class IslandBuilder {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 40;
    /** Sections whose chunk load is requested ahead of the one being worked on. */
    private static final int PREFETCH_SECTIONS = 8;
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
    /** Pull #44: a delete wipes old water up to two chunks past its island, and a chunk is 32 wide. */
    private static final int DELETE_REACH = 96;

    /** Pull #44: everything waiting or running, in the order it gets its turn. */
    private List<Job> inOrder() {
        return BuildOrder.of(queue, j -> j.clear, (d, j) -> d.world == j.world && BuildOrder.near(
                com.skyislands.protect.IslandProtection.claimBounds(d.plot), com.skyislands.protect.IslandProtection.claimBounds(j.plot), DELETE_REACH));
    }

    /** Pull #44: how many jobs get their turn before this one. */
    private int ahead(@Nonnull Job job) {
        int n = 0;
        for (Job j : inOrder()) {
            if (j == job) return n;
            if (!j.cancelled) n++;
        }
        return n;
    }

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
        for (Job j : inOrder()) {
            if (j.plot.id().equals(plotId)) return i;
            i++;
        }
        return -1;
    }

    /** Number of builds/deletes waiting or running (server-wide; they run strictly one at a time). */
    public int queueSize() {
        int n = 0;
        for (Job j : queue) if (!j.cancelled) n++;
        return n;
    }

    /** True if a build or delete of one of this owner's islands is waiting or running. */
    public boolean hasJobForOwner(@Nonnull String ownerUuid) {
        for (Job j : queue) {
            if (!j.cancelled && ownerUuid.equals(j.plot.ownerUuid())) return true;
        }
        return false;
    }

    /** 0-based position of this owner's first job in the queue (0 = running now), or -1. */
    public int ownerQueuePosition(@Nonnull String ownerUuid) {
        int i = 0;
        for (Job j : inOrder()) {
            if (j.cancelled) continue;
            if (ownerUuid.equals(j.plot.ownerUuid())) return i;
            i++;
        }
        return -1;
    }

    /** True if a delete of this island is waiting or running. */
    public boolean isClearing(@Nonnull String plotId) {
        for (Job j : queue) {
            if (j.clear && !j.cancelled && j.plot.id().equals(plotId)) return true;
        }
        return false;
    }

    /**
     * Queues an island. onDone runs on the world thread once every block is placed. Jobs run one at
     * a time server-wide, so many players building at once can't lag the server; the owner is told
     * their place in line.
     */
    public void enqueue(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Consumer<IslandPlot> onDone) {
        if (isQueued(plot.id())) {
            return;
        }
        ShaperCache.warm(plot);   // Pull #37: the shape is ready before anything in the world asks for it
        Job job = new Job(world, plot, onDone, false);
        queue.add(job);
        int ahead = ahead(job);
        if (ahead > 0) {
            job.notifyOwner("Your island is #" + (ahead + 1) + " in the build queue (" + ahead
                    + " ahead of it). It will start automatically.");
        }
    }

    /**
     * Queues removal of an island: every block of it (and anything built up to 48 above it) becomes
     * air. Goes through the same one-at-a-time queue as builds. A second delete of the same island is
     * ignored; an unfinished build of it is cancelled.
     */
    public void enqueueClear(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Consumer<IslandPlot> onDone) {
        if (isClearing(plot.id())) {
            return;
        }
        for (Job j : queue) {
            if (!j.clear && j.plot.id().equals(plot.id())) {
                j.cancelled = true; // a running step finishes its slice, then the job is dropped without onDone
            }
        }
        Job job = new Job(world, plot, onDone, true);
        queue.add(job);
        int ahead = ahead(job);
        if (ahead > 0) {
            job.notifyOwner("Your island delete is #" + (ahead + 1) + " in the queue (" + ahead + " ahead of it).");
        }
    }

    /** Blocks above an island's top that a delete also clears (player builds). */
    private static final int CLEAR_ABOVE = 48;
    /** Pull #21: how far around an island old water and lava is wiped, and how many times it's looked over again. */
    private static final int SWEEP_CHUNKS = 2;
    private static final int MAX_EXTRA_ROUNDS = 6;
    private static volatile java.util.function.Supplier<List<IslandPlot>> others = List::of;

    /** Pull #21: the islands whose water a wipe must leave alone. */
    public static void setOthers(@Nonnull java.util.function.Supplier<List<IslandPlot>> all) {
        others = all;
    }

    private void tick() {
        try {
            List<Job> order = inOrder();
            Job job = order.isEmpty() ? null : order.getFirst();
            if (job == null || !job.idle.compareAndSet(true, false)) {
                return;
            }
            if (job.cancelled) {
                queue.remove(job);
                return;
            }
            if (!job.world.isAlive()) {
                queue.remove(job);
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
                    if (job.cancelled) {
                        queue.remove(job);
                    } else if (job.isDone()) {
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
    private record Section(int x0, int y0, int z0, boolean loadOnly, int vx, int vy, int vz, int lo, int hi, boolean fluidOnly) {
        Section(int x0, int y0, int z0, boolean loadOnly) {
            this(x0, y0, z0, loadOnly, 0, Integer.MIN_VALUE, 0, 0, 0, false);
        }

        Section(int x0, int y0, int z0, boolean loadOnly, int vx, int vy, int vz, int lo, int hi) {
            this(x0, y0, z0, loadOnly, vx, vy, vz, lo, hi, false);
        }

        /** Pull #15 (item 5): a section that only gets its water and lava wiped (around and under a deleted island). */
        static Section fluidSweep(int x0, int y0, int z0) {
            return new Section(x0, y0, z0, false, 0, Integer.MIN_VALUE, 0, 0, 0, true);
        }

        boolean verify() { return vy != Integer.MIN_VALUE; }
    }

    private static final class Job {
        final World world;
        final IslandPlot plot;
        final Consumer<IslandPlot> onDone;
        final boolean clear;
        final AtomicBoolean idle = new AtomicBoolean(true);
        volatile boolean cancelled;
        final long notBefore = System.currentTimeMillis() + SETTLE_MS;
        volatile LongOpenHashSet loadedSnapshot;
        int liveColumns;
        int staleColumns;
        boolean staleLogged;
        IslandShaper shaper;
        List<Section> sections;
        int sectionIndex;
        int cursor;
        int failures;
        int lastReportedQuarter;
        CompletableFuture<Ref<ChunkStore>> pending;
        Ref<ChunkStore> ref;
        boolean pendingPrefetched;
        final java.util.HashMap<Section, CompletableFuture<Ref<ChunkStore>>> ahead = new java.util.HashMap<>();
        final BlockType[] typeCache = new BlockType[1 << 16];
        final LongOpenHashSet tinted = new LongOpenHashSet();
        boolean tintWarned;
        boolean fluidWarned;
        int fluidsWiped;
        boolean fluidLogged;
        /** Pull #21: the sections of one water round, what this round found so far, and how many rounds were added. */
        List<Section> sweep = List.of();
        int roundWiped;
        int extraRounds;
        /** Pull #37 */
        final BuildPace pace = new BuildPace();
        long startedAt;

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
                    boolean known = existing == null || existing.contains(ChunkUtil.indexChunk(cx, cz));
                    if (!known && !clear) {
                        // Not in the saved-chunk index. It may still exist (the index misses chunks saved in
                        // earlier sessions): load one block where the island must be and fill the chunk live
                        // if it came back empty. A truly new chunk is drawn by the world generator.
                        int bestY = Integer.MIN_VALUE, bx = 0, bz = 0, lo2 = Integer.MAX_VALUE, hi2 = Integer.MIN_VALUE;
                        for (int lx = 0; lx < 32; lx++) {
                            for (int lz = 0; lz < 32; lz++) {
                                IslandShaper.Column c = shaper.column(cx * 32 + lx, cz * 32 + lz);
                                if (c == null) continue;
                                lo2 = Math.min(lo2, c.minY);
                                hi2 = Math.max(hi2, c.maxY);
                                if (((lx | lz) & 7) == 4 && c.maxY > bestY) {
                                    for (int y = c.maxY; y >= c.minY; y--) {
                                        if (shaper.blockAt(cx * 32 + lx, y, cz * 32 + lz, c) > 0) {
                                            if (y > bestY) { bestY = y; bx = cx * 32 + lx; bz = cz * 32 + lz; }
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                        if (bestY != Integer.MIN_VALUE && bestY >= 0 && bestY <= 319) {
                            list.add(new Section(cx * 32, bestY, cz * 32, true, bx, bestY, bz, Math.max(0, lo2), Math.min(319, hi2)));
                        }
                        continue;
                    }
                    if (!known) continue;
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
                // Pull #15 (item 5): water and lava that flowed off the island (waterfalls, lava falls) sit
                // outside the island's own columns and below it, where the block clear never reached, and they
                // poured over the next island built there.
                // Pull #21: they still did, because the island was cleaned one piece at a time and water from a piece not
                // cleaned yet flowed back into a clean one. Now all the water goes first, everywhere, two chunks further
                // out; then the blocks; then the water again, until a whole round finds none (see step()).
                int blocks = list.size();
                sweep = sweepSections(existing, cx0, cx1, cz0, cz1);
                list.addAll(0, sweep);
                list.addAll(sweep);
                LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + ": deleting " + blocks
                        + " island section(s) and wiping water/lava in " + sweep.size() + " around, over and under it");
                sections = list;
                notifyOwner("Deleting your island...");
                return;
            }
            // Pull #21: old water and lava of an island that stood here before goes before the new one is made
            if (!plot.built()) list.addAll(0, sweepSections(existing, cx0, cx1, cz0, cz1));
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

        /**
         * Pull #21: every section, from the bottom of the world up, of the chunks under and up to two chunks around the
         * island that exist already. Chunks another island's land reaches into are left out: that water is theirs.
         */
        private List<Section> sweepSections(LongOpenHashSet existing, int cx0, int cx1, int cz0, int cz1) {
            int top = Integer.MIN_VALUE;
            for (int x = cx0 * 32; x < cx1 * 32 + 32; x += 4) {
                for (int z = cz0 * 32; z < cz1 * 32 + 32; z += 4) {
                    IslandShaper.Column c = shaper.column(x, z);
                    if (c != null) top = Math.max(top, c.maxY);
                }
            }
            top = top == Integer.MIN_VALUE ? 319 : Math.min(319, top + CLEAR_ABOVE);
            List<int[]> taken = new ArrayList<>();
            for (IslandPlot p : others.get()) {
                if (!p.id().equals(plot.id()) && com.skyislands.grid.Realms.current(p)) taken.add(com.skyislands.protect.IslandProtection.claimBounds(p));
            }
            List<Section> out = new ArrayList<>();
            for (int cx = cx0 - SWEEP_CHUNKS; cx <= cx1 + SWEEP_CHUNKS; cx++) {
                next:
                for (int cz = cz0 - SWEEP_CHUNKS; cz <= cz1 + SWEEP_CHUNKS; cz++) {
                    if (existing != null && !existing.contains(ChunkUtil.indexChunk(cx, cz))) continue;
                    for (int[] t : taken) {
                        if (cx * 32 + 31 >= t[0] && cx * 32 <= t[2] && cz * 32 + 31 >= t[1] && cz * 32 <= t[3]) continue next;
                    }
                    for (int sy = top >> 5; sy >= 0; sy--) out.add(Section.fluidSweep(cx * 32, sy * 32, cz * 32));
                }
            }
            return out;
        }

        boolean isDone() {
            if (sections != null && sectionIndex >= sections.size() && staleColumns > 0 && !staleLogged) {
                staleLogged = true;
                LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + ": filled " + staleColumns + " old empty chunk column(s) live");
            }
            boolean done = sections != null && sectionIndex >= sections.size();
            if (done && startedAt > 0) {
                LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + " (" + plot.islandWidth() + " wide) " + (clear ? "deleted" : "made") + " in "
                        + (System.nanoTime() - startedAt) / 1_000_000_000L + " s; " + pace.report());
                startedAt = 0;
            }
            if (done && fluidsWiped > 0 && !fluidLogged) {
                fluidLogged = true;
                LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + ": removed " + fluidsWiped + " block(s) of old water/lava");
            }
            return done;
        }

        /** Runs on the world thread. */
        void step() {
            long from = System.nanoTime(), step = world.getTickStepNanos(), tick = world.getTick();
            if (startedAt == 0 && sectionIndex == 0) startedAt = from;
            long budget = pace.next(world.getBufferedTickLengthMetricSet().getLastValue(), step, tick, from);
            if (budget == 0) return;
            try {
                step(from + budget, pace.ahead(PREFETCH_SECTIONS, step));
            } finally {
                pace.spent(tick, System.nanoTime() - from);
            }
        }

        private void step(long deadline, int prefetch) {
            ChunkStore chunkStore = world.getChunkStore();
            while (System.nanoTime() < deadline && sectionIndex < sections.size()) {
                Section s = sections.get(sectionIndex);
                if (ref == null || !ref.isValid()) {
                    ref = null;
                    if (pending == null) {
                        CompletableFuture<Ref<ChunkStore>> pre = ahead.remove(s);
                        pendingPrefetched = pre != null;
                        pending = pre != null ? pre
                                : chunkStore.getChunkSectionReferenceAtBlockAsync(s.x0, s.y0, s.z0, SECTION_LOAD_FLAGS);
                    }
                    // Ask for the next few sections now, so they load/generate while we work on this one
                    // (before, each section cost at least one extra 50 ms round-trip just to load).
                    for (int i = sectionIndex + 1; i < sections.size() && i <= sectionIndex + prefetch; i++) {
                        Section n = sections.get(i);
                        if (!ahead.containsKey(n) && !n.equals(s)) {
                            ahead.put(n, chunkStore.getChunkSectionReferenceAtBlockAsync(n.x0, n.y0, n.z0, SECTION_LOAD_FLAGS));
                        }
                    }
                    if (!pending.isDone()) {
                        return; // chunk still loading, try again next tick
                    }
                    Ref<ChunkStore> r = pending.join();
                    pending = null;
                    if (r == null || !r.isValid()) {
                        // a prefetched section may have been unloaded again meanwhile: just ask again
                        if (!pendingPrefetched && ++failures > 20) throw new IllegalStateException("Could not load section " + s);
                        continue;
                    }
                    ref = r;
                }
                if (s.verify()) {
                    cursor = 32 * 32;
                    var bs = chunkStore.getStore().getComponent(ref,
                            com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection.getComponentType());
                    IslandShaper.Column vc = shaper.column(s.vx, s.vz);
                    int want = vc == null ? 0 : shaper.blockAt(s.vx, s.vy, s.vz, vc);
                    int got = bs == null ? -1 : bs.get(s.vx & 31, s.vy & 31, s.vz & 31);
                    if (want > 0 && got == 0) {
                        // an old empty chunk: fill this column live
                        List<Section> add = new ArrayList<>();
                        for (int sy = s.lo >> 5; sy <= s.hi >> 5; sy++) add.add(new Section(s.x0, sy * 32, s.z0, false));
                        sections.addAll(sectionIndex + 1, add);
                        staleColumns++;
                    }
                } else if (s.loadOnly) {
                    cursor = 32 * 32; // generated (and drawn by the world generator) by loading it
                } else if (s.fluidOnly) {
                    int n = wipeAllFluids(chunkStore, s);
                    fluidsWiped += n;
                    roundWiped += n;
                    cursor = 32 * 32;
                } else {
                    if (cursor == 0) {
                        // Pull #15 (item 5): no old water or lava left in this section, before a delete clears it
                        // or a build fills it (water left by an island deleted before this fix).
                        fluidsWiped += wipeAllFluids(chunkStore, s);
                    }
                    if (!clear && cursor == 0 && tinted.add(ChunkUtil.indexChunk(s.x0 >> 5, s.z0 >> 5))) {
                        tintChunk(chunkStore, s);
                    }
                }
                // Look the section's components up once (BlockOperations.setBlock(store, ref, ...) does these
                // 4 lookups for every single block), then call the overload that takes them directly.
                var cstore = chunkStore.getStore();
                var csecFast = cursor < 32 * 32 ? cstore.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType()) : null;
                if (cursor < 32 * 32 && csecFast == null) {
                    cursor = 32 * 32; // setBlock would have returned false for every block of it
                }
                var bsecFast = csecFast == null ? null : cstore.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection.getComponentType());
                var colRef = csecFast == null ? null : csecFast.getChunkColumnReference();
                var hmFast = colRef == null ? null : cstore.getComponent(colRef,
                        com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn.getComponentType());
                var bcsFast = csecFast == null ? null : cstore.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection.getComponentType());
                while (cursor < 32 * 32 && System.nanoTime() < deadline) {
                    int x = s.x0 + (cursor & 31);
                    int z = s.z0 + (cursor >> 5);
                    IslandShaper.Column c = shaper.column(x, z);
                    if (c != null && clear) {
                        int yMin = Math.max(c.minY, s.y0);
                        int yMax = Math.min(Math.min(319, c.maxY + CLEAR_ABOVE), s.y0 + 31);
                        for (int y = yMin; y <= yMax; y++) {
                            if (bcsFast == null) bcsFast = cstore.getComponent(ref, com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection.getComponentType()); // may be created by a block entity
                            BlockOperations.setBlock(chunkStore, ref, csecFast, bsecFast, bcsFast, hmFast,
                                    x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY, 0, 0, SET_FLAGS);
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
                                if (bcsFast == null) bcsFast = cstore.getComponent(ref, com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection.getComponentType()); // may be created by a block entity
                                BlockOperations.setBlock(chunkStore, ref, csecFast, bsecFast, bcsFast, hmFast,
                                        x, y, z, id, type(id), 0, 0, SET_FLAGS);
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
                    if (!s.fluidOnly) roundWiped = 0;   // only what the round after the blocks still finds counts
                    if (clear && sectionIndex >= sections.size() && roundWiped > 0 && extraRounds < MAX_EXTRA_ROUNDS) {
                        // Pull #21: some water was still flowing: one more round
                        extraRounds++;
                        roundWiped = 0;
                        sections.addAll(sweep);
                    }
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

        /** Pull #15 (item 5): removes every water/lava cell in the current section. Returns how many. */
        private int wipeAllFluids(ChunkStore chunkStore, Section s) {
            try {
                var store = chunkStore.getStore();
                var fsec = store.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
                if (fsec == null) return 0;
                var bsec = store.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection.getComponentType());
                var csec = store.getComponent(ref,
                        com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType());
                int n = 0;
                for (int ly = 0; ly < 32; ly++) {
                    for (int lz = 0; lz < 32; lz++) {
                        for (int lx = 0; lx < 32; lx++) {
                            int x = s.x0 + lx, y = s.y0 + ly, z = s.z0 + lz;   // world coordinates, as placeFluids uses
                            if (fsec.getFluidId(x, y, z) == 0) continue;
                            fsec.setFluid(x, y, z, 0, (byte) 0);
                            if (csec != null && bsec != null) {
                                BlockOperations.updateBlockArea(chunkStore, csec, bsec, x, y, z);
                            }
                            n++;
                        }
                    }
                }
                return n;
            } catch (Throwable t) {
                if (!fluidWarned) {
                    fluidWarned = true;
                    LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not wipe water/lava in a section of " + plot.id());
                }
                return 0;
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
                    p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] " + text));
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
