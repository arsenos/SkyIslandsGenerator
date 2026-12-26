package com.skyislands.build;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #35: takes away the lava and water that hangs in the open sky where an island was deleted before Pull #15. Back then only the
 * blocks went, and beside the lobby its lava still hung in the air, like red leaves from far away (Sam's video, Dec 26).
 *
 * <p>Once per server ({@code old-water-swept.txt} in the data folder says it's done), a little per tick. Land that belongs to an island,
 * the lobby or the market is never touched.
 */
public final class OldWater {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String DONE = "old-water-swept.txt";
    private static final long START_SEC = 45, TICK_MS = 50, BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(4);
    /** The list of saved chunks can miss older ones, so around the lobby every chunk is looked at. */
    private static final int NEAR_CHUNKS = 25;
    /** Only chunks that exist, and asleep: water in a chunk that ticks flows on while we take it away. */
    private static final int LOAD_FLAGS = GetChunkFlags.NO_GENERATE, AHEAD = 40, ROUNDS = 5, SAY_EVERY = 1000;

    private static ScheduledExecutorService worker;

    private OldWater() {
    }

    /** From the plugin's setup(). Never throws. */
    public static synchronized void install(@Nonnull Path dataDir, @Nonnull IslandService service) {
        stop();
        Path done = dataDir.resolve(DONE);
        if (Files.exists(done)) return;
        ScheduledExecutorService w = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-OldWater");
            t.setDaemon(true);
            return t;
        });
        worker = w;
        w.schedule(() -> {
            try {
                World world = Universe.get().getWorlds().values().stream().filter(IslandService::isSkyWorld).findFirst().orElse(null);
                if (world != null) new Sweep(world, service, done, w).start();
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not look for old water and lava");
            }
        }, START_SEC, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }

    /** True when this chunk has land of somebody (an island, the lobby, the market) in it. {@code claims}: x0, z0, x1, z1. */
    static boolean taken(int cx, int cz, @Nonnull List<int[]> claims) {
        for (int[] t : claims) {
            if (cx * 32 + 31 >= t[0] && cx * 32 <= t[2] && cz * 32 + 31 >= t[1] && cz * 32 <= t[3]) return true;
        }
        return false;
    }

    /** Only the world thread, after {@link #start}. */
    private static final class Sweep {
        private final World world;
        private final IslandService service;
        private final Path done;
        private final ScheduledExecutorService w;
        private List<int[]> todo = new ArrayList<>();
        private final List<String> where = new ArrayList<>();
        private final Set<Long> found = new HashSet<>();
        private int at, round = 1, wiped, chunks, missing, failed, said;
        private final List<CompletableFuture<Ref<ChunkStore>>> ahead = new ArrayList<>();

        Sweep(World world, IslandService service, Path done, ScheduledExecutorService w) {
            this.world = world;
            this.service = service;
            this.done = done;
            this.w = w;
        }

        void start() {
            LongOpenHashSet known = new LongOpenHashSet();
            try {
                known.addAll(world.getChunkStore().getSaver().getIndexes());
            } catch (IOException | RuntimeException e) {
                LOG.at(Level.INFO).log("[SkyIslands] Old water: no list of saved chunks, looking around the lobby only");
            }
            for (int cx = -NEAR_CHUNKS; cx <= NEAR_CHUNKS; cx++) {
                for (int cz = -NEAR_CHUNKS; cz <= NEAR_CHUNKS; cz++) known.add(ChunkUtil.indexChunk(cx, cz));
            }
            Set<Long> all = new LinkedHashSet<>(known);
            fill(all);
            chunks = todo.size() / 10;
            LOG.at(Level.INFO).log("[SkyIslands] Looking for old water and lava in the open sky: " + chunks + " chunks");
            next();
        }

        /** Every section of these chunks, the top first: what's above flows down. */
        private void fill(Set<Long> of) {
            List<int[]> claims = claims();
            todo = new ArrayList<>();
            at = 0;
            said = 0;
            for (long i : of) {
                int cx = ChunkUtil.xOfChunkIndex(i), cz = ChunkUtil.zOfChunkIndex(i);
                if (taken(cx, cz, claims)) continue;
                for (int sy = 9; sy >= 0; sy--) todo.add(new int[]{cx, sy, cz});
            }
        }

        private List<int[]> claims() {
            List<int[]> out = new ArrayList<>();
            for (IslandPlot p : service.registry().allPlots()) if (com.skyislands.grid.Realms.current(p)) out.add(IslandProtection.claimBounds(p));
            return out;
        }

        private void next() {
            if (w.isShutdown()) return;
            w.schedule(() -> world.execute(() -> {
                try {
                    if (step()) next();
                } catch (RuntimeException | LinkageError e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Looking for old water and lava stopped; it starts again with the server");
                }
            }), TICK_MS, TimeUnit.MILLISECONDS);
        }

        /** False when all is done. */
        private boolean step() {
            ChunkStore cs = world.getChunkStore();
            long end = System.nanoTime() + BUDGET_NANOS;
            while (System.nanoTime() < end) {
                if (at >= todo.size()) {
                    if (found.isEmpty() || round >= ROUNDS) {
                        finish();
                        return false;
                    }
                    // some of it may have flowed on while it went: those chunks and the ones around them again
                    Set<Long> again = new LinkedHashSet<>();
                    for (long i : found) {
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dz = -1; dz <= 1; dz++) again.add(ChunkUtil.indexChunk(ChunkUtil.xOfChunkIndex(i) + dx, ChunkUtil.zOfChunkIndex(i) + dz));
                        }
                    }
                    found.clear();
                    round++;
                    ahead.clear();
                    fill(again);
                    continue;
                }
                while (ahead.size() < AHEAD && at + ahead.size() < todo.size()) {
                    int[] s = todo.get(at + ahead.size());
                    ahead.add(cs.getChunkSectionReferenceAtBlockAsync(s[0] * 32, s[1] * 32, s[2] * 32, LOAD_FLAGS));
                }
                CompletableFuture<Ref<ChunkStore>> f = ahead.getFirst();
                if (!f.isDone()) return true;
                ahead.removeFirst();
                int[] s = todo.get(at);
                Ref<ChunkStore> ref = f.isCompletedExceptionally() ? null : f.join();
                if (ref == null) {   // never made: there is nothing in it
                    missing++;
                    while (at + 1 < todo.size() && todo.get(at + 1)[0] == s[0] && todo.get(at + 1)[2] == s[2]) {
                        at++;
                        if (!ahead.isEmpty()) ahead.removeFirst();
                    }
                } else if (!ref.isValid()) {
                    // gone again before its turn: once more, but never for ever
                    if (++failed % 3 != 0) {
                        ahead.clear();
                        continue;
                    }
                } else {
                    int n = wipe(cs, ref, s);
                    if (n > 0) {
                        wiped += n;
                        if (where.size() < 60) where.add(s[0] * 32 + " " + s[1] * 32 + " " + s[2] * 32 + " (" + n + ")");
                        found.add(ChunkUtil.indexChunk(s[0], s[2]));
                    }
                }
                at++;
                if (at / 10 / SAY_EVERY > said) {
                    said = at / 10 / SAY_EVERY;
                    LOG.at(Level.INFO).log("[SkyIslands] Old water: " + at / 10 + " of " + todo.size() / 10 + " chunks, " + wiped + " block(s) so far " + where);
                    where.clear();
                }
            }
            return true;
        }

        private int wipe(ChunkStore cs, Ref<ChunkStore> ref, int[] s) {
            var store = cs.getStore();
            FluidSection fluids = store.getComponent(ref, FluidSection.getComponentType());
            if (fluids == null) return 0;
            BlockSection blocks = null;
            ChunkSection section = null;
            int n = 0;
            for (int y = s[1] * 32; y < s[1] * 32 + 32; y++) {
                for (int z = s[2] * 32; z < s[2] * 32 + 32; z++) {
                    for (int x = s[0] * 32; x < s[0] * 32 + 32; x++) {
                        if (fluids.getFluidId(x, y, z) == 0) continue;
                        if (n == 0 && taken(s[0], s[2], claims())) return 0;   // an island was made here since the start
                        if (n++ == 0) {
                            blocks = store.getComponent(ref, BlockSection.getComponentType());
                            section = store.getComponent(ref, ChunkSection.getComponentType());
                        }
                        fluids.setFluid(x, y, z, 0, (byte) 0);
                        if (blocks != null && section != null) BlockOperations.updateBlockArea(cs, section, blocks, x, y, z);
                    }
                }
            }
            return n;
        }

        private void finish() {
            LOG.at(Level.INFO).log("[SkyIslands] Old water and lava in the open sky: " + wiped + " block(s) removed, " + (chunks - missing) + " chunks looked at, " + failed + " load(s) again, " + round + " round(s)");
            w.execute(() -> {
                try {
                    Files.writeString(done, "Pull #35: old water and lava removed from the open sky on " + LocalDateTime.now().withNano(0) + ": " + wiped
                            + " blocks. Delete this file to look once more at the next start.\n", StandardCharsets.UTF_8);
                } catch (IOException e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write " + DONE);
                }
                stop();
            });
        }
    }
}
