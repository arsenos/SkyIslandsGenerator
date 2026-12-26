package com.skyislands.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * One shared IslandShaper per island, used by both the world generator and the live builder.
 *
 * <p>Pull #37: making one takes up to half a second for an island 1400 wide and two seconds for 3000. It's made once, however many
 * threads ask for it at the same time, and ahead of time on a thread of its own ({@link #warm}), so the world doesn't stand still for it.
 */
public final class ShaperCache {

    private static final ConcurrentHashMap<String, IslandShaper> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> LOCKS = new ConcurrentHashMap<>();
    private static final ExecutorService WARMER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SkyIslands-Shapes");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private ShaperCache() {}

    @Nonnull
    public static IslandShaper get(@Nonnull IslandPlot plot) {
        IslandShaper s = ready(plot);
        if (s != null) return s;
        long from = System.nanoTime();
        synchronized (LOCKS.computeIfAbsent(plot.id(), k -> new Object())) {
            s = ready(plot);
            if (s == null) {
                s = new IslandShaper(plot);
                if (s.isReady()) CACHE.put(plot.id(), s);
            }
        }
        long ms = (System.nanoTime() - from) / 1_000_000;
        if (ms >= 50 && Thread.currentThread().getName().startsWith("WorldThread")) {
            HytaleLogger.getLogger().at(Level.INFO).log("[SkyIslands] The world waited " + ms + " ms for the shape of " + plot.id() + " (" + plot.islandWidth() + " wide)");
        }
        return s;
    }

    /** The shape when it's there already, else null: for code that can do without and may not wait. */
    @Nullable
    public static IslandShaper ready(@Nonnull IslandPlot plot) {
        IslandShaper s = CACHE.get(plot.id());
        return s != null && s.isReady() ? s : null;
    }

    /** Makes the shape of a new island in the background. */
    public static void warm(@Nonnull IslandPlot plot) {
        warm(List.of(plot));
    }

    public static void warm(@Nonnull Collection<IslandPlot> plots) {
        WARMER.execute(() -> {
            for (IslandPlot p : plots) {
                try {
                    get(p);
                } catch (RuntimeException | LinkageError e) {
                    HytaleLogger.getLogger().at(Level.FINE).withCause(e).log("[SkyIslands] Could not make the shape of " + p.id() + " ahead of time");
                }
            }
        });
    }

    public static void forget(@Nonnull String plotId) {
        CACHE.remove(plotId);
        LOCKS.remove(plotId);
    }
}
